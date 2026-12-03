package gg.hcfrevival.revival;

import gg.hcfrevival.revival.api.RevivalCombat;
import gg.hcfrevival.revival.api.RevivalPerception;
import java.util.Collection;
import java.util.Set;
import net.minecraft.server.level.ServerPlayer;
import org.bukkit.World;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;

/** The server side of {@link RevivalCombat} and {@link RevivalPerception}. */
final class RevivalApi implements RevivalCombat.Provider, RevivalPerception.Provider {

    @Override
    public boolean legacyCombat(final World world) {
        return Revival.legacyCombat(world);
    }

    @Override
    public Set<String> knockbackProfiles() {
        return Set.copyOf(Revival.settings().knockbackProfiles().keySet());
    }

    @Override
    public String getKnockbackProfile(final Player player) {
        final ServerPlayer handle = ((CraftPlayer) player).getHandle();
        return gg.hcfrevival.revival.combat.LegacyKnockback.profileName(handle, Revival.settings().legacyCombat(player.getWorld().getName()));
    }

    @Override
    public void setKnockbackProfile(final Player player, final @Nullable String profile) {
        if (profile != null && Revival.settings().knockbackProfile(profile) == null) {
            throw new IllegalArgumentException("no knockback profile named " + profile);
        }
        ((CraftPlayer) player).getHandle().revivalKnockbackProfile = profile;
    }

    @Override
    public void setAllies(final Player viewer, final Collection<? extends Player> allies) {
        final int[] ids = new int[allies.size()];
        int n = 0;
        for (final Player ally : allies) {
            if (ally.isOnline()) {
                ids[n++] = ((CraftPlayer) ally).getHandle().getId();
            }
        }
        ((CraftPlayer) viewer).getHandle().revivalObfuscator.setAllies(n == ids.length ? ids : java.util.Arrays.copyOf(ids, n));
    }

    @Override
    public boolean isAlly(final Player viewer, final Player other) {
        return ((CraftPlayer) viewer).getHandle().revivalObfuscator.isAlly(((CraftPlayer) other).getHandle().getId());
    }
}
