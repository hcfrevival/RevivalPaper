package gg.hcfr.revival.obfuscator;

import com.mojang.datafixers.util.Pair;
import gg.hcfr.revival.Revival;
import gg.hcfr.revival.config.FrozenViewSettings;
import gg.hcfr.revival.config.PerceptionGateSettings;
import gg.hcfr.revival.config.RevivalSettings;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectMaps;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetEquipmentPacket;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerPlayerConnection;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/**
 * Frozen view: for a viewer who can't see a player, three things about that player stop updating: the hand items (for
 * listed items), the using-item flag and the effect particles. The viewer keeps what it was last sent and gets the
 * real values just before the player comes into view. A viewer the perception gate lets see the player (line of
 * sight, within {@code near-radius}, or seeing everyone) gets exactly what it always did.
 * <ul>
 *   <li>A hand slot change is withheld when the old or new item is in {@code hand-items}, or the old one is in
 *       {@code hand-items-on-removal}; once a slot is frozen for a viewer, every later change to it is withheld until
 *       the viewer is caught up, or until the slot is back to what the viewer has.</li>
 *   <li>Changes to the using-item bits, and to the effect particles, are always withheld. With the particles goes
 *       the shake of a fully frozen player, which is all another client draws from the frozen ticks: other players
 *       get that value when the shake starts or stops, the player itself every change.</li>
 *   <li>The hand's item 26.x sends again when use starts would say when use started, so it goes out only if the hand
 *       changed, as that hand change.</li>
 *   <li>A frozen viewer is retested every 2 ticks within 16 blocks, every 4 within 32 and every 10 beyond (twice that
 *       when only particles are frozen), at once after either player teleports, and never beyond {@code max-distance}.
 *       On the first clear test it gets the real values as ordinary packets.</li>
 *   <li>A test that has no budget left counts as seeing: the viewer gets the real values, and nobody stays frozen on
 *       an old answer.</li>
 *   <li>A hand swap goes out as two hand changes, not as the swap event every tracker would get.</li>
 *   <li>A newly paired viewer who can't see the player gets neutral values: no listed hand items, no using bits, no
 *       particles, not frozen.</li>
 * </ul>
 * Everything runs on the player's world thread: the gated data values are taken out of the tracker's dirty flush and
 * sent from {@link #tick}, at the start of the tracker's tick.
 */
public final class FrozenView {

    static final int MAIN = 1;
    static final int OFF = 2;
    static final int FLAGS = 4;
    static final int PARTICLES = 8;
    static final int HANDS = MAIN | OFF;

    /** {@link #slot} answers. */
    static final int SEND = 0;
    static final int FREEZE = 1;
    static final int HOLD = 2;
    static final int UNFREEZE = 3;

    /** {@link #route} answers. */
    static final int AS_IS = 0;
    static final int HELD = 1;
    static final int TESTED = 2;

    /** LivingEntity's using-item and off-hand flag bits. */
    static final byte USING_BITS = 1 | 2;
    static final double NEAR_TIER = 16.0;
    static final double MID_TIER = 32.0;
    static final int NEAR_TICKS = 2;
    static final int MID_TICKS = 4;
    static final int FAR_TICKS = 10;
    /** Moving farther than this in one tick counts as a teleport. */
    private static final double TELEPORT_SQ = 8.0 * 8.0;

    private static final ThreadLocal<Scratch> SCRATCH = ThreadLocal.withInitial(Scratch::new);

    private FrozenView() {
    }

    /** The settings when frozen view is on, else null. */
    private static @Nullable FrozenViewSettings active(final RevivalSettings settings) {
        final PerceptionGateSettings gate = settings.perceptionGate();
        return gate.enabled() && gate.frozenView().enabled() ? gate.frozenView() : null;
    }

    // Hooks -------------------------------------------------------------------------------------------------------

    /** Whether {@code SynchedEntityData.packDirty} leaves the data id out for {@link #tick} to send. Entity's world thread. */
    public static boolean manages(final net.minecraft.network.syncher.SyncedDataHolder entity, final int id) {
        if (!(entity instanceof ServerPlayer) || id != Data.FLAGS_ID && id != Data.PARTICLES_ID && id != Data.AMBIENCE_ID && id != Data.FROZEN_ID) {
            return false;
        }
        final FrozenViewSettings view = active(Revival.settings());
        return view != null && (id == Data.FLAGS_ID || view.effectParticles());
    }

