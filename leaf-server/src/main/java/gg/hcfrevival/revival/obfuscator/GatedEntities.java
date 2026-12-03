package gg.hcfrevival.revival.obfuscator;

import ca.spottedleaf.moonrise.common.list.ReferenceList;
import ca.spottedleaf.moonrise.common.misc.NearbyPlayers;
import gg.hcfrevival.revival.Revival;
import gg.hcfrevival.revival.config.PerceptionGateSettings;
import gg.hcfrevival.revival.config.RevivalSettings;
import it.unimi.dsi.fastutil.ints.Int2ByteMap;
import it.unimi.dsi.fastutil.ints.Int2ByteMaps;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.throwableitemprojectile.AbstractThrownPotion;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * The perception gate for entities: with {@code perception-gate.enabled} on, a thrown splash or lingering potion, and a
 * dropped item in {@code perception-gate.dropped-items.items}, is sent only to players who could see it. Nothing a
 * player with line of sight could see goes missing: every pairing decision errs toward sending, and a viewer whose
 * test has no budget left is sent the entity.
 * <ul>
 *   <li>A viewer is always paired when it is the thrower, sees everyone (creative, spectator or the bypass
 *       permission) or is within {@code near-radius} of the entity.</li>
 *   <li>A thrown potion is also paired to a viewer who perceived the thrower when it was thrown, or once the viewer has
 *       a line of sight to the potion's box stretched by its movement over {@code lead-ticks}; unpaired viewers are
 *       retested every 2 ticks, and a paired viewer stays paired.</li>
 *   <li>A dropped item is paired once the viewer has a line of sight to it. Unpaired viewers are retested every 4 ticks
 *       within 16 blocks and every 10 beyond; paired viewers every 10 ticks, and unpaired after two failed tests in a
 *       row.</li>
 *   <li>A thrown potion's spawn names its thrower only to viewers who perceived the thrower when they were paired;
 *       the server keeps the real owner.</li>
 * </ul>
 * Decisions run on the entity's world thread: once when the tracker starts tracking it, before its first pass, and
 * then once per tick before the tracker. The tracker only reads the published {@link GatedEntity} arrays.
 */
public final class GatedEntities {

    static final int POTION_RETEST_TICKS = 2;
    static final int ITEM_NEAR_RETEST_TICKS = 4;
    static final int ITEM_FAR_RETEST_TICKS = 10;
    static final int ITEM_PAIRED_RETEST_TICKS = 10;
    static final double ITEM_NEAR_DISTANCE = 16.0;
    /** How often an entity forgets the viewers the tracker can no longer pair. */
    static final int FORGET_TICKS = 20;
    /** An item on the ground, or anywhere, moving slower than this (0.1 blocks a tick) is tested as its whole block. */
    private static final double AT_REST_SQ = 0.1 * 0.1;

    private GatedEntities() {
    }

    // Hooks -------------------------------------------------------------------------------------------------------

    /** From {@code ChunkMap.addEntity}, before the tracker's first pass for the entity. World thread. */
    public static void track(final Entity entity, final List<Entity> gated) {
        final boolean listed = entity.revivalGate != null;
        entity.revivalGate = null;
        final RevivalSettings settings = Revival.settings();
        final PerceptionGateSettings gate = settings.perceptionGate();
        if (!gate.enabled()) {
            return;
        }
        final int kind;
        @Nullable ServerPlayer thrower = null;
        if (entity instanceof final AbstractThrownPotion potion && gate.entityThrownPotions()) {
            kind = GatedEntity.THROWN_POTION;
            thrower = potion.getOwner() instanceof final ServerPlayer player ? player : null;
        } else if (entity instanceof final ItemEntity item && gate.entityDroppedItems() && gate.droppedItems().contains(BuiltInRegistries.ITEM.getKey(item.getItem().getItem()))) {
            kind = GatedEntity.DROPPED_ITEM;
        } else {
            return;
        }
        final ServerLevel level = (ServerLevel) entity.level();
        final double range = level.getServer().getScaledTrackingDistance(org.spigotmc.TrackingRange.getEntityTrackingRange(entity, entity.getType().clientTrackingRange() * 16));
        final GatedEntity state = new GatedEntity(kind, thrower, range * range);
        update(entity, state, settings, MinecraftServer.currentTick, true);
        entity.revivalGate = state;
        if (!listed) {
            gated.add(entity);
        }
    }

