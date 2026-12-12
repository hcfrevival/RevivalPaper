package gg.hcfr.revival.nameplate;

import gg.hcfr.revival.Revival;
import gg.hcfr.revival.api.Nameplate;
import gg.hcfr.revival.api.NameplateStyle;
import gg.hcfr.revival.api.RevivalNameplates;
import gg.hcfr.revival.config.NameplateSettings;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket;
import net.minecraft.network.syncher.SynchedEntityData.DataValue;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.phys.Vec3;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;

/**
 * Server-side nameplates: a text display that exists only in packets and rides each player on the clients that are
 * shown one. The entity tracker owns its life: it is added in the bundle that spawns the player for a viewer and
 * removed by the packet that removes the player, so a plate can neither outlive its player nor go missing. What it
 * says comes from the plugin's {@link RevivalNameplates#provider provider}, asked when a pair forms and after a
 * refresh, and only what changed is sent. Everything here runs on the main thread.
 */
public final class Nameplates {

    private static final Logger LOGGER = LogManager.getLogger("RevivalPaper");
    private static final long ERROR_LOG_INTERVAL_MILLIS = 60_000L;

    private static volatile boolean refreshAll;
    // Decided at the overworld's tick, which is the first level every tick, for every level's pass that tick
    private static boolean allThisTick;
    private static boolean placementThisTick;
    private static @Nullable NameplateSettings applied;
    private static final ArrayList<ServerPlayer> VIEWERS = new ArrayList<>();
    private static long lastErrorMillis;

    private Nameplates() {
    }

    /** Connects {@link RevivalNameplates} to this server; called once at startup. */
    public static void start() {
        RevivalNameplates.setBackend(new RevivalNameplates.Backend() {
            @Override
            public void refresh(final Player target) {
                ((CraftPlayer) target).getHandle().revivalNameplate.dirty = true;
            }

            @Override
            public void refreshViewer(final Player viewer) {
                ((CraftPlayer) viewer).getHandle().revivalNameplate.viewerDirty = true;
            }

            @Override
            public void refreshAll() {
                refreshAll = true;
            }
        });
    }

    // Hooks -------------------------------------------------------------------------------------------------------

    /**
     * {@code ServerEntity.sendPairingData}, after the player's own packets: the viewer's plate, in the same bundle.
     * Also runs when Paper re-sends a player to a viewer that already has it, which replaces the plate too.
     */
    public static void pair(final Entity entity, final ServerPlayer viewer, final Consumer<Packet<ClientGamePacketListener>> out) {
        if (!(entity instanceof final ServerPlayer target) || target == viewer) {
            return;
        }
        final NameplateState state = target.revivalNameplate;
        final NameplateState.Pair pair = state.pair(viewer);
        final Nameplate plate;
        if (pair.pulled) {
            plate = pair.next;
            pair.pulled = false;
            pair.next = null;
        } else {
            plate = shown(pull(viewer, target));
        }
        final boolean had = pair.plate != null;
        pair.plate = plate;
        if (plate != null) {
            spawn(target, state, plate, out);
        } else if (had) {
            out.accept(new ClientboundRemoveEntitiesPacket(state.plateId));
        }
    }

    /** {@code ServerEntity.removePairing}: the packet that removes the entity from the viewer, and its plate with it. */
    public static ClientboundRemoveEntitiesPacket unpair(final Entity entity, final ServerPlayer viewer) {
        if (entity instanceof final ServerPlayer target && target != viewer) {
            final NameplateState state = target.revivalNameplate;
            final NameplateState.Pair pair = state.pairs.remove(viewer);
            if (pair != null) {
                NameMask.unpaired(viewer, target, pair);
                if (pair.plate != null) {
                    return new ClientboundRemoveEntitiesPacket(entity.getId(), state.plateId);
                }
            }
        }
        return new ClientboundRemoveEntitiesPacket(entity.getId());
    }

    /**
     * {@code ClientboundSetPassengersPacket}: the id array for a vehicle with this many real passengers. A player
     * that has a plate gets one more slot, already holding the plate's id, so a passenger change never dismounts it.
     * A client that has no plate for the player ignores the id it does not know.
     */
    public static int[] passengerIds(final Entity vehicle, final int passengers) {
        if (vehicle instanceof final ServerPlayer player && player.revivalNameplate.plateId != 0) {
            final int[] ids = new int[passengers + 1];
            ids[passengers] = player.revivalNameplate.plateId;
            return ids;
        }
        return new int[passengers];
    }