    /** Once per tick, from the start of the level's tracker tick. World thread. */
    public static void tick(final ServerLevel level) {
        final RevivalSettings settings = Revival.settings();
        final FrozenViewSettings view = active(settings);
        final List<ServerPlayer> players = level.players();
        if (view == null) {
            for (int i = 0; i < players.size(); i++) {
                release(players.get(i), true); // nothing to do for a player with no state
            }
            return;
        }
        if (players.isEmpty()) {
            return;
        }
        final int tick = MinecraftServer.currentTick;
        for (int i = 0; i < players.size(); i++) {
            final ServerPlayer player = players.get(i);
            final Target target = player.revivalObfuscator.frozen;
            if (!player.isAlive() || player.isRemoved()) {
                release(player, false);
            } else if (target == null || target.level != level) {
                target(player, level);
            } else {
                final double dx = player.getX() - target.x;
                final double dy = player.getY() - target.y;
                final double dz = player.getZ() - target.z;
                target.teleported = dx * dx + dy * dy + dz * dz > TELEPORT_SQ;
                target.x = player.getX();
                target.y = player.getY();
                target.z = player.getZ();
            }
        }
        final Scratch scratch = SCRATCH.get();
        final double nearSq = settings.perceptionGate().nearRadius() * settings.perceptionGate().nearRadius();
        final double maxSq = maxDistanceSq(view);
        int frozen = 0;
        for (int i = 0; i < players.size(); i++) {
            final Target target = players.get(i).revivalObfuscator.frozen;
            if (target == null || target.level != level) {
                continue;
            }
            syncData(target, view, settings);
            if (target.pairs.isEmpty()) {
                continue;
            }
            final ChunkMap.TrackedEntity tracked = target.player.moonrise$getTrackedEntity();
            for (final ObjectIterator<Int2ObjectMap.Entry<Viewer>> it = Int2ObjectMaps.fastIterator(target.pairs); it.hasNext(); ) {
                final Viewer pair = it.next().getValue();
                final ServerPlayer viewer = pair.viewer;
                if (tracked == null || viewer.isRemoved() || viewer.level() != level || !tracked.seenBy.contains(viewer.connection)) {
                    it.remove();
                    continue;
                }
                if (!view.effectParticles() && (pair.mask & PARTICLES) != 0) {
                    catchUp(target, pair, PARTICLES);
                    pair.mask &= ~PARTICLES;
                    if (pair.mask == 0) {
                        it.remove();
                        continue;
                    }
                }
                final double distanceSq = viewer.distanceToSqr(target.player);
                if (PerceptionGate.seesEveryone(viewer) || distanceSq <= nearSq) {
                    catchUp(target, pair, pair.mask);
                    it.remove();
                    continue;
                }
                if (distanceSq > maxSq) {
                    continue; // not retested beyond max-distance
                }
                final Target viewerTarget = viewer.revivalObfuscator.frozen;
                if (target.teleported || viewerTarget != null && viewerTarget.teleported
                    || due(tick, viewer.getId(), interval(distanceSq, pair.mask == PARTICLES))) {
                    scratch.due[tier(distanceSq)].add(pair);
                }
            }
            frozen += target.pairs.size();
        }
        // Nearest first: when the budget is short, it is the far pairs that are caught up without a test
        for (int tier = 0; tier < scratch.due.length; tier++) {
            final ObjectArrayList<Viewer> due = scratch.due[tier];
            for (int k = 0; k < due.size(); k++) {
                final Viewer pair = due.get(k);
                final byte answer = PerceptionGate.testPlayer(pair.viewer, pair.target.player, settings, PerceptionGate.POOL_FROZEN, view.blockChecksPerTick());
                if (answer != PerceptionGate.HIDDEN) { // seen, or out of budget: never left frozen on an old answer
                    catchUp(pair.target, pair, pair.mask);
                    pair.target.pairs.remove(pair.viewer.getId());
                    frozen--;
                }
            }
            due.clear();
        }
        PerceptionGate.state(tick).frozenPairs += frozen;
    }

    /**
     * From {@code LivingEntity.handleHandSwap}: whether a hand swap goes out as two hand changes through
     * {@link #sendEquipment}. Vanilla's swap event reaches every tracker, frozen or not, and skips the equipment
     * change this class keeps its record of the hands from. Entity's world thread.
     */
    public static boolean sendsSwapAsSlots(final LivingEntity entity) {
        return entity instanceof ServerPlayer && active(Revival.settings()) != null;
    }

    /**
     * From {@code LivingEntity.startUsingItem}. 26.x sends the hand's item again whenever use starts. To a viewer who
     * can't see the player that packet says when use started, which the withheld using bits hide. So a hand that
     * changed since its last equipment update goes out now as that change, through {@link #sendEquipment}, and one
     * that is unchanged, or changed only in what other players are never sent, not at all: it tells no client anything new. Returns false to let the caller send as before.
     * Entity's world thread.
     */
    public static boolean useStart(final LivingEntity entity, final InteractionHand hand) {
        if (!(entity instanceof final ServerPlayer player)) {
            return false;
        }
        final Target target = player.revivalObfuscator.frozen;
        if (target == null || active(Revival.settings()) == null) {
            return false;
        }
        final ItemStack stack = player.getItemInHand(hand);
        // Not a plain match: a durability loss that quiet equipment updates never sent leaves the record a step behind
        if (!sameToViewer(player, hand == InteractionHand.MAIN_HAND ? target.main : target.off, stack)) {
            sendEquipment(player, List.of(Pair.of(hand.asEquipmentSlot(), stack.copy()))); // a copy: the record must not share the hand's own stack
        }
        return true;
    }