    /** Once per tick, from the start of the level's tracker tick. World thread. */
    public static void tick(final ServerLevel level, final List<Entity> gated) {
        if (gated.isEmpty()) {
            return;
        }
        for (int i = gated.size() - 1; i >= 0; i--) {
            final Entity entity = gated.get(i);
            if (entity.revivalGate == null || entity.isRemoved() || entity.moonrise$getTrackedEntity() == null) {
                entity.revivalGate = null;
                final int last = gated.size() - 1;
                gated.set(i, gated.get(last));
                gated.remove(last);
            }
        }
        final RevivalSettings settings = Revival.settings();
        final int tick = MinecraftServer.currentTick;
        // Thrown potions first: they are in the air for a second or two, items wait. Each pass starts at a rotating
        // offset, so when the budget runs out it is never the same entities that go without
        final int n = gated.size();
        if (n == 0) {
            return;
        }
        PerceptionGate.state(tick).gatedEntities += n; // for /revival status
        final int start = Math.floorMod(tick, n);
        for (int kind = GatedEntity.THROWN_POTION; kind <= GatedEntity.DROPPED_ITEM; kind++) {
            for (int k = 0; k < n; k++) {
                final Entity entity = gated.get(rotated(start, k, n));
                final GatedEntity state = entity.revivalGate;
                if (state.kind == kind) {
                    update(entity, state, settings, tick, false);
                }
            }
        }
    }

    /** The k-th index of a walk over {@code n} entries that starts at {@code start}. */
    static int rotated(final int start, final int k, final int n) {
        final int index = start + k;
        return index >= n ? index - n : index;
    }

    /** The spawn packet for a viewer: a gated thrown potion names its thrower only to viewers who may see it. Any thread. */
    public static Packet<ClientGamePacketListener> addPacket(final Entity entity, final Packet<ClientGamePacketListener> packet, final ServerPlayer viewer) {
        final GatedEntity state = entity.revivalGate;
        if (state == null || state.kind != GatedEntity.THROWN_POTION || !(packet instanceof final ClientboundAddEntityPacket add) || add.getData() == 0) {
            return packet;
        }
        final PerceptionGateSettings gate = Revival.settings().perceptionGate();
        if (!gate.enabled() || !gate.entityHideUnseenThrower() || state.showsOwner(viewer.getId())) {
            return packet;
        }
        return new ClientboundAddEntityPacket(add.getId(), add.getUUID(), add.getX(), add.getY(), add.getZ(), add.getXRot(), add.getYRot(), add.getType(), 0,
            add.getMovement(), add.getYHeadRot());
    }

    // Decisions ---------------------------------------------------------------------------------------------------

