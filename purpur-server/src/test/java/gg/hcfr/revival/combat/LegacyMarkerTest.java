package gg.hcfr.revival.combat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import gg.hcfr.revival.RevivalRegistries;
import gg.hcfr.revival.RevivalTest;
import gg.hcfr.revival.config.LegacyCombatSettings;
import gg.hcfr.revival.config.RevivalSettings;
import java.util.List;
import java.util.Set;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.ByteTag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import org.junit.jupiter.api.Test;

/** A stack is legacy by its {@code custom_data} marker or by the {@code weapons} list. */
@RevivalTest
@RevivalRegistries
class LegacyMarkerTest {

    private static final LegacyCombatSettings DEFAULTS = RevivalSettings.DEFAULTS.legacyCombat();
    private static final String MARKER = LegacyCombatSettings.DEFAULT_WEAPON_MARKER;
    private static final List<TagKey<Item>> SWORDS = List.of(TagKey.create(Registries.ITEM, Identifier.withDefaultNamespace("swords")));

    private static ItemStack marked(final Item item, final Tag mark) {
        final ItemStack stack = new ItemStack(item);
        final CompoundTag data = new CompoundTag();
        data.put(MARKER, mark);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(data));
        return stack;
    }

    private static CompoundTag damage(final float damage) {
        final CompoundTag mark = new CompoundTag();
        mark.putFloat(LegacyAttack.DAMAGE, damage);
        return mark;
    }

    private static LegacyCombatSettings with(final boolean enabled, final String marker, final List<TagKey<Item>> tags) {
        final LegacyCombatSettings d = DEFAULTS;
        return new LegacyCombatSettings(enabled, marker, d.weaponItems(), tags, d.weaponDamage(), d.strengthPerLevel(), d.weaknessPerLevel(),
            d.sharpnessPerLevel(), d.criticalMultiplier(), d.sweepAttack(), d.attackSounds(), d.knockbackProfileName(), d.knockback(), d.legacyArmor(),
            d.legacyEnchantProtection(), d.randomizeProtection(), d.hideCooldownIndicator(), d.maxAttacksPerTick(), d.projectiles(),
            d.damageWindows(), d.keepPearlMomentum());
    }

    @Test
    void unmarkedStacksStay26xByDefault() {
        assertFalse(LegacyAttack.isLegacyWeapon(new ItemStack(Items.DIAMOND_SWORD), DEFAULTS));
        assertFalse(LegacyAttack.isLegacyWeapon(new ItemStack(Items.IRON_AXE), DEFAULTS));
    }

    @Test
    void markedStackUsesItsOwnDamageOrItsTableEntry() {
        assertEquals(8.0F, LegacyAttack.legacyDamage(marked(Items.DIAMOND_SWORD, new CompoundTag()), DEFAULTS));
        assertEquals(10.0F, LegacyAttack.legacyDamage(marked(Items.DIAMOND_SWORD, damage(10.0F)), DEFAULTS));
        assertEquals(8.0F, LegacyAttack.legacyDamage(marked(Items.DIAMOND_SWORD, ByteTag.ONE), DEFAULTS), "any value marks the stack");
        assertEquals(8.0F, LegacyAttack.legacyDamage(marked(Items.DIAMOND_SWORD, damage(-1.0F)), DEFAULTS), "a damage that isn't positive is ignored");
    }

    @Test
    void markedItemWithoutDamageStays26x() {
        assertFalse(LegacyAttack.isLegacyWeapon(marked(Items.STICK, new CompoundTag()), DEFAULTS));
        assertEquals(4.0F, LegacyAttack.legacyDamage(marked(Items.STICK, damage(4.0F)), DEFAULTS));
    }

    @Test
    void listedItemsUseTheirEntryWithoutReadingTheMarker() {
        final LegacyCombatSettings swords = with(true, MARKER, SWORDS);
        assertEquals(7.0F, LegacyAttack.legacyDamage(new ItemStack(Items.IRON_SWORD), swords));
        assertEquals(7.0F, LegacyAttack.legacyDamage(marked(Items.IRON_SWORD, damage(12.0F)), swords));
        assertEquals(6.0F, LegacyAttack.legacyDamage(marked(Items.IRON_AXE, damage(6.0F)), swords));
        assertFalse(LegacyAttack.isLegacyWeapon(new ItemStack(Items.IRON_AXE), swords));
    }

    @Test
    void disabledWorldOrEmptyMarkerIgnoresMarks() {
        assertFalse(LegacyAttack.isLegacyWeapon(marked(Items.DIAMOND_SWORD, new CompoundTag()), with(false, MARKER, SWORDS)));
        assertFalse(LegacyAttack.isLegacyWeapon(new ItemStack(Items.DIAMOND_SWORD), with(false, MARKER, SWORDS)));
        assertFalse(LegacyAttack.isLegacyWeapon(marked(Items.DIAMOND_SWORD, new CompoundTag()), with(true, "", List.of())));
        assertTrue(LegacyAttack.isLegacyWeapon(marked(Items.DIAMOND_SWORD, new CompoundTag()), with(true, MARKER, List.of())));
        assertEquals(Set.of(), DEFAULTS.weaponItems());
    }
}