    /**
     * From {@code LivingEntity.updatePlayersWithNewEquipment}: sends a player's equipment changes to its trackers, holding
     * back frozen hand slots from those who can't see it. Returns false to let the caller send as before. Entity's
     * world thread.
     */
    public static boolean sendEquipment(final LivingEntity entity, final List<Pair<EquipmentSlot, ItemStack>> items) {
        if (!(entity instanceof final ServerPlayer player)) {
            return false;
        }
        final Target target = player.revivalObfuscator.frozen;
        final RevivalSettings settings = Revival.settings();
        final FrozenViewSettings view = active(settings);
        if (target == null || view == null) {
            return false;
        }
        int changed = 0;
        for (int i = 0; i < items.size(); i++) {
            changed |= bit(items.get(i).getFirst());
        }
        if (changed == 0) {
            return false;
        }
        final ItemStack oldMain = target.main;
        final ItemStack oldOff = target.off;
        for (int i = 0; i < items.size(); i++) {
            final Pair<EquipmentSlot, ItemStack> item = items.get(i);
            if (item.getFirst() == EquipmentSlot.MAINHAND) {
                target.main = item.getSecond();
            } else if (item.getFirst() == EquipmentSlot.OFFHAND) {
                target.off = item.getSecond();
            }
        }
        final ChunkMap.TrackedEntity tracked = player.moonrise$getTrackedEntity();
        if (tracked == null) {
            return false;
        }
        // The hand slots whose change would freeze for a viewer who can't see the player, worked out once
        final Identifier oldMainKey = key(oldMain);
        final Identifier oldOffKey = key(oldOff);
        final Identifier mainKey = key(target.main);
        final Identifier offKey = key(target.off);
        int candidates = 0;
        if ((changed & MAIN) != 0 && slot(false, false, oldMainKey, mainKey, view.handItems(), view.handItemsOnRemoval()) == FREEZE) {
            candidates |= MAIN;
        }
        if ((changed & OFF) != 0 && slot(false, false, oldOffKey, offKey, view.handItems(), view.handItemsOnRemoval()) == FREEZE) {
            candidates |= OFF;
        }
        final ClientboundSetEquipmentPacket[] packets = SCRATCH.get().equipment;
        packets[0] = new ClientboundSetEquipmentPacket(player.getId(), items, true); // Paper - data sanitization
        final double nearSq = settings.perceptionGate().nearRadius() * settings.perceptionGate().nearRadius();
        // A frozen hand is compared with what its viewer has once per snapshot, not once per viewer: the viewers frozen
        // by one change hold the same stack
        // shortcut: one remembered snapshot per slot, so viewers frozen at different times on the same item take turns and compare again; a small identity map if "compared" on /revival status climbs in fights
        final ItemStack[] compared = new ItemStack[HANDS + 1];
        final boolean[] same = new boolean[HANDS + 1];
        for (final ServerPlayerConnection connection : tracked.seenBy) {
            final ServerPlayer viewer = connection.getPlayer();
            Viewer pair = target.pairs.get(viewer.getId());
            final int route = route(pair != null, candidates);
            if (route == AS_IS) {
                connection.send(packets[0]);
                continue;
            }
            final byte answer = route == TESTED ? decide(viewer, player, view, settings) : exits(viewer, player, nearSq);
            if (answer == PerceptionGate.PERCEIVED) {
                if (pair != null) {
                    catchUp(target, pair, pair.mask);
                    target.pairs.remove(viewer.getId());
                }
                connection.send(packets[0]);
                continue;
            }
            int withheld = 0;
            for (int slotBit = MAIN; slotBit <= OFF; slotBit <<= 1) {
                if ((changed & slotBit) == 0) {
                    continue;
                }
                final boolean frozen = pair != null && (pair.mask & slotBit) != 0;
                final ItemStack now = slotBit == MAIN ? target.main : target.off;
                final ItemStack old = slotBit == MAIN ? oldMain : oldOff;
                boolean back = false;
                if (frozen) {
                    final ItemStack snapshot = pair.hand(slotBit);
                    if (snapshot.getItem() == now.getItem()) { // another item never matches, and must not displace the remembered one
                        if (snapshot != compared[slotBit]) {
                            compared[slotBit] = snapshot;
                            same[slotBit] = sameToViewer(player, snapshot, now);
                        }
                        back = same[slotBit];
                    }
                }
                final int rule = slot(frozen, back, slotBit == MAIN ? oldMainKey : oldOffKey,
                    slotBit == MAIN ? mainKey : offKey, view.handItems(), view.handItemsOnRemoval());
                if (rule == SEND) {
                    continue;
                }
                withheld |= slotBit;
                if (rule == FREEZE) {
                    if (pair == null) {
                        pair = new Viewer(target, viewer);
                        target.pairs.put(viewer.getId(), pair);
                    }
                    pair.mask |= slotBit;
                    pair.hand(slotBit, old);
                } else if (rule == UNFREEZE) {
                    pair.mask &= ~slotBit;
                }
            }
            if (pair != null && pair.mask == 0) {
                target.pairs.remove(viewer.getId());
            }
            if (withheld == 0) {
                connection.send(packets[0]);
            } else if (items.size() > Integer.bitCount(withheld)) {
                if (packets[withheld] == null) {
                    packets[withheld] = new ClientboundSetEquipmentPacket(player.getId(), without(items, withheld), true); // Paper - data sanitization
                }
                connection.send(packets[withheld]);
            }
        }
        java.util.Arrays.fill(packets, null);
        return true;
    }

