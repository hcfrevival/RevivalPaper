package gg.hcfr.revival.api;

import java.util.Set;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/**
 * RevivalPaper's 1.7.10 combat layer. Plugins can check for the fork with
 * {@code ServerBuildInfo.buildInfo().brandId()}, which is {@code hcfrevival:revivalpaper}, before calling this.
 */
@NullMarked
public final class RevivalCombat {

    private static @Nullable Provider provider;

    private RevivalCombat() {
    }

    /** Whether hits with a legacy weapon use 1.7.10 combat in this world (revival.yml can turn it off per world). */
    public static boolean legacyCombat(final World world) {
        return provider().legacyCombat(world);
    }

    /** Every knockback profile name: the built-in presets and those in revival.yml or made with {@code /revival kb}. */
    public static Set<String> knockbackProfiles() {
        return provider().knockbackProfiles();
    }

    /** The knockback profile the player's legacy hits use: their own, if set, otherwise their world's. */
    public static String getKnockbackProfile(final Player player) {
        return provider().getKnockbackProfile(player);
    }

    /**
     * Gives the player's legacy hits their own knockback profile, for example per arena ladder, until it is cleared
     * with null or the player leaves. Not saved.
     *
     * @throws IllegalArgumentException if no profile has that name
     */
    public static void setKnockbackProfile(final Player player, final @Nullable String profile) {
        provider().setKnockbackProfile(player, profile);
    }

    /**
     * Marks the stack, in place, as a legacy weapon: hits with it use 1.7.10 combat wherever legacy combat is on, and
     * with sword blocking on it blocks. The mark is the default world's {@code legacy-combat.weapon-marker} key in the
     * stack's {@code custom_data}, so it is part of the item and saved kits keep it. Staff can give one with
     * {@code /give @s diamond_sword[custom_data={revival_legacy:{damage:10f}}]}.
     *
     * @param damage the stack's total 1.7.10 damage, or null for its item's {@code weapon-damage} entry (an item without
     *     one stays 26.x). An item in {@code weapons} always uses its entry.
     * @throws IllegalArgumentException if the stack is empty, or the damage is not a positive number
     * @throws IllegalStateException if revival.yml turns markers off with {@code weapon-marker: ""}
     */
    public static void markLegacy(final ItemStack stack, final @Nullable Float damage) {
        provider().markLegacy(stack, damage);
    }

    private static Provider provider() {
        final Provider current = provider;
        if (current == null) {
            throw new IllegalStateException("RevivalPaper's combat layer has not started");
        }
        return current;
    }

    @ApiStatus.Internal
    public static void setProvider(final Provider provider) {
        RevivalCombat.provider = provider;
    }

    @ApiStatus.Internal
    public interface Provider {

        boolean legacyCombat(World world);

        Set<String> knockbackProfiles();

        String getKnockbackProfile(Player player);

        void setKnockbackProfile(Player player, @Nullable String profile);

        void markLegacy(ItemStack stack, @Nullable Float damage);
    }
}