    private static void update(final Entity entity, final GatedEntity state, final RevivalSettings settings, final int tick, final boolean first) {
        final PerceptionGateSettings gate = settings.perceptionGate();
        if (!gate.enabled() || !(state.kind == GatedEntity.THROWN_POTION ? gate.entityThrownPotions() : gate.entityDroppedItems())) {
            state.open();
            return;
        }
        final ServerLevel level = (ServerLevel) entity.level();
        final @Nullable ReferenceList<ServerPlayer> viewers = level.moonrise$getNearbyPlayers().getPlayers(entity.chunkPosition(), NearbyPlayers.NearbyMapType.VIEW_DISTANCE);
        final double nearSq = gate.nearRadius() * gate.nearRadius();
        // The box, stretched toward where the entity will be in lead-ticks
        final AABB box = entity.getBoundingBox();
        final Vec3 motion = entity.getDeltaMovement();
        final int lead = settings.playerObfuscator().leadTicks();
        final double lx = motion.x * lead;
        final double ly = motion.y * lead;
        final double lz = motion.z * lead;
        final double minX = box.minX + Math.min(lx, 0.0);
        final double minY = box.minY + Math.min(ly, 0.0);
        final double minZ = box.minZ + Math.min(lz, 0.0);
        final double maxX = box.maxX + Math.max(lx, 0.0);
        final double maxY = box.maxY + Math.max(ly, 0.0);
        final double maxZ = box.maxZ + Math.max(lz, 0.0);
        // An item at rest is tested as its whole block, an answer shared by everything in that block: a pile costs
        // one test per viewer, and the larger box only errs toward sending
        final boolean wholeBlock = state.kind == GatedEntity.DROPPED_ITEM && motion.horizontalDistanceSqr() < AT_REST_SQ && (entity.onGround() || motion.lengthSqr() < AT_REST_SQ);
        final int cap = gate.entityBlockChecksPerTick();
        for (int i = 0, n = viewers == null ? 0 : viewers.size(); i < n; i++) {
            final ServerPlayer viewer = viewers.getUnchecked(i);
            final int id = viewer.getId();
            final double dx = viewer.getX() - entity.getX();
            final double dz = viewer.getZ() - entity.getZ();
            final double distanceSq = dx * dx + dz * dz;
            if (distanceSq > state.rangeSq) {
                continue;
            }
            final byte flags = state.viewers.get(id);
            if (isThrower(entity, state, viewer) || PerceptionGate.seesEveryone(viewer) || viewer.distanceToSqr(entity) <= nearSq) {
                state.set(id, flags, paired(flags, state, viewer));
                continue;
            }
            if (!due(state.kind, flags, tick, id, distanceSq)) {
                continue;
            }
            final byte answer = first && state.thrower != null && PerceptionGate.perceives(viewer, state.thrower)
                ? PerceptionGate.PERCEIVED
                : wholeBlock
                    ? PerceptionGate.testBlock(viewer, level, entity.blockPosition(), settings, PerceptionGate.POOL_ENTITIES, cap)
                    : PerceptionGate.testBox(viewer, entity, minX, minY, minZ, maxX, maxY, maxZ, settings, PerceptionGate.POOL_ENTITIES, cap);
            final byte next = afterTest(state.kind, flags, answer);
            state.set(id, flags, (next & GatedEntity.PAIRED) != 0 && !isPaired(flags) ? paired(flags, state, viewer) : next);
        }
        // A viewer the tracker can no longer pair is not in the list above, so nothing else would forget it. Once a
        // second is enough: until then it only keeps its last answer, and the tracker doesn't pair it out of range
        if (forgetsNow(tick, entity.getId())) {
            final ChunkMap chunkMap = level.getChunkSource().chunkMap;
            for (final ObjectIterator<Int2ByteMap.Entry> it = Int2ByteMaps.fastIterator(state.viewers); it.hasNext(); ) {
                final Int2ByteMap.Entry entry = it.next();
                if (!pairable(level.getEntity(entry.getIntKey()), entity, chunkMap, state.rangeSq)) {
                    state.forget(entry.getByteValue());
                    it.remove();
                }
            }
        }
        state.publish();
    }

    private static boolean isThrower(final Entity entity, final GatedEntity state, final ServerPlayer viewer) {
        if (state.kind == GatedEntity.THROWN_POTION) {
            return viewer == state.thrower;
        }
        final var thrower = ((ItemEntity) entity).thrower;
        return thrower != null && thrower.matches(viewer);
    }

    /** The viewer's flags once paired: a thrown potion keeps whether it may name the thrower, decided now. */
    private static byte paired(final byte flags, final GatedEntity state, final ServerPlayer viewer) {
        if (isPaired(flags)) {
            return (byte) (flags & ~(GatedEntity.FAILED | GatedEntity.PENDING));
        }
        final boolean owner = state.kind == GatedEntity.THROWN_POTION && (state.thrower == null || PerceptionGate.perceives(viewer, state.thrower));
        return (byte) (GatedEntity.PAIRED | (owner ? GatedEntity.OWNER : 0));
    }