    /**
     * From {@code ServerEntity.sendPairingData}: the data values a newly paired viewer gets, deciding now whether it
     * can see the player. One who can't gets neutral values for the gated ones and is frozen there. World thread.
     */
    public static @Nullable List<SynchedEntityData.DataValue<?>> pairingData(final Entity entity, final ServerPlayer viewer, final @Nullable List<SynchedEntityData.DataValue<?>> values) {
        if (!(entity instanceof final ServerPlayer player) || viewer == player) {
            return values;
        }
        final RevivalSettings settings = Revival.settings();
        final FrozenViewSettings view = active(settings);
        if (view == null) {
            return values;
        }
        Target target = player.revivalObfuscator.frozen;
        if (target == null || target.level != player.level()) {
            target = target(player, (ServerLevel) player.level());
        }
        target.pairs.remove(viewer.getId());
        final SynchedEntityData data = player.getEntityData();
        final byte flags = data.get(Data.FLAGS);
        final List<ParticleOptions> particles = data.get(Data.PARTICLES);
        final boolean ambient = data.get(Data.AMBIENCE);
        final byte answer = decide(viewer, player, view, settings);
        int mask = 0;
        if (answer != PerceptionGate.PERCEIVED) {
            if ((flags & USING_BITS) != 0) {
                mask |= FLAGS;
            }
            if (view.effectParticles() && (!particles.isEmpty() || ambient || player.isFullyFrozen())) {
                mask |= PARTICLES;
            }
            if (view.handItems().contains(key(player.getItemBySlot(EquipmentSlot.MAINHAND)))) {
                mask |= MAIN;
            }
            if (view.handItems().contains(key(player.getItemBySlot(EquipmentSlot.OFFHAND)))) {
                mask |= OFF;
            }
        }
        if (mask != 0) {
            final Viewer pair = new Viewer(target, viewer);
            pair.mask = mask;
            target.pairs.put(viewer.getId(), pair);
        }
        final List<SynchedEntityData.DataValue<?>> result = new ArrayList<>(values == null ? 4 : values.size() + 1);
        if (values != null) {
            for (int i = 0; i < values.size(); i++) {
                final SynchedEntityData.DataValue<?> value = values.get(i);
                if (value.id() != Data.FLAGS_ID && value.id() != Data.PARTICLES_ID && value.id() != Data.AMBIENCE_ID && value.id() != Data.FROZEN_ID) {
                    result.add(value);
                }
            }
        }
        result.add(SynchedEntityData.DataValue.create(Data.FLAGS, (mask & FLAGS) != 0 ? (byte) (flags & ~USING_BITS) : flags));
        result.add(SynchedEntityData.DataValue.create(Data.PARTICLES, (mask & PARTICLES) != 0 ? List.of() : particles));
        result.add(SynchedEntityData.DataValue.create(Data.AMBIENCE, (mask & PARTICLES) == 0 && ambient));
        result.add(SynchedEntityData.DataValue.create(Entity.DATA_TICKS_FROZEN, answer != PerceptionGate.PERCEIVED && view.effectParticles() ? 0 : player.getTicksFrozen()));
        return result;
    }

    /** From {@code ServerEntity.sendPairingData}: leaves the frozen hand slots out of a newly paired viewer's equipment. World thread. */
    public static void pairingEquipment(final Entity entity, final ServerPlayer viewer, final List<Pair<EquipmentSlot, ItemStack>> slots) {
        if (!(entity instanceof final ServerPlayer player)) {
            return;
        }
        final Target target = player.revivalObfuscator.frozen;
        final Viewer pair = target == null ? null : target.pairs.get(viewer.getId());
        if (pair == null || (pair.mask & HANDS) == 0) {
            return;
        }
        for (int i = slots.size() - 1; i >= 0; i--) {
            if ((pair.mask & bit(slots.get(i).getFirst())) != 0) {
                slots.remove(i);
            }
        }
    }

