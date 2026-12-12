package gg.hcfr.revival.nameplate;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.PropertyMap;
import gg.hcfr.revival.Revival;
import gg.hcfr.revival.api.Nameplate;
import gg.hcfr.revival.api.RevivalNameplates;
import gg.hcfr.revival.config.NameplateSettings;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.GameProfileArgument;
import net.minecraft.commands.arguments.ScoreHolderArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundCustomChatCompletionsPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket.Action;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket.Entry;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.Team;
import org.jspecify.annotations.Nullable;

/**
 * The name mask: other players reach a client under one shared profile name, so nothing on it maps an entity to a
 * name. The tab list keeps real names through display names (the viewer's own team colours included), command and
 * chat completions keep real names, and the nameplate provider draws the names over heads.
 * <p>
 * Each viewer's player-list entry for a player has one of three identities. {@link #DEFAULT} is the mask name with
 * the player's skin while {@code nameplates.mask-names.enabled} is on, and the untouched entry while it is off.
 * {@link #REVEALED} is the untouched entry while the mask is on, for an invisible player the viewer's scoreboard team
 * shows translucent: the client decides that from the name, so it needs the real one. {@link #ANONYMOUS} is the mask
 * name with no skin, asked for by {@link Nameplate#anonymous()}, mask on or off. A client cannot rename an entry it
 * holds, so a change of identity re-sends the player. Only pairs the entity tracker has in view hold anything but
 * the default, and the default comes back when they leave view.
 */
public final class NameMask {

    public static final byte DEFAULT = 0;
    public static final byte REVEALED = 1;
    public static final byte ANONYMOUS = 2;

    private static final String TEAM = "revival_mask";
    private static final int NAME_SWEEP_INTERVAL_TICKS = 1200;
    /** A change of the switch or the mask name reaches every client within this many ticks. */
    private static final int RESYNC_TICKS = 100;

    private static volatile boolean active;
    private static volatile String maskName = Revival.settings().nameplates().maskName();
    private static @Nullable ClientboundSetPlayerTeamPacket teamPacket;
    private static @Nullable String teamPacketName;
    // Viewers still to be sent every other player again after the switch or the mask name changed
    private static final ArrayDeque<UUID> RESYNC = new ArrayDeque<>();
    private static int resyncPerTick;
    // Team changes since the last tick, as the names they touched on each scoreboard. Plugins change teams off the
    // main thread often enough that this is locked rather than trusted
    private static final Map<Scoreboard, Set<String>> CHANGED = new IdentityHashMap<>();
    // The real name each masked player was offered to chat completion under, to take it back when their entry goes
    private static final Map<UUID, String> COMPLETIONS = new ConcurrentHashMap<>();

    private NameMask() {
    }

    /** Whether names are being masked: the switch is on and a nameplate provider is drawing the real ones. */
    public static boolean active() {
        return active;
    }

    // Hooks -------------------------------------------------------------------------------------------------------

    /** {@code ServerCommonPacketListenerImpl.send}: every packet on its way out; two type checks for all but two kinds. */
    public static Packet<?> outgoing(final ServerCommonPacketListenerImpl listener, final Packet<?> packet) {
        if (packet instanceof final ClientboundPlayerInfoUpdatePacket info) {
            return listener instanceof final ServerGamePacketListenerImpl game ? rewrite(game.player, info) : packet;
        }
        if (packet instanceof final ClientboundPlayerInfoRemovePacket remove && listener instanceof final ServerGamePacketListenerImpl game) {
            removed(game.player, remove);
        }
        return packet;
    }

