package gg.hcfr.revival;

import gg.hcfr.revival.api.RevivalCombat;
import java.util.Set;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.component.CustomData;
import org.bukkit.World;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.craftbukkit.inventory.CraftItemStack;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;

/** The server side of {@link RevivalCombat}. */
final class RevivalApi implements RevivalCombat.Provider {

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
        return gg.hcfr.revival.combat.LegacyKnockback.profileName(handle, Revival.settings().legacyCombat(player.getWorld().getName()));
    }

    @Override
    public void setKnockbackProfile(final Player player, final @Nullable String profile) {
        if (profile != null && Revival.settings().knockbackProfile(profile) == null) {
            throw new IllegalArgumentException("no knockback profile named " + profile);
        }
        ((CraftPlayer) player).getHandle().revivalKnockbackProfile = profile;
    }

    @Override
    public void markLegacy(final ItemStack stack, final @Nullable Float damage) {
        final net.minecraft.world.item.ItemStack handle = CraftItemStack.unwrap(stack);
        if (handle.isEmpty()) {
            throw new IllegalArgumentException("an empty stack can't be a legacy weapon");
        }
        if (damage != null && !(damage > 0.0F && Float.isFinite(damage))) {
            throw new IllegalArgumentException("damage must be a positive number, not " + damage);
        }
        final String marker = Revival.settings().legacyCombat().weaponMarker();
        if (marker.isEmpty()) {
            throw new IllegalStateException("revival.yml turns weapon markers off (legacy-combat.weapon-marker is empty)");
        }
        final CompoundTag mark = new CompoundTag();
        if (damage != null) {
            mark.putFloat(gg.hcfr.revival.combat.LegacyAttack.DAMAGE, damage);
        }
        CustomData.update(DataComponents.CUSTOM_DATA, handle, tag -> tag.put(marker, mark));
    }
}