    // Decisions ---------------------------------------------------------------------------------------------------

    /**
     * What happens to one hand slot's change for a viewer who can't see the player: {@link #SEND}, {@link #FREEZE}
     * (withheld, and frozen from now on), {@link #HOLD} (withheld, already frozen) or {@link #UNFREEZE} (withheld, as
     * the viewer already has the new item, and no longer frozen).
     */
    static int slot(final boolean frozen, final boolean backToSnapshot, final Identifier old, final Identifier now,
                    final Set<Identifier> handItems, final Set<Identifier> handItemsOnRemoval) {
        if (frozen) {
            return backToSnapshot ? UNFREEZE : HOLD;
        }
        return handItems.contains(old) || handItems.contains(now) || handItemsOnRemoval.contains(old) ? FREEZE : SEND;
    }

    /**
     * How a viewer is handled for an equipment change: {@link #AS_IS} (nothing frozen and nothing that could freeze:
     * sent whole, no test), {@link #HELD} (already frozen: treated as not seeing unless it sees everyone or is within
     * {@code near-radius}, left to its cadence retest) or {@link #TESTED} (nothing frozen, but a slot could freeze).
     */
    static int route(final boolean frozen, final int candidates) {
        return frozen ? HELD : candidates == 0 ? AS_IS : TESTED;
    }

    /** Whether a frozen hand is back to what the viewer has: the same stack, or one other players get the same bytes for. */
    private static boolean sameToViewer(final ServerPlayer player, final ItemStack snapshot, final ItemStack now) {
        return ItemStack.matches(now, snapshot) || EquipmentUpdates.sameToOthers(player, snapshot, now);
    }

    /** The retest interval in ticks for a frozen viewer at {@code distanceSq}, doubled when only particles are frozen. */
    static int interval(final double distanceSq, final boolean particlesOnly) {
        final int tier = tier(distanceSq);
        final int ticks = tier == 0 ? NEAR_TICKS : tier == 1 ? MID_TICKS : FAR_TICKS;
        return particlesOnly ? ticks * 2 : ticks;
    }

    static int tier(final double distanceSq) {
        return distanceSq <= NEAR_TIER * NEAR_TIER ? 0 : distanceSq <= MID_TIER * MID_TIER ? 1 : 2;
    }

    /** Whether a viewer is due a retest this tick; viewers are spread over the interval by id. */
    static boolean due(final int tick, final int viewerId, final int interval) {
        return Math.floorMod(tick + viewerId, interval) == 0;
    }

    /** {@code max-distance} squared; 0 is no limit. */
    static double maxDistanceSq(final FrozenViewSettings view) {
        return view.maxDistance() > 0.0 ? view.maxDistance() * view.maxDistance() : Double.POSITIVE_INFINITY;
    }

    /**
     * Whether the viewer can see the player: {@link PerceptionGate#PERCEIVED} when it sees everyone or is within
     * {@code near-radius}, {@link PerceptionGate#HIDDEN} beyond {@code max-distance}, otherwise the perception gate's
     * line-of-sight test on frozen view's cap. Out of budget is {@link PerceptionGate#PERCEIVED}: nothing is frozen
     * without a test.
     */
    private static byte decide(final ServerPlayer viewer, final ServerPlayer player, final FrozenViewSettings view, final RevivalSettings settings) {
        if (PerceptionGate.seesEveryone(viewer)) {
            return PerceptionGate.PERCEIVED;
        }
        final double distanceSq = viewer.distanceToSqr(player);
        final double near = settings.perceptionGate().nearRadius();
        if (distanceSq <= near * near) {
            return PerceptionGate.PERCEIVED;
        }
        if (distanceSq > maxDistanceSq(view)) {
            return PerceptionGate.HIDDEN;
        }
        return PerceptionGate.testPlayer(viewer, player, settings, PerceptionGate.POOL_FROZEN, view.blockChecksPerTick()) == PerceptionGate.HIDDEN
            ? PerceptionGate.HIDDEN : PerceptionGate.PERCEIVED;
    }

    /** {@link #decide}'s exits that need no test: {@link PerceptionGate#PERCEIVED}, else {@link PerceptionGate#HIDDEN}. */
    private static byte exits(final ServerPlayer viewer, final ServerPlayer player, final double nearSq) {
        return PerceptionGate.seesEveryone(viewer) || viewer.distanceToSqr(player) <= nearSq ? PerceptionGate.PERCEIVED : PerceptionGate.HIDDEN;
    }

