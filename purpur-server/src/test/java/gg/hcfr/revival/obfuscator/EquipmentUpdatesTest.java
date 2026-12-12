package gg.hcfr.revival.obfuscator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import gg.hcfr.revival.RevivalRegistries;
import gg.hcfr.revival.RevivalTest;
import gg.hcfr.revival.config.EquipmentSettings;
import io.papermc.paper.configuration.GlobalConfiguration;
import io.papermc.paper.util.sanitizer.ItemObfuscationBinding;
import io.papermc.paper.util.sanitizer.ItemObfuscationSession.ObfuscationLevel;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import org.bukkit.support.RegistryHelper;
import org.junit.jupiter.api.Test;

/** Paper's default item obfuscation config: count and damage hidden on every model, except elytra keep damage. */
@RevivalTest
@RevivalRegistries
class EquipmentUpdatesTest {

    private static final EquipmentSettings ON = new EquipmentSettings(true);

    private static boolean skips(final ItemStack previous, final ItemStack current) {
        return EquipmentUpdates.skips(ON, ObfuscationLevel.ALL, registries(), previous, current);
    }

    private static RegistryAccess registries() {
        return RegistryHelper.registryAccess();
    }

    private static ItemStack damaged(final ItemStack stack, final int damage) {
        final ItemStack copy = stack.copy();
        copy.setDamageValue(damage);
        return copy;
    }

    @Test
    void durabilityOnlyChangeIsSame() {
        final ItemStack helmet = new ItemStack(Items.DIAMOND_HELMET);
        assertTrue(skips(helmet, damaged(helmet, 1)));
        assertTrue(skips(damaged(helmet, 1), damaged(helmet, 2)));
        assertTrue(skips(new ItemStack(Items.DIAMOND_SWORD), damaged(new ItemStack(Items.DIAMOND_SWORD), 30)));
        final ItemStack enchanted = new ItemStack(Items.DIAMOND_CHESTPLATE);
        enchanted.enchant(registries().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.PROTECTION), 4);
        assertTrue(skips(enchanted, damaged(enchanted, 3)), "enchanted armor too");
    }

    @Test
    void countOnlyChangeIsSameWhileCountIsSanitized() {
        assertTrue(skips(new ItemStack(Items.ENDER_PEARL, 16), new ItemStack(Items.ENDER_PEARL, 15)));
        final GlobalConfiguration.Anticheat.Obfuscation.Items items = GlobalConfiguration.get().anticheat.obfuscation.items;
        final ItemObfuscationBinding.AssetObfuscationConfiguration all = items.allModels;
        try {
            items.allModels = new ItemObfuscationBinding.AssetObfuscationConfiguration(false, all.dontObfuscate(), all.alsoObfuscate());
            items.binding = new ItemObfuscationBinding(items, registries());
            assertFalse(skips(new ItemStack(Items.ENDER_PEARL, 16), new ItemStack(Items.ENDER_PEARL, 15)), "sanitize-count false sends counts");
        } finally {
            items.allModels = all;
            items.binding = new ItemObfuscationBinding(items, registries());
        }
    }

    @Test
    void comparisonsAndSkipsAreCountedForStatus() {
        final long compared = EquipmentUpdates.compared();
        final long skipped = EquipmentUpdates.skipped();
        final ItemStack helmet = new ItemStack(Items.DIAMOND_HELMET);
        assertTrue(skips(helmet, damaged(helmet, 1)));
        assertFalse(skips(new ItemStack(Items.DIAMOND_HELMET), new ItemStack(Items.IRON_HELMET)), "a different item is never encoded, so never counted");
        final ItemStack glinting = new ItemStack(Items.DIAMOND_SWORD);
        glinting.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        assertFalse(skips(new ItemStack(Items.DIAMOND_SWORD), glinting));
        assertEquals(compared + 2, EquipmentUpdates.compared());
        assertEquals(skipped + 1, EquipmentUpdates.skipped());
    }

    @Test
    void differentItemIsNotSame() {
        assertFalse(skips(new ItemStack(Items.DIAMOND_HELMET), new ItemStack(Items.IRON_HELMET)));
        assertFalse(skips(new ItemStack(Items.DIAMOND_SWORD), ItemStack.EMPTY));
        assertFalse(skips(ItemStack.EMPTY, new ItemStack(Items.DIAMOND_SWORD)));
    }

    @Test
    void visibleComponentChangeIsNotSame() {
        final ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        final ItemStack glinting = sword.copy();
        glinting.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        assertFalse(skips(sword, glinting));
    }

    @Test
    void elytraDurabilityChangeIsNotSame() {
        final ItemStack elytra = new ItemStack(Items.ELYTRA);
        assertFalse(skips(elytra, damaged(elytra, 1)), "the default elytra override keeps damage");
    }

    @Test
    void onlyWithFullObfuscationAndTheSettingOn() {
        final ItemStack helmet = new ItemStack(Items.DIAMOND_HELMET);
        assertFalse(EquipmentUpdates.skips(ON, ObfuscationLevel.OVERSIZED, registries(), helmet, damaged(helmet, 1)));
        assertFalse(EquipmentUpdates.skips(ON, ObfuscationLevel.NONE, registries(), helmet, damaged(helmet, 1)));
        assertFalse(EquipmentUpdates.skips(new EquipmentSettings(false), ObfuscationLevel.ALL, registries(), helmet, damaged(helmet, 1)));
    }

    @Test
    void leavesNoObfuscationSessionBehind() {
        final ItemStack helmet = new ItemStack(Items.DIAMOND_HELMET);
        skips(helmet, damaged(helmet, 1));
        assertFalse(io.papermc.paper.util.sanitizer.ItemObfuscationSession.currentSession().obfuscationLevel().isObfuscating());
    }
}