    /**
     * {@code ServerEntity.sendPairingData}, before the player's own packets: asks the provider once for this pairing,
     * and if the viewer should have the player under another identity, puts that list entry ahead of the spawn.
     */
    public static void pairing(final Entity entity, final ServerPlayer viewer, final Consumer<Packet<ClientGamePacketListener>> out) {
        if (!(entity instanceof final ServerPlayer target) || target == viewer || RevivalNameplates.provider() == null) {
            return;
        }
        final NameplateState.Pair pair = target.revivalNameplate.pair(viewer);
        if (pair.pulled) {
            return; // a resync asked already, and its entry is ahead of this in the same bundle
        }
        final Nameplate pulled = Nameplates.pull(viewer, target);
        pair.next = Nameplates.shown(pulled);
        pair.pulled = true;
        final byte identity = identity(viewer, target, pulled);
        if (identity != pair.identity) {
            pair.identity = identity;
            pair.swapTick = MinecraftServer.currentTick;
            out.accept(new ClientboundPlayerInfoRemovePacket(List.of(target.getUUID())));
            out.accept(rewrite(viewer, ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(List.of(target), viewer)));
        }
    }

    /** {@code ClientboundCommandsPacket}: whether the client must ask the server to complete this argument. */
    public static boolean asksServer(final Object argumentType) {
        // The client completes these from its player list, which holds the mask name
        return active && (argumentType instanceof EntityArgument || argumentType instanceof GameProfileArgument || argumentType instanceof ScoreHolderArgument);
    }

    /** {@code Scoreboard.addPlayerToTeam} and {@code removePlayerFromTeam}: the name's team colours changed on this board. */
    public static void entryChanged(final Scoreboard board, final String name) {
        if (RevivalNameplates.provider() == null) {
            return;
        }
        synchronized (CHANGED) {
            CHANGED.computeIfAbsent(board, ignored -> new HashSet<>()).add(name);
        }
    }

    /** {@code ServerScoreboard.onTeamChanged} and {@code onTeamRemoved}: every member's team colours changed. */
    public static void teamChanged(final Scoreboard board, final PlayerTeam team) {
        if (RevivalNameplates.provider() == null || team.getPlayers().isEmpty()) {
            return;
        }
        synchronized (CHANGED) {
            CHANGED.computeIfAbsent(board, ignored -> new HashSet<>()).addAll(team.getPlayers());
        }
    }

    // Per tick ----------------------------------------------------------------------------------------------------

    /** Once a tick, from {@link Nameplates#tick}: applies a changed switch or mask name, a few viewers a tick, and sends changed tab names. */
    static void tick(final MinecraftServer server) {
        final NameplateSettings settings = Revival.settings().nameplates();
        final boolean on = settings.maskNames() && RevivalNameplates.provider() != null;
        final boolean renamed = !settings.maskName().equals(maskName);
        maskName = settings.maskName();
        if (on != active || (on && renamed)) {
            active = on;
            RESYNC.clear();
            for (final ServerPlayer player : server.getPlayerList().getPlayers()) {
                RESYNC.add(player.getUUID());
            }
            resyncPerTick = Math.max(1, (RESYNC.size() + RESYNC_TICKS - 1) / RESYNC_TICKS);
        }
        for (int i = 0; i < resyncPerTick && !RESYNC.isEmpty(); i++) {
            final ServerPlayer viewer = server.getPlayerList().getPlayer(RESYNC.poll());
            if (viewer != null) {
                resyncViewer(server, viewer);
            }
        }
        flushTabNames(server);
        if (server.getTickCount() % NAME_SWEEP_INTERVAL_TICKS == 0 && !COMPLETIONS.isEmpty()) {
            COMPLETIONS.keySet().removeIf(id -> server.getPlayerList().getPlayer(id) == null);
        }
    }

