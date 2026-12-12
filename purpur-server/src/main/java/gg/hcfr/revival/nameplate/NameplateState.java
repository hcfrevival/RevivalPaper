package gg.hcfr.revival.nameplate;

import com.mojang.authlib.GameProfile;
import gg.hcfr.revival.api.Nameplate;
import io.papermc.paper.adventure.PaperAdventure;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.jspecify.annotations.Nullable;

/**
 * One player's nameplate state, owned by the main thread. As a target: the ids of its plate's lines, and what each
 * viewer the entity tracker has sent it to was last shown. As a viewer: whether its client has the mask team yet.
 */
public final class NameplateState {

    /**
     * The entity id of each line of this player's plate, the first line first, on every client that has that line.
     * It grows the first time a viewer needs a further line and never shrinks.
     */
    int[] lineIds = new int[0];
    UUID[] lineUuids = new UUID[0];
    /** Every viewer this player is currently sent to, added and removed by the entity tracker's pairing. */
    final Reference2ObjectOpenHashMap<ServerPlayer, Pair> pairs = new Reference2ObjectOpenHashMap<>();
    /** Set by {@code RevivalNameplates.refresh}; the next tick asks the provider again for every viewer. */
    volatile boolean dirty;
    /** Set by {@code RevivalNameplates.refreshViewer}; the next tick asks again for every player this one sees. */
    volatile boolean viewerDirty;
    boolean sneaking;
    boolean invisible;

    // The last plate turned into display text, so viewers shown the same plate share one conversion
    private @Nullable Nameplate textOf;
    private Component[] text = new Component[0];

    // As a viewer: the mask name its client holds a hidden-tag team for, or null
    @Nullable String maskTeam;
    // As a target: its profile under the mask name, rebuilt when the profile or the name changes
    @Nullable GameProfile maskedFrom;
    @Nullable GameProfile masked;

    /** The id of one line of this player's plate, taken from the server's entity counter the first time it is needed. */
    int lineId(final ServerPlayer self, final int line) {
        final int known = this.lineIds.length;
        if (line >= known) {
            this.lineIds = Arrays.copyOf(this.lineIds, line + 1);
            this.lineUuids = Arrays.copyOf(this.lineUuids, line + 1);
            for (int i = known; i <= line; i++) {
                this.lineIds[i] = self.level().getNextEntityId();
                this.lineUuids[i] = UUID.randomUUID();
            }
        }
        return this.lineIds[line];
    }

    Pair pair(final ServerPlayer viewer) {
        Pair pair = this.pairs.get(viewer);
        if (pair == null) {
            pair = new Pair();
            this.pairs.put(viewer, pair);
        }
        return pair;
    }

    /** The plate's lines as display text, the first line first. */
    Component[] text(final Nameplate plate) {
        if (this.textOf != plate) {
            final List<net.kyori.adventure.text.Component> lines = plate.lines();
            final Component[] text = new Component[lines.size()];
            for (int i = 0; i < text.length; i++) {
                text[i] = PaperAdventure.asVanilla(lines.get(i));
            }
            this.text = text;
            this.textOf = plate;
        }
        return this.text;
    }

    /** What one viewer has of this player. */
    static final class Pair {
        /** The plate the viewer's client shows, one display per line, or null when it has none. */
        @Nullable Nameplate plate;
        /** Which of {@link NameMask}'s identities the viewer's player-list entry for this player was sent with. */
        byte identity = NameMask.DEFAULT;
        int swapTick = Integer.MIN_VALUE / 2;
        /** The tick the provider was last asked about this pair by a refresh, so one tick asks once. */
        int askedTick;
        /** A plate already asked for during this pairing, so the provider is asked once. */
        boolean pulled;
        @Nullable Nameplate next;
    }
}