    // State -------------------------------------------------------------------------------------------------------

    /** A new target with the player's current values, which go to the player and its trackers as a baseline. */
    private static Target target(final ServerPlayer player, final ServerLevel level) {
        final Target target = new Target(player, level);
        player.revivalObfuscator.frozen = target;
        final ClientboundSetEntityDataPacket baseline = new ClientboundSetEntityDataPacket(player.getId(), List.of(
            SynchedEntityData.DataValue.create(Data.FLAGS, target.flags),
            SynchedEntityData.DataValue.create(Data.PARTICLES, target.particles),
            SynchedEntityData.DataValue.create(Data.AMBIENCE, target.ambient),
            SynchedEntityData.DataValue.create(Entity.DATA_TICKS_FROZEN, target.frozenTicks)));
        broadcast(player, baseline);
        return target;
    }

    /** Catches every frozen viewer up and forgets the player's state. {@code off}: frozen view was turned off. */
    private static void release(final ServerPlayer player, final boolean off) {
        final Target target = player.revivalObfuscator.frozen;
        if (target == null) {
            return;
        }
        player.revivalObfuscator.frozen = null;
        for (final Viewer pair : target.pairs.values()) {
            if (!pair.viewer.isRemoved()) {
                catchUp(target, pair, pair.mask);
            }
        }
        target.pairs.clear();
        final SynchedEntityData data = player.getEntityData();
        if (off) {
            // The tracker's own flush is back: it sends these, and refreshes the values it pairs new viewers with
            data.markDirty(Data.FLAGS);
            data.markDirty(Data.PARTICLES);
            data.markDirty(Data.AMBIENCE);
            data.markDirty(Entity.DATA_TICKS_FROZEN);
            return;
        }
        // Changes since the last tick were taken out of the dirty flush
        broadcast(player, new ClientboundSetEntityDataPacket(player.getId(), List.of(
            SynchedEntityData.DataValue.create(Data.FLAGS, data.get(Data.FLAGS)),
            SynchedEntityData.DataValue.create(Data.PARTICLES, data.get(Data.PARTICLES)),
            SynchedEntityData.DataValue.create(Data.AMBIENCE, data.get(Data.AMBIENCE)),
            SynchedEntityData.DataValue.create(Entity.DATA_TICKS_FROZEN, data.get(Entity.DATA_TICKS_FROZEN)))));
    }

    private static void broadcast(final ServerPlayer player, final ClientboundSetEntityDataPacket packet) {
        player.connection.send(packet);
        final ChunkMap.TrackedEntity tracked = player.moonrise$getTrackedEntity();
        if (tracked != null) {
            tracked.sendToTrackingPlayers(packet);
        }
    }