    /**
     * The mask went on or off, or its name changed: this client is sent every other player again. Viewers take
     * turns over {@link #RESYNC_TICKS}, because all of them in one tick is a long tick and a burst of every skin to
     * every client. Until its turn a client keeps the names it had; everything new already follows the switch.
     */
    private static void resyncViewer(final MinecraftServer server, final ServerPlayer viewer) {
        for (final ServerPlayer target : List.copyOf(server.getPlayerList().getPlayers())) {
            if (target == viewer || !viewer.getBukkitEntity().canSee(target.getBukkitEntity())) {
                continue;
            }
            final NameplateState.Pair pair = target.revivalNameplate.pairs.get(viewer);
            if (pair != null) {
                final Nameplate pulled = Nameplates.pull(viewer, target);
                pair.identity = identity(viewer, target, pulled);
                pair.next = Nameplates.shown(pulled);
                pair.pulled = true;
            }
            resync(viewer, target, pair);
        }
        viewer.getBukkitEntity().updateCommands(); // entity arguments start or stop asking the server
    }

    private static void flushTabNames(final MinecraftServer server) {
        final Map<Scoreboard, Set<String>> changed;
        synchronized (CHANGED) {
            if (CHANGED.isEmpty()) {
                return;
            }
            changed = new IdentityHashMap<>(CHANGED);
            CHANGED.clear();
        }
        if (RevivalNameplates.provider() == null) {
            return;
        }
        for (final ServerPlayer viewer : server.getPlayerList().getPlayers()) {
            final Set<String> names = changed.get(board(viewer));
            if (names == null) {
                continue;
            }
            List<Entry> entries = null;
            for (final String name : names) {
                final ServerPlayer target = server.getPlayerList().getPlayerByName(name);
                if (target == null || target == viewer) {
                    continue;
                }
                if (target.isInvisible()) {
                    target.revivalNameplate.dirty = true; // a team change can make or unmake a friendly invisible
                }
                if (hidden(identityOf(viewer, target)) && target.getTabListDisplayName() == null && viewer.getBukkitEntity().canSee(target.getBukkitEntity())) {
                    if (entries == null) {
                        entries = new ArrayList<>();
                    }
                    entries.add(new Entry(target.getUUID(), null, true, 0, GameType.DEFAULT_MODE, tabName(viewer, target), true, 0, null));
                }
            }
            if (names.contains(viewer.getScoreboardName())) {
                // The viewer changed team, which changes who is a friendly invisible to them
                for (final ServerPlayer target : viewer.level().players()) {
                    if (target.isInvisible() && target.revivalNameplate.pairs.containsKey(viewer)) {
                        target.revivalNameplate.dirty = true;
                    }
                }
            }
            if (entries != null) {
                raw(viewer, new ClientboundPlayerInfoUpdatePacket(EnumSet.of(Action.UPDATE_DISPLAY_NAME), entries));
            }
        }
    }

    // Identity ----------------------------------------------------------------------------------------------------

    /** The identity the viewer should have the target under, given what the provider answered. */
    static byte identity(final ServerPlayer viewer, final ServerPlayer target, final @Nullable Nameplate plate) {
        if (plate != null && plate.anonymous()) {
            return ANONYMOUS;
        }
        if (active && target.isInvisible() && Revival.settings().nameplates().revealInvisibleAllies() && friendlyInvisible(viewer, target)) {
            return REVEALED;
        }
        return DEFAULT;
    }

    /** The client's own rule for drawing an invisible player translucent, read from the viewer's scoreboard. */
    private static boolean friendlyInvisible(final ServerPlayer viewer, final ServerPlayer target) {
        final Scoreboard board = board(viewer);
        final PlayerTeam team = board.getPlayersTeam(viewer.getScoreboardName());
        return team != null && team.canSeeFriendlyInvisibles() && team == board.getPlayersTeam(target.getScoreboardName());
    }

    /**
     * Re-sends the target to the viewer under a new identity, plate included, unless this pair changed identity too
     * recently. Returns whether it was sent.
     */
    static boolean swap(final ServerPlayer viewer, final ServerPlayer target, final NameplateState state, final NameplateState.Pair pair,
                        final byte identity, final @Nullable Nameplate shown) {
        final int now = MinecraftServer.currentTick;
        if (now - pair.swapTick < Revival.settings().nameplates().swapCooldownTicks()) {
            return false;
        }
        pair.identity = identity;
        pair.swapTick = now;
        pair.next = shown;
        pair.pulled = true;
        resync(viewer, target, pair);
        return true;
    }

