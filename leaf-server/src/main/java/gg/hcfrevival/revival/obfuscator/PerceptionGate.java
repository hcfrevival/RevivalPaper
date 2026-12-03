package gg.hcfrevival.revival.obfuscator;

import gg.hcfrevival.revival.Revival;
import gg.hcfrevival.revival.config.PerceptionGateSettings;
import gg.hcfrevival.revival.config.RevivalSettings;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ClientboundLevelEventPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundTakeItemEntityPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerPlayerConnection;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityEvent;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.throwableitemprojectile.AbstractThrownPotion;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jspecify.annotations.Nullable;

/**
 * Sends one-off events about a player only to the players who could see them happen. Without it, a totem pop, eating,
 * a thrown potion or a potion pickup reaches every client nearby, through any number of blocks.
 * <ul>
 *   <li>A viewer perceives a source when it is the source, sees everyone (creative, spectator or the obfuscator's
 *       bypass permission), is within {@code near-radius}, or has a line of sight sampled exactly as the player
 *       obfuscator samples it. Past the per-tick block budget, a viewer beyond {@code near-radius} does not.</li>
 *   <li>A viewer who perceives the source gets exactly the packets it always did.</li>
 *   <li>A listener who doesn't still hears the sound, from a point 2 to {@code sound-blur-radius} blocks away that
 *       stays the same for that source and listener for 10 seconds, so the sound can't be traced to a player.</li>
 * </ul>
 * Everything runs on the source's world thread; answers are cached per (source, viewer) for the tick.
 */
public final class PerceptionGate {

    /** {@link #playSound} kinds. */
    public static final int CONSUME = 0;
    public static final int THROWN_POTION = 1;

    static final byte TEST = 0;
    static final byte PERCEIVED = 1;
    static final byte HIDDEN = 2;

    static final int BLUR_BUCKET_TICKS = 200;
    /** The splash particle cloud: about 2 blocks out from the splash block's centre and 2.5 up. */
    private static final double SPLASH_HALF_WIDTH = 2.0;
    private static final double SPLASH_HEIGHT = 2.5;
    /** ServerLevel.levelEvent's broadcast range. */
    private static final double LEVEL_EVENT_RANGE = 64.0;

    /** Per boot, so clients can't predict where a blurred sound lands. */
    private static final long SALT = new java.security.SecureRandom().nextLong();
    private static final AtomicLong BUDGET_RUNOUTS = new AtomicLong();
    // shortcut: every thread that ever used the gate keeps its State listed for /revival status; world threads are fixed, so this stays small
    private static final Queue<State> STATES = new ConcurrentLinkedQueue<>();
    private static final ThreadLocal<State> STATE = ThreadLocal.withInitial(() -> {
        final State state = new State();
        STATES.add(state);
        return state;
    });

    private PerceptionGate() {
    }

    // Decisions ---------------------------------------------------------------------------------------------------

    /** Whether the viewer could see the source player right now. Source's world thread. */
    public static boolean perceives(final ServerPlayer viewer, final ServerPlayer source) {
        final RevivalSettings settings = Revival.settings();
        final PerceptionGateSettings gate = settings.perceptionGate();
        if (!gate.enabled()) {
            return true;
        }
        final int tick = MinecraftServer.currentTick;
        final State state = state(tick);
        final long key = key(source.getId(), viewer.getId());
        final byte pre = state.precheck(key, viewer == source, seesEveryone(viewer), viewer.distanceToSqr(source), gate.nearRadius(), gate.blockChecksPerTick());
        if (pre != TEST) {
            return pre == PERCEIVED;
        }
        final LineOfSight.LevelOccluder occluder = state.occluder.reset(source.level());
        final boolean visible = PlayerObfuscator.visible(occluder, source, viewer, settings.playerObfuscator(), tick, state.ends);
        return state.record(key, visible, occluder.lookups);
    }

