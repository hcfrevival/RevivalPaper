package gg.hcfr.revival.combat;

import gg.hcfr.revival.Revival;
import gg.hcfr.revival.config.LegacyCombatSettings;
import java.util.List;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import org.apache.commons.lang3.mutable.MutableFloat;
import org.jspecify.annotations.Nullable;

/**
 * Called from {@code Player.attack} (patch 1001). A player melee hit with a legacy weapon uses 1.7.10 damage:
 * the weapon's 1.7.10 damage with 1.7.10 Strength and Weakness, 1.7.10 Sharpness, the 1.7.10 crit rule, and
 * no sweep. Knockback is {@link LegacyKnockback}; sprint, hit cadence and damage immunity stay 26.x.
 */
public final class LegacyAttack {

    /** The weapon marker's optional per-stack damage: {@code custom_data={<marker>:{damage:10f}}}. */
    public static final String DAMAGE = "damage";

    private LegacyAttack() {
    }

    /** The settings for this hit when it is a legacy hit, or null when it stays 26.x. */
    public static @Nullable LegacyCombatSettings settings(final Player attacker, final ItemStack weapon) {
        if (weapon.isEmpty() || attacker.isAutoSpinAttack()) {
            return null;
        }
        final LegacyCombatSettings settings = Revival.settings().legacyCombat(attacker.level().getWorld().getName());
        return isLegacyWeapon(weapon, settings) ? settings : null;
    }

    /** Whether this attacker's hit plays 26.x's strong, weak, knockback and no-damage sounds: always, unless it's a legacy hit with {@code attack-sounds} off. */
    public static boolean attackSound(final Player attacker) {
        return attackSound(settings(attacker, attacker.getWeaponItem()));
    }

    static boolean attackSound(final @Nullable LegacyCombatSettings settings) {
        return settings == null || settings.attackSounds();
    }

    /** The settings for this damage when it is a legacy melee hit, or null when it stays 26.x. */
    public static @Nullable LegacyCombatSettings settings(final DamageSource source) {
        return source.getEntity() instanceof final Player player && source.getDirectEntity() == player && source.is(DamageTypes.PLAYER_ATTACK)
            ? settings(player, player.getWeaponItem())
            : null;
    }

    /** The weapon's 1.7.10 damage with Strength and Weakness applied. Other attack-damage modifiers are ignored, as in 1.7.10. */
    public static float attackDamage(final Player attacker, final ItemStack weapon, final LegacyCombatSettings settings) {
        return LegacyDamage.attackDamage(
            legacyDamage(weapon, settings),
            amplifier(attacker.getEffect(MobEffects.STRENGTH)),
            amplifier(attacker.getEffect(MobEffects.WEAKNESS)),
            settings
        );
    }

    /**
     * Enchantment damage for this hit: the 26.x bonus with Sharpness swapped for its 1.7.10 value. Smite and Bane
     * of Arthropods already match 1.7.10 (2.5 per level). As in 1.7.10, only living targets take it.
     */
    public static float enchantmentDamage(final Player attacker, final Entity target, final ItemStack weapon, final DamageSource source, final LegacyCombatSettings settings) {
        if (!(target instanceof LivingEntity) || !(attacker.level() instanceof final ServerLevel level)) {
            return 0.0F;
        }
        final float modern = EnchantmentHelper.modifyDamage(level, weapon, target, source, 0.0F);
        final Holder<Enchantment> sharpness = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.SHARPNESS);
        final int sharpnessLevel = EnchantmentHelper.getItemEnchantmentLevel(sharpness, weapon);
        if (sharpnessLevel <= 0) {
            return modern;
        }
        final MutableFloat modernSharpness = new MutableFloat(0.0F);
        sharpness.value().modifyDamage(level, sharpnessLevel, weapon, target, source, modernSharpness);
        return modern - modernSharpness.floatValue() + LegacyDamage.sharpness(sharpnessLevel, settings);
    }

    /** The 1.7.10 crit rule (EntityPlayer.attackTargetEntityWithCurrentItem): 26.x's, without the sprint and attack-cooldown conditions. */
    public static boolean canCriticalAttack(final Player attacker, final Entity target) {
        return attacker.fallDistance > 0.0
            && !attacker.onGround()
            && !attacker.onClimbable()
            && !attacker.isInWater()
            && !attacker.isMobilityRestricted()
            && !attacker.isPassenger()
            && target instanceof LivingEntity;
    }

    /** Whether the stack is a legacy weapon with a damage under these settings. */
    public static boolean isLegacyWeapon(final ItemStack weapon, final LegacyCombatSettings settings) {
        return !Float.isNaN(legacyDamage(weapon, settings));
    }

    /**
     * The stack's total 1.7.10 damage, or NaN when it isn't a legacy weapon. An item in {@code weapons} uses its
     * {@code weapon-damage} entry and is decided without reading the stack's components, so a server that lists its
     * swords pays nothing for markers. Any other stack is legacy when its {@code custom_data} carries the weapon marker:
     * its damage is the marker's {@code damage}, if positive, otherwise its {@code weapon-damage} entry, and without
     * either it stays 26.x.
     */
    public static float legacyDamage(final ItemStack weapon, final LegacyCombatSettings settings) {
        if (!settings.enabled() || weapon.isEmpty()) {
            return Float.NaN;
        }
        final Identifier id = BuiltInRegistries.ITEM.getKey(weapon.getItem());
        final Float tableDamage = settings.weaponDamage().get(id);
        if (tableDamage != null && isWeapon(weapon, id, settings)) {
            return tableDamage;
        }
        final String marker = settings.weaponMarker();
        final CustomData data = marker.isEmpty() ? null : weapon.get(DataComponents.CUSTOM_DATA);
        if (data == null || !data.contains(marker)) {
            return Float.NaN;
        }
        if (data.getUnsafe().get(marker) instanceof final CompoundTag mark) {
            final float damage = mark.getFloatOr(DAMAGE, 0.0F);
            if (damage > 0.0F && Float.isFinite(damage)) {
                return damage;
            }
        }
        return tableDamage != null ? tableDamage : Float.NaN;
    }

    private static boolean isWeapon(final ItemStack weapon, final Identifier id, final LegacyCombatSettings settings) {
        if (settings.weaponItems().contains(id)) {
            return true;
        }
        final List<TagKey<Item>> tags = settings.weaponTags();
        for (int i = 0, size = tags.size(); i < size; i++) {
            if (weapon.is(tags.get(i))) {
                return true;
            }
        }
        return false;
    }

    private static int amplifier(final @Nullable MobEffectInstance effect) {
        return effect != null ? effect.getAmplifier() : LegacyDamage.NONE;
    }
}