    /**
     * Sends the player's gated data changes since the last tick to itself and to the viewers who can see it; the rest
     * are frozen where they were.
     */
    private static void syncData(final Target target, final FrozenViewSettings view, final RevivalSettings settings) {
        final ServerPlayer player = target.player;
        final SynchedEntityData data = player.getEntityData();
        final byte flags = data.get(Data.FLAGS);
        final List<ParticleOptions> particles = data.get(Data.PARTICLES);
        final boolean ambient = data.get(Data.AMBIENCE);
        final int frozenTicks = data.get(Entity.DATA_TICKS_FROZEN);
        final boolean shaking = player.isFullyFrozen();
        if (view.effectParticles() && frozenTicks != target.frozenTicks) {
            // Its own client draws the frost on its screen from every value. Other clients only shake a fully frozen
            // player, so they get the value below, when that starts or stops, and not once a tick while it climbs
            player.connection.send(new ClientboundSetEntityDataPacket(player.getId(), List.of(SynchedEntityData.DataValue.create(Entity.DATA_TICKS_FROZEN, frozenTicks))));
        }
        target.frozenTicks = frozenTicks;
        final boolean flagsChanged = flags != target.flags;
        // A list is replaced, never changed in place
        final boolean particlesChanged = view.effectParticles() && (particles != target.particles || ambient != target.ambient || shaking != target.shaking);
        if (!view.effectParticles()) {
            target.particles = particles;
            target.ambient = ambient;
            target.shaking = shaking;
        }
        if (!flagsChanged && !particlesChanged) {
            return;
        }
        final List<SynchedEntityData.DataValue<?>> values = new ArrayList<>(4);
        if (flagsChanged) {
            values.add(SynchedEntityData.DataValue.create(Data.FLAGS, flags));
        }
        if (particlesChanged) {
            values.add(SynchedEntityData.DataValue.create(Data.PARTICLES, particles));
            values.add(SynchedEntityData.DataValue.create(Data.AMBIENCE, ambient));
            values.add(SynchedEntityData.DataValue.create(Entity.DATA_TICKS_FROZEN, frozenTicks));
        }
        final ClientboundSetEntityDataPacket truth = new ClientboundSetEntityDataPacket(player.getId(), values);
        player.connection.send(truth);
        final ChunkMap.TrackedEntity tracked = player.moonrise$getTrackedEntity();
        if (tracked != null) {
            final double nearSq = settings.perceptionGate().nearRadius() * settings.perceptionGate().nearRadius();
            for (final ServerPlayerConnection connection : tracked.seenBy) {
                final ServerPlayer viewer = connection.getPlayer();
                Viewer pair = target.pairs.get(viewer.getId());
                // A viewer already frozen is left to its cadence retest; only one with nothing frozen is tested here
                final byte answer = pair == null ? decide(viewer, player, view, settings) : exits(viewer, player, nearSq);
                if (answer == PerceptionGate.PERCEIVED) {
                    if (pair != null) {
                        catchUp(target, pair, pair.mask);
                        target.pairs.remove(viewer.getId());
                    }
                    connection.send(truth);
                    continue;
                }
                int freeze = 0;
                int unfreeze = 0;
                byte viewerUsing = (byte) (flags & USING_BITS);
                if (flagsChanged) {
                    final boolean frozen = pair != null && (pair.mask & FLAGS) != 0;
                    final byte has = frozen ? pair.using : (byte) (target.flags & USING_BITS);
                    if (viewerUsing != has) {
                        freeze |= frozen ? 0 : FLAGS;
                        viewerUsing = has;
                    } else if (frozen) {
                        unfreeze |= FLAGS;
                    }
                }
                if (particlesChanged) {
                    final boolean frozen = pair != null && (pair.mask & PARTICLES) != 0;
                    final List<ParticleOptions> hasParticles = frozen ? pair.particles : target.particles;
                    final boolean hasAmbient = frozen ? pair.ambient : target.ambient;
                    final boolean hasShaking = frozen ? pair.shaking : target.shaking;
                    if (!Objects.equals(particles, hasParticles) || ambient != hasAmbient || shaking != hasShaking) {
                        freeze |= frozen ? 0 : PARTICLES;
                    } else if (frozen) {
                        unfreeze |= PARTICLES;
                    }
                }
                if (freeze != 0 && pair == null) {
                    pair = new Viewer(target, viewer);
                    target.pairs.put(viewer.getId(), pair);
                }
                if (pair != null) {
                    if ((freeze & FLAGS) != 0) {
                        pair.using = (byte) (target.flags & USING_BITS);
                    }
                    if ((freeze & PARTICLES) != 0) {
                        pair.particles = target.particles;
                        pair.ambient = target.ambient;
                        pair.shaking = target.shaking;
                    }
                    pair.mask = (pair.mask | freeze) & ~unfreeze;
                    if (pair.mask == 0) {
                        target.pairs.remove(viewer.getId());
                    }
                }
                // Flag bits other than the using ones still go out, under what the viewer has for those
                if (flagsChanged && (flags & ~USING_BITS) != (target.flags & ~USING_BITS)) {
                    connection.send(new ClientboundSetEntityDataPacket(player.getId(), List.of(
                        SynchedEntityData.DataValue.create(Data.FLAGS, (byte) ((flags & ~USING_BITS) | viewerUsing)))));
                }
            }
        }
        target.flags = flags;
        target.particles = particles;
        target.ambient = ambient;
        target.shaking = shaking;
    }

    /** Sends a viewer the real values of the fields in {@code fields}, as ordinary packets. */
    private static void catchUp(final Target target, final Viewer pair, final int fields) {
        final ServerPlayer player = target.player;
        if ((fields & (FLAGS | PARTICLES)) != 0) {
            final List<SynchedEntityData.DataValue<?>> values = new ArrayList<>(4);
            if ((fields & FLAGS) != 0) {
                values.add(SynchedEntityData.DataValue.create(Data.FLAGS, target.flags));
            }
            if ((fields & PARTICLES) != 0) {
                values.add(SynchedEntityData.DataValue.create(Data.PARTICLES, target.particles));
                values.add(SynchedEntityData.DataValue.create(Data.AMBIENCE, target.ambient));
                values.add(SynchedEntityData.DataValue.create(Entity.DATA_TICKS_FROZEN, target.frozenTicks));
            }
            pair.viewer.connection.send(new ClientboundSetEntityDataPacket(player.getId(), values));
        }
        if ((fields & HANDS) != 0) {
            final List<Pair<EquipmentSlot, ItemStack>> slots = new ArrayList<>(2);
            if ((fields & MAIN) != 0) {
                slots.add(Pair.of(EquipmentSlot.MAINHAND, target.main));
            }
            if ((fields & OFF) != 0) {
                slots.add(Pair.of(EquipmentSlot.OFFHAND, target.off));
            }
            pair.viewer.connection.send(new ClientboundSetEquipmentPacket(player.getId(), slots, true)); // Paper - data sanitization
        }
    }

