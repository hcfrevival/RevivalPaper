package gg.hcfr.revival.api;

import java.util.function.BiFunction;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/**
 * Server-side nameplates: the text above each player's head, chosen per viewer. The plate is a text display that
 * exists only in packets and rides the player on each client, so it follows them with no extra traffic, and it is
 * sent and removed together with the player.
 * <pre>{@code
 * RevivalNameplates.provider((viewer, target) -> Nameplate.of(
 *     Component.text(target.getName(), NamedTextColor.RED),    // where a vanilla name tag sits
 *     Component.text("[Wardens]", NamedTextColor.GRAY)));       // stacked above it
 * RevivalNameplates.refresh(target);                            // when something the provider reads has changed
 * }</pre>
 * The provider is asked when a viewer starts seeing a player and after a refresh, always on the main thread. It
 * decides everything a vanilla name tag decides by itself, so return a plate with no lines for a player whose name
 * the viewer should not see (an invisible enemy, for example). Hide the vanilla name tag with a scoreboard team
 * ({@code NAME_TAG_VISIBILITY NEVER}); a player sent under the mask name already has it hidden.
 * <p>
 * Plugins can check for the fork with {@code ServerBuildInfo.buildInfo().brandId()}, which is
 * {@code hcfrevival:revivalpaper}, before calling this.
 */
@NullMarked
public final class RevivalNameplates {

    private static volatile @Nullable BiFunction<Player, Player, @Nullable Nameplate> provider;
    private static @Nullable Backend backend;

    private RevivalNameplates() {
    }

    /**
     * Sets what each viewer sees above each player: {@code (viewer, target)} to a plate, or null for no plate and
     * nothing hidden. Null turns nameplates off, and with them the name mask in revival.yml, which only runs while a
     * provider draws the names it hides. Every pair in view is asked again.
     */
    public static void provider(final @Nullable BiFunction<Player, Player, @Nullable Nameplate> provider) {
        RevivalNameplates.provider = provider;
        backend().refreshAll();
    }

    /** The current provider, or null when nameplates are off. */
    public static @Nullable BiFunction<Player, Player, @Nullable Nameplate> provider() {
        return provider;
    }

    /** Asks the provider again for everyone who can see this player. Cheap to call often: it runs once, next tick. */
    public static void refresh(final Player target) {
        backend().refresh(target);
    }

    /** Asks the provider again for every player this viewer can see. */
    public static void refreshViewer(final Player viewer) {
        backend().refreshViewer(viewer);
    }

    /** Asks the provider again for every pair in view. */
    public static void refreshAll() {
        backend().refreshAll();
    }

    private static Backend backend() {
        final Backend current = backend;
        if (current == null) {
            throw new IllegalStateException("RevivalPaper's nameplates have not started");
        }
        return current;
    }

    @ApiStatus.Internal
    public static void setBackend(final Backend backend) {
        RevivalNameplates.backend = backend;
    }

    @ApiStatus.Internal
    public interface Backend {

        void refresh(Player target);

        void refreshViewer(Player viewer);

        void refreshAll();
    }
}