    private static boolean isPaired(final byte flags) {
        return flags != GatedEntity.ABSENT && (flags & GatedEntity.PAIRED) != 0;
    }

    /** Whether the tracker could still pair the viewer with the entity: in its level, within range, with its chunk sent. */
    private static boolean pairable(final @Nullable Entity viewer, final Entity entity, final ChunkMap chunkMap, final double rangeSq) {
        if (!(viewer instanceof final ServerPlayer player)) {
            return false;
        }
        final double dx = player.getX() - entity.getX();
        final double dz = player.getZ() - entity.getZ();
        return dx * dx + dz * dz <= rangeSq && chunkMap.isChunkTracked(player, entity.chunkPosition().x(), entity.chunkPosition().z());
    }

    /**
     * Whether a viewer that needs a test gets one this tick: a new or pending viewer at once; a thrown potion's unpaired viewers
     * every {@link #POTION_RETEST_TICKS} and its paired ones never; an item's unpaired viewers every
     * {@link #ITEM_NEAR_RETEST_TICKS} within {@link #ITEM_NEAR_DISTANCE} and {@link #ITEM_FAR_RETEST_TICKS} beyond, and
     * its paired ones every {@link #ITEM_PAIRED_RETEST_TICKS}.
     */
    static boolean due(final int kind, final byte flags, final int tick, final int viewerId, final double distanceSq) {
        if (flags == GatedEntity.ABSENT || (flags & GatedEntity.PENDING) != 0) {
            return true;
        }
        final boolean paired = (flags & GatedEntity.PAIRED) != 0;
        final int interval;
        if (kind == GatedEntity.THROWN_POTION) {
            if (paired) {
                return false;
            }
            interval = POTION_RETEST_TICKS;
        } else {
            interval = paired ? ITEM_PAIRED_RETEST_TICKS : distanceSq <= ITEM_NEAR_DISTANCE * ITEM_NEAR_DISTANCE ? ITEM_NEAR_RETEST_TICKS : ITEM_FAR_RETEST_TICKS;
        }
        return Math.floorMod(tick + viewerId, interval) == 0;
    }

    /** Whether an entity forgets its unpairable viewers on this tick: once every {@link #FORGET_TICKS}, entities spread over them by id. */
    static boolean forgetsNow(final int tick, final int entityId) {
        return Math.floorMod(tick + entityId, FORGET_TICKS) == 0;
    }

    /**
     * A viewer's flags after a test: a line of sight pairs it; a failed test leaves an unpaired viewer unpaired and
     * unpairs a paired item only on the second failure in a row (a thrown potion stays paired); no answer (out of
     * budget) pairs an unpaired viewer, so nobody goes without the entity for lack of a test, and marks the viewer
     * {@link GatedEntity#PENDING}, so one that was already paired is tested on the next tick whatever its interval.
     * The {@link GatedEntity#OWNER} flag is the caller's.
     */
    static byte afterTest(final int kind, final byte flags, final byte answer) {
        if (answer == PerceptionGate.TEST) {
            return (byte) ((flags == GatedEntity.ABSENT ? 0 : flags) | GatedEntity.PAIRED | GatedEntity.PENDING);
        }
        final byte base = (byte) (flags == GatedEntity.ABSENT ? 0 : flags & ~GatedEntity.PENDING);
        if (answer == PerceptionGate.PERCEIVED) {
            return (byte) ((base | GatedEntity.PAIRED) & ~GatedEntity.FAILED);
        }
        if ((base & GatedEntity.PAIRED) == 0 || kind == GatedEntity.THROWN_POTION) {
            return base;
        }
        return (base & GatedEntity.FAILED) != 0 ? 0 : (byte) (base | GatedEntity.FAILED);
    }
}