    /** Whether the viewer could see the particle cloud of a potion splashing at the centre-bottom (x, y, z). */
    static boolean perceivesSplash(final ServerPlayer viewer, final int potionId, final @Nullable Entity owner, final double x, final double y, final double z,
                                   final RevivalSettings settings) {
        final PerceptionGateSettings gate = settings.perceptionGate();
        final int tick = MinecraftServer.currentTick;
        final State state = state(tick);
        final long key = key(potionId, viewer.getId());
        final byte pre = state.precheck(key, viewer == owner, seesEveryone(viewer), viewer.distanceToSqr(x, y, z), gate.nearRadius(), gate.blockChecksPerTick());
        if (pre != TEST) {
            return pre == PERCEIVED;
        }
        final LineOfSight.LevelOccluder occluder = state.occluder.reset(viewer.level());
        final boolean visible = PlayerObfuscator.visible(occluder, x - SPLASH_HALF_WIDTH, y, z - SPLASH_HALF_WIDTH, x + SPLASH_HALF_WIDTH, y + SPLASH_HEIGHT, z + SPLASH_HALF_WIDTH,
            viewer, settings.playerObfuscator(), tick, state.ends);
        return state.record(key, visible, occluder.lookups);
    }

    private static boolean seesEveryone(final ServerPlayer viewer) {
        return PlayerObfuscator.seesEveryone(viewer.gameMode(), viewer.revivalObfuscator.bypass);
    }

    static long key(final int sourceId, final int viewerId) {
        return ((long) sourceId << 32) | (viewerId & 0xFFFFFFFFL);
    }

    static State state(final int tick) {
        return STATE.get().at(tick);
    }

    // Hooks -------------------------------------------------------------------------------------------------------

    /**
     * A player's totem pop: the player and the trackers who perceive them (within {@code max-event-distance}) get the
     * entity event; everyone else who would hear it gets the totem sound from a blurred point. Returns false to let
     * the caller broadcast as before.
     */
    public static boolean totemPop(final LivingEntity entity) {
        if (!(entity instanceof final ServerPlayer player)) {
            return false;
        }
        final PerceptionGateSettings gate = Revival.settings().perceptionGate();
        if (!gate.enabled() || !gate.totemPop()) {
            return false;
        }
        final ClientboundEntityEventPacket pop = new ClientboundEntityEventPacket(player, EntityEvent.PROTECTED_FROM_DEATH);
        player.connection.send(pop);
        final ChunkMap.TrackedEntity tracked = player.moonrise$getTrackedEntity();
        final double maxSq = maxEventDistanceSq(gate);
        final Holder<SoundEvent> sound = BuiltInRegistries.SOUND_EVENT.wrapAsHolder(SoundEvents.TOTEM_USE);
        final double range = sound.value().getRange(1.0F); // the client plays it at volume 1 on the event
        final long seed = ThreadLocalRandom.current().nextLong();
        final List<ServerPlayer> players = player.level().players();
        for (int i = 0; i < players.size(); i++) {
            final ServerPlayer viewer = players.get(i);
            if (viewer == player) {
                continue;
            }
            final double distanceSq = viewer.distanceToSqr(player);
            if (tracked != null && distanceSq <= maxSq && tracked.seenBy.contains(viewer.connection) && perceives(viewer, player)) {
                viewer.connection.send(pop);
            } else if (gate.blurUnseenSounds() && distanceSq < range * range && viewer.getBukkitEntity().canSee(player.getBukkitEntity())) {
                sendBlurred(viewer, player.getId(), player.getX(), player.getY(), player.getZ(), range, sound, player.getSoundSource(), 1.0F, 1.0F, seed, gate);
            }
        }
        return true;
    }

    /** A player's eating or drinking sound ({@code Player.playSound}). Returns false to let the caller play it as before. */
    public static boolean playerSound(final LivingEntity user, final SoundEvent sound, final float volume, final float pitch) {
        if (!(user instanceof final ServerPlayer player)) {
            return false;
        }
        final PerceptionGateSettings gate = Revival.settings().perceptionGate();
        if (!gate.enabled() || !gate.consumeSounds()) {
            return false;
        }
        broadcast(player.level(), player, player, player.getX(), player.getY(), player.getZ(), BuiltInRegistries.SOUND_EVENT.wrapAsHolder(sound), player.getSoundSource(), volume, pitch, gate);
        return true;
    }