    /**
     * {@code ChunkMap.tick}, before the tracker pairs and sends entity changes: applies refreshes, and re-sends the
     * style of a plate whose player started or stopped sneaking. A player nobody sees costs two field reads.
     */
    public static void tick(final ServerLevel level) {
        final MinecraftServer server = level.getServer();
        if (level == server.overworld()) {
            allThisTick = refreshAll;
            if (allThisTick) {
                refreshAll = false;
            }
            final NameplateSettings settings = Revival.settings().nameplates();
            placementThisTick = applied != null && !placed(applied, settings);
            applied = settings;
            NameMask.tick(server);
        }
        final List<ServerPlayer> players = level.players();
        // By index, and re-reading the size: a provider is plugin code and may move a player out of the level
        for (int i = 0; i < players.size(); i++) {
            final ServerPlayer target = players.get(i);
            final NameplateState state = target.revivalNameplate;
            if (state.viewerDirty) {
                state.viewerDirty = false;
                refreshViewer(players, target);
            }
            if (state.pairs.isEmpty()) {
                state.dirty = false;
                continue;
            }
            final boolean sneaking = target.isDiscrete();
            final boolean invisible = target.isInvisible();
            final boolean refresh = allThisTick || state.dirty || invisible != state.invisible;
            final boolean restyle = placementThisTick || sneaking != state.sneaking;
            state.sneaking = sneaking;
            state.invisible = invisible;
            if (refresh) {
                state.dirty = false;
                refresh(target, state);
            }
            if (restyle) {
                restyle(target, state, sneaking);
            }
        }
    }

    // Refreshing --------------------------------------------------------------------------------------------------

    private static void refresh(final ServerPlayer target, final NameplateState state) {
        // A copy of the viewers: the provider is plugin code, and hiding a player inside it would unpair mid-loop
        VIEWERS.clear();
        VIEWERS.addAll(state.pairs.keySet());
        for (int i = 0; i < VIEWERS.size(); i++) {
            final ServerPlayer viewer = VIEWERS.get(i);
            final NameplateState.Pair pair = state.pairs.get(viewer);
            if (pair != null) {
                apply(viewer, target, state, pair);
            }
        }
        VIEWERS.clear();
    }

    private static void refreshViewer(final List<ServerPlayer> players, final ServerPlayer viewer) {
        for (int i = 0; i < players.size(); i++) {
            final ServerPlayer target = players.get(i);
            final NameplateState.Pair pair = target.revivalNameplate.pairs.get(viewer);
            if (pair != null) {
                apply(viewer, target, target.revivalNameplate, pair);
            }
        }
    }

    /** Asks the provider what the viewer sees of the target now, and sends whatever differs from what it has. */
    private static void apply(final ServerPlayer viewer, final ServerPlayer target, final NameplateState state, final NameplateState.Pair pair) {
        final Nameplate pulled = pull(viewer, target);
        final Nameplate shown = shown(pulled);
        final byte identity = NameMask.identity(viewer, target, pulled);
        if (identity != pair.identity) {
            if (NameMask.swap(viewer, target, state, pair, identity, shown)) {
                return; // the player was re-sent, plate included
            }
            state.dirty = true; // inside the swap cooldown: ask again next tick
        }
        final Nameplate previous = pair.plate;
        if (shown == previous || (shown != null && shown.equals(previous))) {
            return;
        }
        pair.plate = shown;
        if (shown == null) {
            viewer.connection.send(new ClientboundRemoveEntitiesPacket(state.plateId));
        } else if (previous == null) {
            final List<Packet<? super ClientGamePacketListener>> packets = new ArrayList<>(3);
            spawn(target, state, shown, packets::add);
            viewer.connection.send(new ClientboundBundlePacket(packets));
        } else {
            final List<DataValue<?>> values = new ArrayList<>();
            if (!shown.lines().equals(previous.lines())) {
                values.add(PlateData.text(state.text(shown)));
            }
            if (!shown.style().equals(previous.style())) {
                PlateData.style(values, shown.style(), target.isDiscrete(), Revival.settings().nameplates());
            }
            if (!values.isEmpty()) {
                viewer.connection.send(new ClientboundSetEntityDataPacket(state.plateId, values));
            }
        }
    }