    private static List<Pair<EquipmentSlot, ItemStack>> without(final List<Pair<EquipmentSlot, ItemStack>> items, final int slots) {
        final List<Pair<EquipmentSlot, ItemStack>> result = new ArrayList<>(items.size());
        for (int i = 0; i < items.size(); i++) {
            if ((bit(items.get(i).getFirst()) & slots) == 0) {
                result.add(items.get(i));
            }
        }
        return result;
    }

    static int bit(final EquipmentSlot slot) {
        return slot == EquipmentSlot.MAINHAND ? MAIN : slot == EquipmentSlot.OFFHAND ? OFF : 0;
    }

    private static Identifier key(final ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem());
    }

    /** One player's frozen-view state, owned by its world thread. */
    public static final class Target {

        final ServerPlayer player;
        final ServerLevel level;
        /** The values last sent to the player and to the viewers who see it. */
        byte flags;
        List<ParticleOptions> particles;
        boolean ambient;
        /** Whether it is fully frozen, which other clients draw as a shake. */
        boolean shaking;
        /** The frozen ticks last sent to the player itself. */
        int frozenTicks;
        ItemStack main;
        ItemStack off;
        double x;
        double y;
        double z;
        boolean teleported;
        /** Viewer id to its frozen state; only viewers with something frozen. */
        final Int2ObjectOpenHashMap<Viewer> pairs = new Int2ObjectOpenHashMap<>();

        Target(final ServerPlayer player, final ServerLevel level) {
            this.player = player;
            this.level = level;
            final SynchedEntityData data = player.getEntityData();
            this.flags = data.get(Data.FLAGS);
            this.particles = data.get(Data.PARTICLES);
            this.ambient = data.get(Data.AMBIENCE);
            this.shaking = player.isFullyFrozen();
            this.frozenTicks = player.getTicksFrozen();
            this.main = player.getItemBySlot(EquipmentSlot.MAINHAND).copy();
            this.off = player.getItemBySlot(EquipmentSlot.OFFHAND).copy();
            this.x = player.getX();
            this.y = player.getY();
            this.z = player.getZ();
        }
    }

    /** What one viewer has for the frozen fields of a target. Neutral until frozen with something else. */
    static final class Viewer {

        final Target target;
        final ServerPlayer viewer;
        int mask;
        byte using;
        List<ParticleOptions> particles = List.of();
        boolean ambient;
        boolean shaking;
        ItemStack main = ItemStack.EMPTY;
        ItemStack off = ItemStack.EMPTY;

        Viewer(final Target target, final ServerPlayer viewer) {
            this.target = target;
            this.viewer = viewer;
        }

        ItemStack hand(final int slot) {
            return slot == MAIN ? this.main : this.off;
        }

        void hand(final int slot, final ItemStack stack) {
            if (slot == MAIN) {
                this.main = stack;
            } else {
                this.off = stack;
            }
        }
    }

    private static final class Scratch {

        /** Pairs due a test this tick: the near, middle and far tiers. */
        @SuppressWarnings("unchecked")
        final ObjectArrayList<Viewer>[] due = new ObjectArrayList[] {new ObjectArrayList<>(), new ObjectArrayList<>(), new ObjectArrayList<>()};
        /** An equipment change's packets by the hand slots left out. */
        final ClientboundSetEquipmentPacket[] equipment = new ClientboundSetEquipmentPacket[HANDS + 1];
    }

    /** LivingEntity's gated data accessors, which it keeps private. */
    static final class Data {

        static final EntityDataAccessor<Byte> FLAGS = accessor("DATA_LIVING_ENTITY_FLAGS");
        static final EntityDataAccessor<List<ParticleOptions>> PARTICLES = accessor("DATA_EFFECT_PARTICLES");
        static final EntityDataAccessor<Boolean> AMBIENCE = accessor("DATA_EFFECT_AMBIENCE_ID");
        static final int FLAGS_ID = FLAGS.id();
        static final int PARTICLES_ID = PARTICLES.id();
        static final int AMBIENCE_ID = AMBIENCE.id();
        /** The frozen ticks, gated with the particles: the Freezing effect's shake. */
        static final int FROZEN_ID = Entity.DATA_TICKS_FROZEN.id();

        @SuppressWarnings("unchecked")
        private static <T> EntityDataAccessor<T> accessor(final String name) {
            try {
                final Field field = LivingEntity.class.getDeclaredField(name);
                field.setAccessible(true);
                return (EntityDataAccessor<T>) field.get(null);
            } catch (final ReflectiveOperationException e) {
                throw new IllegalStateException("LivingEntity." + name, e);
            }
        }
    }
}