    /** {@code level.playSound(except, ...)} for a sound a player makes: gated for {@link #CONSUME} and {@link #THROWN_POTION}. */
    public static void playSound(final Level level, final Entity source, final int kind, final @Nullable Entity except, final double x, final double y, final double z,
                                 final SoundEvent sound, final SoundSource category, final float volume, final float pitch) {
        final PerceptionGateSettings gate = Revival.settings().perceptionGate();
        if (level instanceof final ServerLevel serverLevel && source instanceof final ServerPlayer player && gate.enabled()
            && (kind == CONSUME ? gate.consumeSounds() : gate.thrownPotions())) {
            broadcast(serverLevel, player, except instanceof final Player p ? p : null, x, y, z, BuiltInRegistries.SOUND_EVENT.wrapAsHolder(sound), category, volume, pitch, gate);
        } else {
            level.playSound(except, x, y, z, sound, category, volume, pitch);
        }
    }

    /**
     * A splash or lingering potion's splash particles: the owner and viewers who perceive the cloud (within
     * {@code max-event-distance}) get the level event, other listeners only the glass break at the splash point.
     * Returns false to let the caller broadcast as before.
     */
    public static boolean splash(final AbstractThrownPotion potion, final int type, final int data) {
        final RevivalSettings settings = Revival.settings();
        final PerceptionGateSettings gate = settings.perceptionGate();
        if (!gate.enabled() || !gate.thrownPotions() || !(potion.level() instanceof final ServerLevel level)) {
            return false;
        }
        final BlockPos pos = potion.blockPosition();
        final Entity owner = potion.getOwner();
        final ClientboundLevelEventPacket event = new ClientboundLevelEventPacket(type, pos, data, false);
        final double x = pos.getX() + 0.5;
        final double y = pos.getY();
        final double z = pos.getZ() + 0.5;
        final double maxSq = maxEventDistanceSq(gate);
        final Holder<SoundEvent> sound = BuiltInRegistries.SOUND_EVENT.wrapAsHolder(SoundEvents.SPLASH_POTION_BREAK);
        final double range = sound.value().getRange(1.0F);
        final ThreadLocalRandom random = ThreadLocalRandom.current();
        final List<ServerPlayer> players = level.players();
        for (int i = 0; i < players.size(); i++) {
            final ServerPlayer viewer = players.get(i);
            // ServerLevel.levelEvent's own range test
            final double ex = pos.getX() - viewer.getX();
            final double ey = pos.getY() - viewer.getY();
            final double ez = pos.getZ() - viewer.getZ();
            if (ex * ex + ey * ey + ez * ez >= LEVEL_EVENT_RANGE * LEVEL_EVENT_RANGE) {
                continue;
            }
            final double distanceSq = viewer.distanceToSqr(x, y, z);
            if (distanceSq <= maxSq && perceivesSplash(viewer, potion.getId(), owner, x, y, z, settings)) {
                viewer.connection.send(event);
            } else if (gate.unseenSplashSound() && distanceSq < range * range) {
                // What the client plays for the event: LevelEventHandler, the splash block's centre, volume 1, pitch 0.9 to 1
                viewer.connection.send(new ClientboundSoundPacket(sound, SoundSource.NEUTRAL, x, y + 0.5, z, 1.0F, random.nextFloat() * 0.1F + 0.9F, random.nextLong()));
            }
        }
        return true;
    }

    /**
     * A player picking up a gated item: the pickup animation goes to the item's trackers who are the picker or perceive
     * them; to everyone else the item just disappears. Returns false to let the caller broadcast as before.
     */
    public static boolean take(final LivingEntity picker, final Entity entity, final int count) {
        if (!(picker instanceof final ServerPlayer player) || !(entity instanceof final ItemEntity item)) {
            return false;
        }
        final PerceptionGateSettings gate = Revival.settings().perceptionGate();
        if (!gate.enabled() || !gate.droppedItemsEnabled() || !gate.droppedItems().contains(BuiltInRegistries.ITEM.getKey(type(item.getItem())))) {
            return false;
        }
        final ChunkMap.TrackedEntity tracked = item.moonrise$getTrackedEntity();
        if (tracked != null) {
            final ClientboundTakeItemEntityPacket packet = new ClientboundTakeItemEntityPacket(item.getId(), player.getId(), count);
            for (final ServerPlayerConnection connection : tracked.seenBy()) {
                final ServerPlayer viewer = connection.getPlayer();
                if (viewer == player || perceives(viewer, player)) {
                    connection.send(packet);
                }
            }
        }
        return true;
    }

