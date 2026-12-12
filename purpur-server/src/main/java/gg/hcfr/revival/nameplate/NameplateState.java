package gg.hcfr.revival.nameplate;

import com.mojang.authlib.GameProfile;
import gg.hcfr.revival.api.Nameplate;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.jspecify.annotations.Nullable;

/**
 * One player's nameplate state, owned by the main thread. As a target: the id of its plate, and what each viewer the
 * entity tracker has sent it to was last shown. As a viewer: whether its client has the mask team yet.
 */
public final class NameplateState {

    /** The plate's entity id on every client that has it; 0 until the first viewer needs one. */
    int plateId;
    @Nullable UUID plateUuid;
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
    private @Nullable Component text;

    // As a viewer: the mask name its client holds a hidden-tag team for, or null
    @Nullable String maskTeam;
    // As a target: its profile under the mask name, rebuilt when the profile or the name changes
    @Nullable GameProfile maskedFrom;
    @Nullable GameProfile masked;

    /** This player's plate id, taken from the server's entity counter the first time it is needed. */
    int plateId(final ServerPlayer self) {
        if (this.plateId == 0) {
            this.plateId = self.level().getNextEntityId();
            this.plateUuid = UUID.randomUUID();
        }
        return this.plateId;
    }

    Pair pair(final ServerPlayer viewer) {
        Pair pair = this.pairs.get(viewer);
        if (pair == null) {
            pair = new Pair();
            this.pairs.put(viewer, pair);
        }
        return pair;
    }

    Component text(final Nameplate plate) {
        if (this.textOf != plate || this.text == null) {
            this.text = PlateData.text(plate.lines());
            this.textOf = plate;
        }
        return this.text;
    }

    /** What one viewer has of this player. */
    static final class Pair {
        /** The plate the viewer's client shows, or null when it has no plate entity. */
        @Nullable Nameplate plate;
        /** Which of {@link NameMask}'s identities the viewer's player-list entry for this player was sent with. */
        byte identity = NameMask.DEFAULT;
        int swapTick = Integer.MIN_VALUE / 2;
        /** A plate already asked for during this pairing, so the provider is asked once. */
        boolean pulled;
        @Nullable Nameplate next;
    }
}