    /** Re-sends how every viewer's plate is drawn; viewers shown the same style share one packet. */
    private static void restyle(final ServerPlayer target, final NameplateState state, final boolean sneaking) {
        final NameplateSettings settings = Revival.settings().nameplates();
        NameplateStyle lastStyle = null;
        ClientboundSetEntityDataPacket lastPacket = null;
        for (final var entry : state.pairs.reference2ObjectEntrySet()) {
            final Nameplate plate = entry.getValue().plate;
            if (plate == null) {
                continue;
            }
            if (lastPacket == null || !plate.style().equals(lastStyle)) {
                final List<DataValue<?>> values = new ArrayList<>(9);
                if (placementThisTick) {
                    PlateData.placement(values, settings);
                }
                PlateData.style(values, plate.style(), sneaking, settings);
                lastStyle = plate.style();
                lastPacket = new ClientboundSetEntityDataPacket(state.plateId, values);
            }
            entry.getKey().connection.send(lastPacket);
        }
    }

    private static void spawn(final ServerPlayer target, final NameplateState state, final Nameplate plate, final Consumer<Packet<ClientGamePacketListener>> out) {
        final int id = state.plateId(target);
        // Spawned where it will ride, so it is never seen anywhere else
        out.accept(new ClientboundAddEntityPacket(id, state.plateUuid, target.getX(), target.getY() + target.getBbHeight(), target.getZ(),
            0.0F, 0.0F, EntityTypes.TEXT_DISPLAY, 0, Vec3.ZERO, 0.0));
        out.accept(new ClientboundSetEntityDataPacket(id, PlateData.spawn(state.text(plate), plate.style(), target.isDiscrete(), Revival.settings().nameplates())));
        out.accept(new ClientboundSetPassengersPacket(target));
    }

    /** What the provider says the viewer sees of the target; null when there is no provider or it failed. */
    static @Nullable Nameplate pull(final ServerPlayer viewer, final ServerPlayer target) {
        final BiFunction<Player, Player, @Nullable Nameplate> provider = RevivalNameplates.provider();
        if (provider == null) {
            return null;
        }
        try {
            return provider.apply(viewer.getBukkitEntity(), target.getBukkitEntity());
        } catch (final Throwable failed) {
            // A plugin's mistake must not take the entity tracker down with it; the pair simply has no plate
            final long now = System.currentTimeMillis();
            if (now - lastErrorMillis >= ERROR_LOG_INTERVAL_MILLIS) {
                lastErrorMillis = now;
                LOGGER.error("The nameplate provider failed for viewer {} and player {}; they get no plate", viewer.getScoreboardName(), target.getScoreboardName(), failed);
            }
            return null;
        }
    }

    /** The plate a client would show for this answer: null when there is none or it has no lines. */
    static @Nullable Nameplate shown(final @Nullable Nameplate plate) {
        return plate != null && !plate.lines().isEmpty() ? plate : null;
    }

    private static boolean placed(final NameplateSettings a, final NameplateSettings b) {
        return a.height() == b.height() && a.lineWidth() == b.lineWidth() && a.sneakOpacity() == b.sneakOpacity() && a.sneakViewRange() == b.sneakViewRange();
    }

    // Status ------------------------------------------------------------------------------------------------------

    /**
     * For {@code /revival status}.
     *
     * @param provider whether a plugin has set a provider
     * @param masking whether names are being masked
     * @param pairs viewer and player pairs the tracker has in view
     * @param plates pairs whose viewer is shown a plate
     * @param revealed pairs sent under the player's own name while the mask is on
     * @param anonymous pairs sent with no name and no skin
     */
    public record Stats(boolean provider, boolean masking, int pairs, int plates, int revealed, int anonymous) {
    }

    public static Stats stats(final MinecraftServer server) {
        int pairs = 0;
        int plates = 0;
        int revealed = 0;
        int anonymous = 0;
        for (final ServerPlayer player : server.getPlayerList().getPlayers()) {
            for (final NameplateState.Pair pair : player.revivalNameplate.pairs.values()) {
                pairs++;
                if (pair.plate != null) {
                    plates++;
                }
                if (pair.identity == NameMask.REVEALED) {
                    revealed++;
                } else if (pair.identity == NameMask.ANONYMOUS) {
                    anonymous++;
                }
            }
        }
        return new Stats(RevivalNameplates.provider() != null, NameMask.active(), pairs, plates, revealed, anonymous);
    }
}