    /** The stack's item even when the pickup already emptied it into the inventory (count 0 reads as air). */
    private static Item type(final ItemStack stack) {
        if (!stack.isEmpty() || stack == ItemStack.EMPTY) {
            return stack.getItem();
        }
        final ItemStack copy = stack.copy(true);
        copy.setCount(1);
        return copy.getItem();
    }

    // Sounds ------------------------------------------------------------------------------------------------------

    /** PlayerList.broadcast for a sound: listeners who perceive the source get the packet as is, the rest it blurred. */
    private static void broadcast(final ServerLevel level, final ServerPlayer source, final @Nullable Player except, final double x, final double y, final double z,
                                  final Holder<SoundEvent> sound, final SoundSource category, final float volume, final float pitch, final PerceptionGateSettings gate) {
        final double range = sound.value().getRange(volume);
        final long seed = ThreadLocalRandom.current().nextLong();
        ClientboundSoundPacket exact = null;
        final List<ServerPlayer> players = level.players();
        for (int i = 0; i < players.size(); i++) {
            final ServerPlayer listener = players.get(i);
            if (listener == except || except != null && !listener.getBukkitEntity().canSee(except.getBukkitEntity())) {
                continue;
            }
            final double dx = x - listener.getX();
            final double dy = y - listener.getY();
            final double dz = z - listener.getZ();
            if (dx * dx + dy * dy + dz * dz >= range * range) {
                continue;
            }
            if (perceives(listener, source)) {
                if (exact == null) {
                    exact = new ClientboundSoundPacket(sound, category, x, y, z, volume, pitch, seed);
                }
                listener.connection.send(exact);
            } else if (gate.blurUnseenSounds()) {
                sendBlurred(listener, source.getId(), x, y, z, range, sound, category, volume, pitch, seed, gate);
            }
        }
    }

    private static void sendBlurred(final ServerPlayer listener, final int sourceId, final double x, final double y, final double z, final double range,
                                    final Holder<SoundEvent> sound, final SoundSource category, final float volume, final float pitch, final long seed, final PerceptionGateSettings gate) {
        final int tick = MinecraftServer.currentTick;
        final double[] point = state(tick).blurred;
        blur(SALT, sourceId, listener.getId(), tick, gate.soundBlurRadius(), x, y, z, listener.getX(), listener.getY(), listener.getZ(), range, point);
        listener.connection.send(new ClientboundSoundPacket(sound, category, point[0], y, point[1], volume, pitch, seed));
    }

    /**
     * Where a listener hears a blurred sound: (x, z) moved 2 to {@code radius} blocks in a direction fixed for this
     * source, listener and 200-tick bucket, written to {@code out} as x, z. Tries the opposite direction, then half the
     * distance, so the point stays within {@code range} of the listener; failing that, 2 blocks toward the listener.
     */
    static void blur(final long salt, final int sourceId, final int listenerId, final int tick, final double radius,
                     final double x, final double y, final double z, final double listenerX, final double listenerY, final double listenerZ, final double range, final double[] out) {
        long hash = mix(salt + sourceId);
        hash = mix(hash + listenerId);
        hash = mix(hash + Math.floorDiv(tick, BLUR_BUCKET_TICKS));
        final double angle = (hash >>> 40) * (Math.PI * 2.0 / (1 << 24));
        final double reach = Math.max(PerceptionGateSettings.MIN_BLUR, radius);
        final double distance = PerceptionGateSettings.MIN_BLUR + ((hash >>> 16) & 0xFFFFFF) / (double) (1 << 24) * (reach - PerceptionGateSettings.MIN_BLUR);
        final double dx = Math.cos(angle);
        final double dz = Math.sin(angle);
        final double rangeSq = range * range;
        for (double d = distance; d >= PerceptionGateSettings.MIN_BLUR; d *= 0.5) {
            if (place(out, x + dx * d, y, z + dz * d, listenerX, listenerY, listenerZ, rangeSq) || place(out, x - dx * d, y, z - dz * d, listenerX, listenerY, listenerZ, rangeSq)) {
                return;
            }
        }
        final double hx = listenerX - x;
        final double hz = listenerZ - z;
        final double horizontal = Math.sqrt(hx * hx + hz * hz);
        if (horizontal > 1.0E-6) {
            out[0] = x + hx / horizontal * PerceptionGateSettings.MIN_BLUR;
            out[1] = z + hz / horizontal * PerceptionGateSettings.MIN_BLUR;
        } else {
            out[0] = x + dx * PerceptionGateSettings.MIN_BLUR;
            out[1] = z + dz * PerceptionGateSettings.MIN_BLUR;
        }
    }

