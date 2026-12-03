package gg.hcfrevival.revival.api;

import java.util.Collection;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/**
 * What RevivalPaper shows each player of other players. Plugins can check for the fork with
 * {@code ServerBuildInfo.buildInfo().brandId()}, which is {@code hcfrevival:revivalpaper}, before calling this.
 */
@NullMarked
public final class RevivalPerception {

    private static @Nullable Provider provider;

    private RevivalPerception() {
    }

    /**
     * Sets the players whose real state the viewer is always shown, for example their faction or party, replacing the
     * previous set. Players who are not online are ignored. Until this is called nobody is a viewer's ally. Not saved:
     * it lasts until the next call or until the viewer leaves. Any thread.
     */
    public static void setAllies(final Player viewer, final Collection<? extends Player> allies) {
        provider().setAllies(viewer, allies);
    }

    /** Whether {@code other} is one of the viewer's allies. Any thread. */
    public static boolean isAlly(final Player viewer, final Player other) {
        return provider().isAlly(viewer, other);
    }

    private static Provider provider() {
        final Provider current = provider;
        if (current == null) {
            throw new IllegalStateException("RevivalPaper's perception layer has not started");
        }
        return current;
    }

    @ApiStatus.Internal
    public static void setProvider(final Provider provider) {
        RevivalPerception.provider = provider;
    }

    @ApiStatus.Internal
    public interface Provider {

        void setAllies(Player viewer, Collection<? extends Player> allies);

        boolean isAlly(Player viewer, Player other);
    }
}