    /** The tracker stopped sending the target to the viewer: an identity other than the default goes with it. */
    static void unpaired(final ServerPlayer viewer, final ServerPlayer target, final NameplateState.Pair pair) {
        if (pair.identity == DEFAULT || viewer.hasDisconnected() || target.hasDisconnected()) {
            return;
        }
        final MinecraftServer server = MinecraftServer.getServer();
        if (server.getPlayerList().getPlayer(target.getUUID()) == target && viewer.getBukkitEntity().canSee(target.getBukkitEntity())) {
            resync(viewer, target, null);
        }
    }

    /**
     * Replaces the viewer's list entry for the target, and the entity with it when the tracker has the pair in view,
     * in one bundle so the client never draws a frame without the player. The tracker's own state is left alone.
     */
    private static void resync(final ServerPlayer viewer, final ServerPlayer target, final NameplateState.@Nullable Pair pair) {
        final List<Packet<? super ClientGamePacketListener>> packets = new ArrayList<>();
        final ChunkMap.TrackedEntity tracked = pair == null ? null : target.level().getChunkSource().chunkMap.entityMap.get(target.getId());
        if (pair != null && tracked == null) {
            pair.pulled = false; // nothing will consume the plate asked for
        }
        packets.add(new ClientboundPlayerInfoRemovePacket(List.of(target.getUUID())));
        if (tracked != null) {
            packets.add(Nameplates.removal(target, pair.plate));
            pair.plate = null;
        }
        packets.add(rewrite(viewer, ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(List.of(target), viewer)));
        if (tracked != null) {
            tracked.serverEntity.sendPairingData(viewer, packets::add);
        }
        viewer.connection.send(new ClientboundBundlePacket(packets));
    }

    // Player-list packets -----------------------------------------------------------------------------------------

    /** The packet as this viewer should get it; the same instance when nothing in it is hidden from them. */
    static ClientboundPlayerInfoUpdatePacket rewrite(final ServerPlayer viewer, final ClientboundPlayerInfoUpdatePacket info) {
        if (RevivalNameplates.provider() == null) {
            return info;
        }
        final EnumSet<Action> actions = info.actions();
        final boolean adds = actions.contains(Action.ADD_PLAYER);
        final boolean names = actions.contains(Action.UPDATE_DISPLAY_NAME);
        if (!adds && !names) {
            return info;
        }
        final MinecraftServer server = MinecraftServer.getServer();
        if (!server.isSameThread()) {
            // shortcut: an entry sent off the main thread goes out unmasked, because who is who to this viewer is
            // main-thread state. Nothing in the server or core does that; mask it here if a plugin ever does
            return info;
        }
        final List<Entry> entries = info.entries();
        List<Entry> rewritten = null;
        List<String> completions = null;
        for (int i = 0; i < entries.size(); i++) {
            final Entry entry = entries.get(i);
            final UUID id = entry.profileId();
            if (id.equals(viewer.getUUID())) {
                continue;
            }
            final ServerPlayer target = server.getPlayerList().getPlayer(id);
            if (target == null) {
                continue; // an NPC or a tab filler, not a player
            }
            final byte identity = identityOf(viewer, target);
            if (!hidden(identity)) {
                continue;
            }
            GameProfile profile = entry.profile();
            if (adds && profile != null) {
                profile = identity == ANONYMOUS ? new GameProfile(id, maskName, PropertyMap.EMPTY) : masked(target, profile);
                if (completions == null) {
                    completions = new ArrayList<>();
                }
                completions.add(target.getScoreboardName());
                COMPLETIONS.put(id, target.getScoreboardName());
            }
            // The client draws the profile name in the tab list when an entry has no display name
            final Component display = entry.displayName() != null ? entry.displayName() : tabName(viewer, target);
            if (rewritten == null) {
                rewritten = new ArrayList<>(entries);
            }
            rewritten.set(i, new Entry(id, profile, entry.listed(), entry.latency(), entry.gameMode(), display, entry.showHat(), entry.listOrder(), entry.chatSession()));
        }
        if (rewritten == null) {
            return info;
        }
        team(viewer);
        if (completions != null) {
            raw(viewer, new ClientboundCustomChatCompletionsPacket(ClientboundCustomChatCompletionsPacket.Action.ADD, completions));
        }
        EnumSet<Action> sent = actions;
        if (!names) {
            sent = EnumSet.copyOf(actions);
            sent.add(Action.UPDATE_DISPLAY_NAME);
        }
        return new ClientboundPlayerInfoUpdatePacket(sent, rewritten);
    }