    private static boolean place(final double[] out, final double px, final double py, final double pz, final double lx, final double ly, final double lz, final double rangeSq) {
        final double dx = px - lx;
        final double dy = py - ly;
        final double dz = pz - lz;
        if (dx * dx + dy * dy + dz * dz >= rangeSq) {
            return false;
        }
        out[0] = px;
        out[1] = pz;
        return true;
    }

    /** SplitMix64's finaliser. */
    static long mix(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    private static double maxEventDistanceSq(final PerceptionGateSettings gate) {
        final double max = gate.maxEventDistance();
        return max > 0.0 ? max * max : Double.POSITIVE_INFINITY;
    }

    // Status ------------------------------------------------------------------------------------------------------

    /** The {@code /revival status} line. Any thread; the counters are read without locking. */
    public static String status() {
        final int last = MinecraftServer.currentTick - 1;
        long tests = 0;
        long lookups = 0;
        for (final State state : STATES) {
            if (state.tick == last) {
                tests += state.tests;
                lookups += state.lookups;
            } else if (state.lastTick == last) {
                tests += state.lastTests;
                lookups += state.lastLookups;
            }
        }
        return "Perception gate: " + (Revival.settings().perceptionGate().enabled() ? "on" : "off") + "; last tick " + tests + " line-of-sight tests, "
            + lookups + " block lookups; block budget ran out " + BUDGET_RUNOUTS.get() + " times since start";
    }

    /** One world thread's cache, budget and scratch space for the current tick. */
    static final class State {

        // Written by the owning thread only; /revival status reads them racily, which is fine for a display
        int tick = Integer.MIN_VALUE;
        int tests;
        int lookups;
        int lastTick = Integer.MIN_VALUE;
        int lastTests;
        int lastLookups;
        /** (source, viewer) to {@link #PERCEIVED} or {@link #HIDDEN}, this tick. */
        final Long2ByteOpenHashMap seen = new Long2ByteOpenHashMap();
        final LineOfSight.LevelOccluder occluder = new LineOfSight.LevelOccluder();
        final double[] ends = new double[12];
        final double[] blurred = new double[2];

        State at(final int tick) {
            if (tick != this.tick) {
                this.lastTick = this.tick;
                this.lastTests = this.tests;
                this.lastLookups = this.lookups;
                this.tests = 0;
                this.lookups = 0;
                if (!this.seen.isEmpty()) {
                    this.seen.clear();
                }
                this.tick = tick;
            }
            return this;
        }

        /**
         * The answer without a line-of-sight test, in order: the source itself, a viewer who sees everyone and a viewer
         * within {@code nearRadius} perceive; a cached answer stands; out of budget does not perceive. Otherwise {@link #TEST}.
         */
        byte precheck(final long key, final boolean self, final boolean seesEveryone, final double distanceSq, final double nearRadius, final int budget) {
            if (self || seesEveryone || distanceSq <= nearRadius * nearRadius) {
                return PERCEIVED;
            }
            final byte cached = this.seen.get(key);
            if (cached != TEST) {
                return cached;
            }
            if (budget > 0 && this.lookups >= budget) {
                BUDGET_RUNOUTS.incrementAndGet();
                this.seen.put(key, HIDDEN);
                return HIDDEN;
            }
            return TEST;
        }

        /** Records a line-of-sight test that cost {@code lookups} block lookups, and returns its answer. */
        boolean record(final long key, final boolean visible, final int lookups) {
            this.tests++;
            this.lookups += lookups;
            this.seen.put(key, visible ? PERCEIVED : HIDDEN);
            return visible;
        }
    }

    static long budgetRunouts() {
        return BUDGET_RUNOUTS.get();
    }
}
