package gg.hcfr.revival.obfuscator;

import gg.hcfr.revival.Revival;
import gg.hcfr.revival.config.PerceptionGateSettings;
import gg.hcfr.revival.config.RevivalSettings;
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
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityEvent;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.throwableitemprojectile.AbstractThrownPotion;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LevelEvent;
import org.jspecify.annotations.Nullable;

/**
 * Sends one-off events about a player only to the players who could see them happen. Without it, a totem pop, eating,
 * a thrown potion or a potion pickup reaches every client nearby, through any number of blocks.
 * <ul>
 *   <li>A viewer perceives a source when it is the source, sees everyone (creative, spectator or the obfuscator's
 *       bypass permission), is within {@code near-radius}, or is turned toward it (within {@code view-angle}) and has
 *       a line of sight sampled exactly as the player obfuscator samples it. Past the per-tick block budget there is
 *       no line-of-sight test and a viewer turned toward the source perceives too, so nobody is left without the real
 *       event for lack of budget. A viewer turned away never perceives: that costs no test.</li>
 *   <li>A viewer who perceives the source gets exactly the packets it always did.</li>
 *   <li>A listener who doesn't still hears the sound, from a point in the same cell of a grid that is different for
 *       every source, listener and 10 seconds, so the point doesn't follow the player and can't be traced to one.</li>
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
    /** Height of a blur cell; its width is {@code sound-blur-radius}. */
    static final double BLUR_CELL_HEIGHT = 3.0;
    /** The splash particle cloud: about 2 blocks out from the splash block's centre and 2.5 up. */
    private static final double SPLASH_HALF_WIDTH = 2.0;
    private static final double SPLASH_HEIGHT = 2.5;
    /** ServerLevel.levelEvent's broadcast range. */
    private static final double LEVEL_EVENT_RANGE = 64.0;

    /** Per boot, so clients can't predict where a blurred sound lands. */
    private static final long SALT = new java.security.SecureRandom().nextLong();
    private static final AtomicLong BUDGET_RUNOUTS = new AtomicLong();
    /** Budget pools inside the shared budget, each with its own cap: gated entities and frozen-view retests. */
    static final int POOL_ENTITIES = 0;
    static final int POOL_FROZEN = 1;
    static final int POOLS = 2;
    private static final AtomicLong[] POOL_RUNOUTS = {new AtomicLong(), new AtomicLong()};
    /** Kinds of gated event, counted for /revival status. */
    static final int EVENT_TOTEM = 0;
    static final int EVENT_SOUND = 1;
    static final int EVENT_SPLASH = 2;
    static final int EVENT_PICKUP = 3;
    static final int EVENTS = 4;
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
        final var box = source.getBoundingBox();
        final byte pre = state.precheck(key, viewer == source, seesEveryone(viewer), viewer.distanceToSqr(source), gate.nearRadius(),
            faces(viewer, box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ, gate), gate.blockChecksPerTick());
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
        final long key = splashKey(potionId, viewer.getId());
        final byte pre = state.precheck(key, viewer == owner, seesEveryone(viewer), viewer.distanceToSqr(x, y, z), gate.nearRadius(),
            faces(viewer, x - SPLASH_HALF_WIDTH, y, z - SPLASH_HALF_WIDTH, x + SPLASH_HALF_WIDTH, y + SPLASH_HEIGHT, z + SPLASH_HALF_WIDTH, gate), gate.blockChecksPerTick());
        if (pre != TEST) {
            return pre == PERCEIVED;
        }
        final LineOfSight.LevelOccluder occluder = state.occluder.reset(viewer.level());
        final boolean visible = PlayerObfuscator.visible(occluder, x - SPLASH_HALF_WIDTH, y, z - SPLASH_HALF_WIDTH, x + SPLASH_HALF_WIDTH, y + SPLASH_HEIGHT, z + SPLASH_HALF_WIDTH,
            viewer, settings.playerObfuscator(), tick, state.ends);
        return state.record(key, visible, occluder.lookups);
    }

    /**
     * A line-of-sight test from the viewer to an entity's box, cached for the tick per (entity, viewer), on the shared
     * budget and the {@code pool}'s own {@code cap} of block lookups (0 is no cap): {@link #PERCEIVED} or
     * {@link #HIDDEN}, or {@link #TEST} when either has run out and there is no answer, which the caller treats as
     * seeing. A viewer turned away from the box is {@link #HIDDEN} without a test, whatever the budget. The caller
     * handles the viewers who need no test.
     */
    static byte testBox(final ServerPlayer viewer, final Entity entity, final double minX, final double minY, final double minZ, final double maxX, final double maxY, final double maxZ,
                        final RevivalSettings settings, final int pool, final int cap) {
        final State state = state(MinecraftServer.currentTick);
        return test(state, state.seen, key(entity.getId(), viewer.getId()), (ServerLevel) entity.level(), viewer, minX, minY, minZ, maxX, maxY, maxZ, settings, pool, cap);
    }

    /** {@link #testBox} for the whole block at {@code pos}, cached for the tick per (block, viewer), so things in one block share a test. */
    static byte testBlock(final ServerPlayer viewer, final ServerLevel level, final BlockPos pos, final RevivalSettings settings, final int pool, final int cap) {
        final State state = state(MinecraftServer.currentTick);
        return test(state, state.blocks, blockKey(pos, viewer.getId()), level, viewer, pos.getX(), pos.getY(), pos.getZ(), pos.getX() + 1.0, pos.getY() + 1.0, pos.getZ() + 1.0, settings, pool, cap);
    }

    // shortcut: a hashed (block, viewer) key; two pairs collide only about once in 2^64 per pair of entries in a tick, and the cache is cleared every tick
    static long blockKey(final BlockPos pos, final int viewerId) {
        return mix(pos.asLong() + mix(viewerId));
    }

    private static byte test(final State state, final Long2ByteOpenHashMap cache, final long key, final ServerLevel level, final ServerPlayer viewer,
                             final double minX, final double minY, final double minZ, final double maxX, final double maxY, final double maxZ,
                             final RevivalSettings settings, final int pool, final int cap) {
        final byte cached = cache.get(key);
        if (cached != TEST) {
            return cached;
        }
        if (!faces(viewer, minX, minY, minZ, maxX, maxY, maxZ, settings.perceptionGate())) {
            cache.put(key, HIDDEN); // not a line-of-sight test: no lookups, and never shown for lack of budget
            return HIDDEN;
        }
        if (state.outOfBudget(settings.perceptionGate().blockChecksPerTick(), pool, cap)) {
            return TEST;
        }
        final LineOfSight.LevelOccluder occluder = state.occluder.reset(level);
        final boolean visible = PlayerObfuscator.visible(occluder, minX, minY, minZ, maxX, maxY, maxZ, viewer, settings.playerObfuscator(), state.tick, state.ends);
        return state.count(cache, key, visible, pool, occluder.lookups);
    }

    /**
     * {@link #perceives}'s facing and line-of-sight tests (cached with it for the tick), on a pool's cap:
     * {@link #PERCEIVED}, {@link #HIDDEN}, or {@link #TEST} when the budget or the cap has run out. The caller handles
     * the viewers who need no test.
     */
    static byte testPlayer(final ServerPlayer viewer, final ServerPlayer target, final RevivalSettings settings, final int pool, final int cap) {
        final State state = state(MinecraftServer.currentTick);
        final long key = key(target.getId(), viewer.getId());
        final byte cached = state.seen.get(key);
        if (cached != TEST) {
            return cached;
        }
        final var box = target.getBoundingBox();
        if (!faces(viewer, box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ, settings.perceptionGate())) {
            state.seen.put(key, HIDDEN); // as in test
            return HIDDEN;
        }
        if (state.outOfBudget(settings.perceptionGate().blockChecksPerTick(), pool, cap)) {
            return TEST;
        }
        final LineOfSight.LevelOccluder occluder = state.occluder.reset(target.level());
        final boolean visible = PlayerObfuscator.visible(occluder, target, viewer, settings.playerObfuscator(), state.tick, state.ends);
        return state.count(state.seen, key, visible, pool, occluder.lookups);
    }

    static boolean seesEveryone(final ServerPlayer viewer) {
        return PlayerObfuscator.seesEveryone(viewer.gameMode(), viewer.revivalObfuscator.bypass);
    }

    /** Whether the viewer is turned toward the box, by {@code view-angle}, judged from its eye. */
    private static boolean faces(final ServerPlayer viewer, final double minX, final double minY, final double minZ, final double maxX, final double maxY, final double maxZ,
                                 final PerceptionGateSettings gate) {
        return faces(viewer.getX(), viewer.getEyeY(), viewer.getZ(), viewer.getYRot(), viewer.getXRot(), minX, minY, minZ, maxX, maxY, maxZ, gate.viewAngle());
    }

    /**
     * Whether an eye looking along ({@code yRot}, {@code xRot}) is turned toward the box: part of the box lies within
     * half of {@code viewAngle} of the yaw whatever the pitch (looking down to throw a potion doesn't turn a player
     * away from the fight), or of the look direction (looking up a cliff counts). The box counts as the circle around
     * it for the yaw and the ball around it for the look direction, which only errs toward facing. A
     * {@code viewAngle} of 0, or of 360 and up, is no rule: everything is faced. The third-person cameras aren't
     * allowed for; the server can't tell which way one looks.
     */
    static boolean faces(final double eyeX, final double eyeY, final double eyeZ, final float yRot, final float xRot,
                         final double minX, final double minY, final double minZ, final double maxX, final double maxY, final double maxZ, final double viewAngle) {
        if (viewAngle <= 0.0 || viewAngle >= 360.0) {
            return true; // also keeps a half-angle of exactly 180 away from inWedge
        }
        final float half = (float) (viewAngle * 0.5) * Mth.DEG_TO_RAD;
        final double cos = Mth.cos(half);
        final double sin = Mth.sin(half);
        final double hx = (maxX - minX) * 0.5;
        final double hy = (maxY - minY) * 0.5;
        final double hz = (maxZ - minZ) * 0.5;
        final double dx = minX + hx - eyeX;
        final double dy = minY + hy - eyeY;
        final double dz = minZ + hz - eyeZ;
        // Entity.calculateViewVector
        final float pitch = xRot * Mth.DEG_TO_RAD;
        final float yaw = -yRot * Mth.DEG_TO_RAD;
        final double lookX = Mth.sin(yaw);
        final double lookZ = Mth.cos(yaw);
        final double ahead = dx * lookX + dz * lookZ;
        final double flatSq = hx * hx + hz * hz;
        if (inWedge(ahead, Math.abs(dx * lookZ - dz * lookX), cos, sin, flatSq)) {
            return true; // by yaw alone
        }
        final double along = ahead * Mth.cos(pitch) - dy * Mth.sin(pitch);
        return inWedge(along, Math.sqrt(Math.max(0.0, dx * dx + dy * dy + dz * dz - along * along)), cos, sin, flatSq + hy * hy);
    }

    /**
     * Whether a circle of radius sqrt({@code radiusSq}), centred {@code ahead} along a wedge's axis and {@code side}
     * (0 or more) beside it, reaches into the wedge, given the {@code cos} and {@code sin} of its half-angle (strictly
     * between 0 and 180 degrees). Turned about the axis, the same test is a ball against a cone.
     */
    static boolean inWedge(final double ahead, final double side, final double cos, final double sin, final double radiusSq) {
        final double past = side * cos - ahead * sin; // distance past the wedge's edge line; 0 or less is inside
        if (past <= 0.0) {
            return true;
        }
        // Beside the edge the nearest point of the wedge is on the edge; behind the apex it is the apex
        return ahead * cos + side * sin >= 0.0 ? past * past <= radiusSq : ahead * ahead + side * side <= radiusSq;
    }

    static long key(final int sourceId, final int viewerId) {
        return ((long) sourceId << 32) | (viewerId & 0xFFFFFFFFL);
    }

    /** A splash's cache key: entity ids are positive, so it is never the flying potion's own ({@link #testBox}), which answers for a smaller box. */
    static long splashKey(final int potionId, final int viewerId) {
        return key(-potionId, viewerId);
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
        final State stats = state(MinecraftServer.currentTick);
        stats.events[EVENT_TOTEM]++;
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
            if (tracked != null && distanceSq <= maxSq && tracked.seenBy.contains(viewer.connection) && stats.decided(perceives(viewer, player))) {
                viewer.connection.send(pop);
            } else if (gate.blurUnseenSounds() && distanceSq < range * range && viewer.getBukkitEntity().canSee(player.getBukkitEntity())) {
                sendBlurred(viewer, player.getId(), player.getX(), player.getY(), player.getZ(), range, sound, player.getSoundSource(), 1.0F, 1.0F, seed, gate);
            }
        }
        return true;
    }

    /** {@code user.playSound(sound, volume, pitch)} for an eating or drinking sound or a burp: gated when a player makes it. */
    public static void consumeSound(final LivingEntity user, final SoundEvent sound, final float volume, final float pitch) {
        final PerceptionGateSettings gate = Revival.settings().perceptionGate();
        if (user instanceof final ServerPlayer player && gate.enabled() && gate.consumeSounds()) {
            broadcast(player.level(), player, player, player.getX(), player.getY(), player.getZ(), BuiltInRegistries.SOUND_EVENT.wrapAsHolder(sound), player.getSoundSource(), volume, pitch, gate);
        } else {
            user.playSound(sound, volume, pitch);
        }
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
     * A splash or lingering potion's splash: the owner and viewers who perceive the cloud (within
     * {@code max-event-distance}) get the two level events 26.x sends (particles, and the glass break unless the potion
     * is silent), other listeners only the glass break, from a blurred point. Returns false to let the caller broadcast
     * as before.
     */
    public static boolean splash(final AbstractThrownPotion potion, final PotionContents contents) {
        final RevivalSettings settings = Revival.settings();
        final PerceptionGateSettings gate = settings.perceptionGate();
        if (!gate.enabled() || !gate.thrownPotions() || !(potion.level() instanceof final ServerLevel level)) {
            return false;
        }
        final State stats = state(MinecraftServer.currentTick);
        stats.events[EVENT_SPLASH]++;
        final BlockPos pos = potion.blockPosition();
        final Entity owner = potion.getOwner();
        // AbstractThrownPotion.onHit's own choice of events
        final boolean instant = contents.potion().isPresent() && contents.potion().get().value().hasInstantEffects();
        final ClientboundLevelEventPacket particles = new ClientboundLevelEventPacket(
            instant ? LevelEvent.PARTICLES_INSTANT_POTION_SPLASH : LevelEvent.PARTICLES_SPELL_POTION_SPLASH, pos, contents.getColor(), false);
        final ClientboundLevelEventPacket glassBreak = potion.isSilent() ? null : new ClientboundLevelEventPacket(
            instant ? LevelEvent.SOUND_INSTANT_POTION_SPLASH : LevelEvent.SOUND_SPELL_POTION_SPLASH, pos, 0, false);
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
            if (distanceSq <= maxSq && stats.decided(perceivesSplash(viewer, potion.getId(), owner, x, y, z, settings))) {
                viewer.connection.send(particles);
                if (glassBreak != null) {
                    viewer.connection.send(glassBreak);
                }
            } else if (glassBreak != null && gate.unseenSplashSound() && distanceSq < range * range) {
                // What the client plays for the sound event (LevelEventHandler: the splash block's centre, volume 1, pitch 0.9
                // to 1), blurred like the thrower's other sounds and on the thrower's grid: a point per potion could be
                // averaged over a few potions to find the thrower
                sendBlurred(viewer, owner instanceof ServerPlayer ? owner.getId() : potion.getId(), x, y + 0.5, z, range, sound, SoundSource.NEUTRAL,
                    1.0F, random.nextFloat() * 0.1F + 0.9F, random.nextLong(), gate);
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
        final State stats = state(MinecraftServer.currentTick);
        stats.events[EVENT_PICKUP]++;
        final ChunkMap.TrackedEntity tracked = item.moonrise$getTrackedEntity();
        if (tracked != null) {
            final ClientboundTakeItemEntityPacket packet = new ClientboundTakeItemEntityPacket(item.getId(), player.getId(), count);
            for (final ServerPlayerConnection connection : tracked.seenBy) {
                final ServerPlayer viewer = connection.getPlayer();
                if (viewer == player || stats.decided(perceives(viewer, player))) {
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
        final State stats = state(MinecraftServer.currentTick);
        stats.events[EVENT_SOUND]++;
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
            if (stats.decided(perceives(listener, source))) {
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
        blur(SALT, sourceId, listener.getId(), tick, gate.soundBlurRadius(), x, y, z, point);
        if (audible(point, listener.getX(), listener.getY(), listener.getZ(), range)) { // if not, the real sound was at the edge of earshot anyway
            listener.connection.send(new ClientboundSoundPacket(sound, category, point[0], point[1], point[2], volume, pitch, seed));
        }
    }

    static boolean audible(final double[] point, final double listenerX, final double listenerY, final double listenerZ, final double range) {
        final double dx = point[0] - listenerX;
        final double dy = point[1] - listenerY;
        final double dz = point[2] - listenerZ;
        return dx * dx + dy * dy + dz * dz < range * range;
    }

    /**
     * Where a listener hears a blurred sound, written to {@code out} as x, y, z: a fixed random point in the cell of
     * the source's position, on a grid of {@code radius}-wide, {@link #BLUR_CELL_HEIGHT}-high cells whose origin is
     * random per source, listener and 200-tick bucket. The point is within one cell of the source on each axis, says
     * nothing about where in the cell the source is, and stays put while the source stays in that cell.
     */
    static void blur(final long salt, final int sourceId, final int listenerId, final int tick, final double radius,
                     final double x, final double y, final double z, final double[] out) {
        final long hash = mix(mix(mix(salt + sourceId) + listenerId) + Math.floorDiv(tick, BLUR_BUCKET_TICKS));
        final double width = Math.max(PerceptionGateSettings.MIN_BLUR, radius);
        final double originX = unit(mix(hash + 1)) * width;
        final double originY = unit(mix(hash + 2)) * BLUR_CELL_HEIGHT;
        final double originZ = unit(mix(hash + 3)) * width;
        final long cellX = (long) Math.floor((x - originX) / width);
        final long cellY = (long) Math.floor((y - originY) / BLUR_CELL_HEIGHT);
        final long cellZ = (long) Math.floor((z - originZ) / width);
        final long cell = mix(mix(mix(hash + cellX) + cellY) + cellZ);
        out[0] = originX + (cellX + unit(cell)) * width;
        out[1] = originY + (cellY + unit(mix(cell + 1))) * BLUR_CELL_HEIGHT;
        out[2] = originZ + (cellZ + unit(mix(cell + 2))) * width;
    }

    /** A uniform value in [0, 1) from a hash's top 53 bits. */
    private static double unit(final long hash) {
        return (hash >>> 11) * 0x1.0p-53;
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

    /**
     * The gate's load for {@code /revival status}, summed over every world thread. Any thread: the counters are
     * plain fields read without locking, which is fine for a display, and nothing is tested.
     */
    public static Stats stats() {
        final int last = MinecraftServer.currentTick - 1;
        int tests = 0;
        int lookups = 0;
        final int[] poolTests = new int[POOLS];
        final int[] poolLookups = new int[POOLS];
        int frozenPairs = 0;
        int gatedEntities = 0;
        final long[] events = new long[EVENTS];
        long decisions = 0;
        long hidden = 0;
        for (final State state : STATES) {
            for (int kind = 0; kind < EVENTS; kind++) {
                events[kind] += state.events[kind];
            }
            decisions += state.decisions;
            hidden += state.hidden;
            final boolean current = state.tick == last;
            if (current || state.lastTick == last) {
                frozenPairs += current ? state.frozenPairs : state.lastFrozenPairs;
                gatedEntities += current ? state.gatedEntities : state.lastGatedEntities;
                tests += current ? state.tests : state.lastTests;
                lookups += current ? state.lookups : state.lastLookups;
                for (int pool = 0; pool < POOLS; pool++) {
                    poolTests[pool] += current ? state.poolTests[pool] : state.lastPoolTests[pool];
                    poolLookups[pool] += current ? state.poolLookups[pool] : state.lastPoolLookups[pool];
                }
            }
        }
        return new Stats(tests, lookups, BUDGET_RUNOUTS.get(), events[EVENT_TOTEM], events[EVENT_SOUND], events[EVENT_SPLASH], events[EVENT_PICKUP], decisions, hidden,
            gatedEntities, poolTests[POOL_ENTITIES], poolLookups[POOL_ENTITIES], POOL_RUNOUTS[POOL_ENTITIES].get(),
            frozenPairs, poolTests[POOL_FROZEN], poolLookups[POOL_FROZEN], POOL_RUNOUTS[POOL_FROZEN].get());
    }

    /**
     * What the gate did. "Last tick" values are the last completed tick on each world thread, summed.
     *
     * @param tests line-of-sight tests last tick, every pool included
     * @param lookups block lookups last tick, every pool included
     * @param budgetRunouts times since start {@code block-checks-per-tick} ran out
     * @param totemPops totem pops the gate handled since start
     * @param sounds eating, drinking, burp and potion-throw sounds the gate handled since start
     * @param splashes potion splashes the gate handled since start
     * @param pickups gated item pickups the gate handled since start
     * @param decisions per-viewer decisions for those events since start
     * @param hidden decisions where the viewer did not perceive the source, and got the blurred or no version
     * @param gatedEntities thrown potions and dropped items tracked by the gate last tick
     * @param entityTests gated-entity tests last tick
     * @param entityLookups gated-entity block lookups last tick
     * @param entityRunouts times since start {@code entities.block-checks-per-tick} ran out
     * @param frozenPairs (player, viewer) pairs frozen view held back last tick
     * @param frozenTests frozen-view retests last tick
     * @param frozenLookups frozen-view block lookups last tick
     * @param frozenRunouts times since start {@code frozen-view.block-checks-per-tick} ran out
     */
    public record Stats(int tests, int lookups, long budgetRunouts, long totemPops, long sounds, long splashes, long pickups, long decisions, long hidden,
                        int gatedEntities, int entityTests, int entityLookups, long entityRunouts,
                        int frozenPairs, int frozenTests, int frozenLookups, long frozenRunouts) {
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
        final int[] poolTests = new int[POOLS];
        final int[] poolLookups = new int[POOLS];
        final int[] lastPoolTests = new int[POOLS];
        final int[] lastPoolLookups = new int[POOLS];
        int frozenPairs;
        int lastFrozenPairs;
        int gatedEntities;
        int lastGatedEntities;
        /** Since start: gated events by kind, and the per-viewer decisions for them. */
        final long[] events = new long[EVENTS];
        long decisions;
        long hidden;
        /** (source, viewer) to {@link #PERCEIVED} or {@link #HIDDEN}, this tick. */
        final Long2ByteOpenHashMap seen = new Long2ByteOpenHashMap();
        /** Hashed (block, viewer) to {@link #PERCEIVED} or {@link #HIDDEN}, this tick. */
        final Long2ByteOpenHashMap blocks = new Long2ByteOpenHashMap();
        final LineOfSight.LevelOccluder occluder = new LineOfSight.LevelOccluder();
        final double[] ends = new double[12];
        final double[] blurred = new double[3];

        State at(final int tick) {
            if (tick != this.tick) {
                this.lastTick = this.tick;
                this.lastTests = this.tests;
                this.lastLookups = this.lookups;
                this.tests = 0;
                this.lookups = 0;
                System.arraycopy(this.poolTests, 0, this.lastPoolTests, 0, POOLS);
                System.arraycopy(this.poolLookups, 0, this.lastPoolLookups, 0, POOLS);
                java.util.Arrays.fill(this.poolTests, 0);
                java.util.Arrays.fill(this.poolLookups, 0);
                this.lastFrozenPairs = this.frozenPairs;
                this.frozenPairs = 0;
                this.lastGatedEntities = this.gatedEntities;
                this.gatedEntities = 0;
                if (!this.seen.isEmpty()) {
                    this.seen.clear();
                }
                if (!this.blocks.isEmpty()) {
                    this.blocks.clear();
                }
                this.tick = tick;
            }
            return this;
        }

        /**
         * The answer without a line-of-sight test, in order: the source itself, a viewer who sees everyone and a viewer
         * within {@code nearRadius} perceive; a cached answer stands; a viewer not {@code facing} the source doesn't
         * perceive, whatever the budget (and that is cached); out of budget perceives too (and isn't cached), so
         * nobody is left without the real event for lack of a test. Otherwise {@link #TEST}.
         */
        byte precheck(final long key, final boolean self, final boolean seesEveryone, final double distanceSq, final double nearRadius, final boolean facing, final int budget) {
            if (self || seesEveryone || distanceSq <= nearRadius * nearRadius) {
                return PERCEIVED;
            }
            final byte cached = this.seen.get(key);
            if (cached != TEST) {
                return cached;
            }
            if (!facing) {
                this.seen.put(key, HIDDEN); // not a line-of-sight test: no lookups, and never shown for lack of budget
                return HIDDEN;
            }
            if (budget > 0 && this.lookups >= budget) {
                BUDGET_RUNOUTS.incrementAndGet();
                return PERCEIVED;
            }
            return TEST;
        }

        /** Whether the shared budget or the pool's cap (0 is none for either) has run out this tick; a runout is counted. */
        boolean outOfBudget(final int budget, final int pool, final int cap) {
            if (budget > 0 && this.lookups >= budget) {
                BUDGET_RUNOUTS.incrementAndGet();
                return true;
            }
            if (cap > 0 && this.poolLookups[pool] >= cap) {
                POOL_RUNOUTS[pool].incrementAndGet();
                return true;
            }
            return false;
        }

        /** Counts a pool's line-of-sight test that cost {@code lookups} block lookups, caches its answer and returns it. */
        byte count(final Long2ByteOpenHashMap cache, final long key, final boolean visible, final int pool, final int lookups) {
            this.tests++;
            this.lookups += lookups;
            this.poolTests[pool]++;
            this.poolLookups[pool] += lookups;
            final byte answer = visible ? PERCEIVED : HIDDEN;
            cache.put(key, answer);
            return answer;
        }

        /** Counts one viewer's answer for a gated event, for /revival status, and returns it. */
        boolean decided(final boolean perceived) {
            this.decisions++;
            if (!perceived) {
                this.hidden++;
            }
            return perceived;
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

    static long poolRunouts(final int pool) {
        return POOL_RUNOUTS[pool].get();
    }
}