    /** An entry is leaving the viewer's list: the real name it was offered to chat completion under leaves too. */
    private static void removed(final ServerPlayer viewer, final ClientboundPlayerInfoRemovePacket remove) {
        if (COMPLETIONS.isEmpty()) {
            return;
        }
        List<String> names = null;
        for (final UUID id : remove.profileIds()) {
            final String name = COMPLETIONS.get(id);
            if (name != null) {
                if (names == null) {
                    names = new ArrayList<>(1);
                }
                names.add(name);
            }
        }
        if (names != null) {
            raw(viewer, new ClientboundCustomChatCompletionsPacket(ClientboundCustomChatCompletionsPacket.Action.REMOVE, names));
        }
    }

    private static byte identityOf(final ServerPlayer viewer, final ServerPlayer target) {
        final NameplateState.Pair pair = target.revivalNameplate.pairs.get(viewer);
        return pair == null ? DEFAULT : pair.identity;
    }

    private static boolean hidden(final byte identity) {
        return identity == ANONYMOUS || (identity == DEFAULT && active);
    }

    private static GameProfile masked(final ServerPlayer target, final GameProfile profile) {
        final NameplateState state = target.revivalNameplate;
        GameProfile masked = state.masked;
        if (masked == null || state.maskedFrom != profile || !masked.name().equals(maskName)) {
            masked = new GameProfile(profile.id(), maskName, profile.properties());
            state.masked = masked;
            state.maskedFrom = profile;
        }
        return masked;
    }

    /** What the viewer's client would draw in the tab list for the target if it knew their name. */
    private static Component tabName(final ServerPlayer viewer, final ServerPlayer target) {
        final String name = target.getScoreboardName();
        return PlayerTeam.formatNameForTeam(board(viewer).getPlayersTeam(name), Component.literal(name));
    }

    private static Scoreboard board(final ServerPlayer viewer) {
        return viewer.getBukkitEntity().getScoreboard().getHandle();
    }

    /** Gives the viewer's client a team that hides the name tag of anyone under the mask name, once per name. */
    private static void team(final ServerPlayer viewer) {
        final String name = maskName;
        final NameplateState state = viewer.revivalNameplate;
        if (name.equals(state.maskTeam)) {
            return;
        }
        state.maskTeam = name;
        ClientboundSetPlayerTeamPacket packet = teamPacket;
        if (packet == null || !name.equals(teamPacketName)) {
            final PlayerTeam team = new PlayerTeam(new Scoreboard(), TEAM);
            team.setNameTagVisibility(Team.Visibility.NEVER);
            team.getPlayers().add(name);
            packet = ClientboundSetPlayerTeamPacket.createAddOrModifyPacket(team, true);
            teamPacket = packet;
            teamPacketName = name;
        }
        raw(viewer, packet);
    }

    /** Sends a packet this class built past {@link #outgoing}, which has nothing to do for it. */
    private static void raw(final ServerPlayer viewer, final Packet<?> packet) {
        viewer.connection.connection.send(packet);
    }
}
