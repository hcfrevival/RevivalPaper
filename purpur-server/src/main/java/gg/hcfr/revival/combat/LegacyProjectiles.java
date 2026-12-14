package gg.hcfr.revival.combat;

import gg.hcfr.revival.Revival;
import gg.hcfr.revival.config.KnockbackProfile;
import gg.hcfr.revival.config.LegacyProjectileSettings;
import gg.hcfr.revival.config.RevivalSettings;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.entity.projectile.arrow.ThrownTrident;
import net.minecraft.world.entity.projectile.throwableitemprojectile.IceBall;
import net.minecraft.world.entity.projectile.throwableitemprojectile.Snowball;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEgg;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * 1.7.10 rod, bow, snowball and egg hits (patch 1008) and pearl and potion throws (patch 1021); 26.x's ice ball knocks like them. Every hit still goes through the real damage path, so damage
 * events, PvP and team checks and the damage window keep working; this only changes what happens inside it.
 */
public final class LegacyProjectiles {

    private LegacyProjectiles() {
    }

    /** The projectile settings when projectile hitting victim is a legacy hit, or null. */
    static @Nullable LegacyProjectileSettings settings(final Entity victim, final Projectile projectile) {
        final LegacyProjectileSettings settings = Revival.settings().legacyCombat(victim.level().getWorld().getName()).projectiles();
        if (!settings.enabled() || !legacyType(projectile, settings)) {
            return null;
        }
        if (settings.playerShootersOnly() && !(projectile.getOwner() instanceof Player)) {
            return null;
        }
        if (settings.playerVictimsOnly() && !(victim instanceof Player)) {
            return null;
        }
        return settings;
    }

    static @Nullable LegacyProjectileSettings settings(final Entity victim, final DamageSource source) {
        return source.getDirectEntity() instanceof final Projectile projectile ? settings(victim, projectile) : null;
    }

    private static boolean legacyType(final Projectile projectile, final LegacyProjectileSettings settings) {
        return switch (projectile) {
            case final Snowball ignored -> settings.snowballs();
            case final IceBall ignored -> settings.iceBalls();
            case final ThrownEgg ignored -> settings.eggs();
            case final FishingHook ignored -> settings.rods();
            case final ThrownTrident ignored -> false;
            case final AbstractArrow arrow -> settings.arrows() && launchedBy(arrow, settings);
            default -> false;
        };
    }

    private static boolean launchedBy(final AbstractArrow arrow, final LegacyProjectileSettings settings) {
        final ItemStack weapon = arrow.getWeaponItem();
        return weapon != null && !weapon.isEmpty() && settings.arrowLaunchers().contains(BuiltInRegistries.ITEM.getKey(weapon.getItem()));
    }

    /**
     * Whether a 0-damage hit on a player is dropped. For a legacy projectile {@code zero-damage-hits} alone decides: on
     * 1.7 CraftBukkit the hit lands, with the engine's one knock, a flash and a damage window with lastHurt 0. For
     * anything else 26.x's own answer stands, which lets a snowball land (the item tag
     * {@code knocks_back_players_even_with_zero_damage}).
     */
    public static boolean skipsZeroDamage(final LivingEntity victim, final DamageSource source, final boolean vanillaSkips) {
        return skipsZeroDamage(settings(victim, source), vanillaSkips);
    }

    static boolean skipsZeroDamage(final @Nullable LegacyProjectileSettings settings, final boolean vanillaSkips) {
        return settings != null ? !settings.zeroDamageHits() : vanillaSkips;
    }

    /**
     * The victim's motion after a legacy projectile hit, or null when it stays 26.x: the knockback engine with the
     * projectile's profile, away from the shooter's position (1.7.10's EntityLivingBase.attackEntityFrom used the
     * damage source's entity), plus Punch along an arrow's flight, all in one knockback event.
     */
    static @Nullable Vec3 targetMovement(final LivingEntity victim, final DamageSource source, final Vec3 current, double xd, double zd) {
        if (!(source.getDirectEntity() instanceof final Projectile projectile)) {
            return null;
        }
        final LegacyProjectileSettings settings = settings(victim, projectile);
        if (settings == null) {
            return null;
        }
        final Entity shooter = projectile.getOwner();
        final KnockbackProfile profile = profile(victim, shooter, settings);
        if (settings.knockbackFromShooter() && shooter != null && shooter.level() == victim.level()) {
            xd = shooter.getX() - victim.getX();
            zd = shooter.getZ() - victim.getZ();
        }
        Vec3 knocked = KnockbackEngine.knockback(LegacyKnockback.motion(victim, current, profile), xd, zd, 0.0F, 0.0, profile, victim.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE), victim.getRandom());
        if (projectile instanceof final AbstractArrow arrow && arrow.getWeaponItem() != null && victim.level() instanceof final ServerLevel level) {
            final int punch = (int) EnchantmentHelper.modifyKnockback(level, arrow.getWeaponItem(), victim, source, 0.0F);
            final Vec3 flight = arrow.getDeltaMovement();
            knocked = KnockbackEngine.punch(knocked, flight.x, flight.z, punch, settings.punchPerLevel(), settings.punchVertical(), profile);
        }
        if (victim instanceof final ServerPlayer player && profile.motionModel() == KnockbackProfile.MotionModel.VANILLA_1_7) {
            player.revivalMotionShadow.set(knocked);
        }
        return knocked;
    }

    /** Whether a legacy arrow's Punch is already in its knock, so 26.x's separate Punch push is skipped. */
    public static boolean punchIncluded(final LivingEntity victim, final DamageSource source) {
        return settings(victim, source) != null;
    }

    // The shooter's melee profile (their own, or their world's), or the named one
    private static KnockbackProfile profile(final LivingEntity victim, final @Nullable Entity shooter, final LegacyProjectileSettings settings) {
        final RevivalSettings live = Revival.settings();
        if (!LegacyProjectileSettings.INHERIT.equals(settings.knockbackProfile())) {
            final KnockbackProfile named = live.knockbackProfile(settings.knockbackProfile());
            if (named != null) {
                return named;
            }
        }
        if (shooter instanceof final ServerPlayer player) {
            final KnockbackProfile own = player.revivalKnockbackProfile != null ? live.knockbackProfile(player.revivalKnockbackProfile) : null;
            return own != null ? own : live.legacyCombat(player.level().getWorld().getName()).knockback();
        }
        return live.legacyCombat(victim.level().getWorld().getName()).knockback();
    }

    /**
     * A legacy hook landing on an entity: 1.7.10's EntityFishHook dealt it a 0-damage hit and only hooked it when the
     * hit landed. Returns whether to hook it.
     */
    public static boolean rodHits(final FishingHook hook, final Entity target) {
        final LegacyProjectileSettings settings = settings(target, hook);
        if (settings == null || !settings.rodHitOnImpact()) {
            return true;
        }
        final boolean landed = target.hurtOrSimulate(hook.damageSources().thrown(hook, hook.getOwner()), 0.0F);
        return landed || !settings.rodHookOnlyIfHit();
    }

    /**
     * Reeling in a hooked entity with a legacy rod: the 1.7.10 pull, on a player's server motion only (no visible
     * pull, as 1.7 never sent it), or on a mob's motion. Returns the rod durability to use, or -1 to reel as 26.x.
     */
    public static int reel(final FishingHook hook, final @Nullable Entity hooked) {
        final Entity owner = hook.getOwner();
        if (hooked == null || owner == null || hooked instanceof ItemEntity) {
            return -1;
        }
        final LegacyProjectileSettings settings = settings(hooked, hook);
        if (settings == null) {
            return -1;
        }
        final Vec3 pull = reelPull(owner.getX() - hook.getX(), owner.getY() - hook.getY(), owner.getZ() - hook.getZ());
        if (hooked instanceof final ServerPlayer player) {
            if (!settings.rodReelPullsPlayers()) {
                return -1;
            }
            player.revivalMotionShadow.set(player.revivalMotionShadow.motion().add(pull));
        } else {
            if (!settings.rodReelLegacyOther()) {
                return -1;
            }
            hooked.setDeltaMovement(hooked.getDeltaMovement().add(pull));
            hooked.needsSync = true;
        }
        return settings.rodReelDurability();
    }

    /** 1.7.10 EntityFishHook.func_146034_e: {@code d × 0.1}, plus {@code √distance × 0.08} up. */
    static Vec3 reelPull(final double dx, final double dy, final double dz) {
        final double distance = Mth.sqrt((float) (dx * dx + dy * dy + dz * dz));
        return new Vec3(dx * 0.1, dy * 0.1 + Mth.sqrt((float) distance) * 0.08, dz * 0.1);
    }

    /**
     * A legacy rod cast: 1.7.10's EntityFishHook launched along the player's look at {@code cast-speed} (1.5) with a
     * little Gaussian spread, under {@code gravity} (0.04) per tick.
     */
    public static void cast(final FishingHook hook, final Player player) {
        final LegacyProjectileSettings settings = Revival.settings().legacyCombat(player.level().getWorld().getName()).projectiles();
        if (!settings.enabled() || !settings.rods()) {
            return;
        }
        hook.setDeltaMovement(castMotion(player.getYRot(), player.getXRot(), 0.0F, settings.rodCastSpeed(), hook.getRandom().nextGaussian(), hook.getRandom().nextGaussian(), hook.getRandom().nextGaussian()));
        hook.revivalGravity = settings.rodGravity();
    }

    /**
     * A legacy throw (patch 1021): a player's ender pearl or thrown potion leaves like 1.7.10's EntityThrowable, along the
     * look (the potion {@code pitch-offset}, -20, higher) at {@code speed} with a little Gaussian spread and none of the
     * thrower's own movement, which 26.x adds. Runs before the projectile spawns, so the launch events see this velocity.
     */
    public static void thrown(final Projectile projectile, final Player player, final boolean potion) {
        final LegacyProjectileSettings settings = Revival.settings().legacyCombat(player.level().getWorld().getName()).projectiles();
        if (!settings.enabled() || !(potion ? settings.potions() : settings.enderPearls())) {
            return;
        }
        projectile.setDeltaMovement(castMotion(player.getYRot(), player.getXRot(), potion ? (float) settings.potionPitchOffset() : 0.0F,
            potion ? settings.potionSpeed() : settings.enderPearlSpeed(),
            projectile.getRandom().nextGaussian(), projectile.getRandom().nextGaussian(), projectile.getRandom().nextGaussian()));
    }

    /**
     * EntityFishHook's and EntityThrowable's constructors, then setThrowableHeading(motion, speed, 1.0F). EntityThrowable adds
     * func_70183_g (EntityPotion: -20F) to the pitch of the climb only.
     */
    static Vec3 castMotion(final float yaw, final float pitch, final float pitchOffset, final double speed, final double spreadX, final double spreadY, final double spreadZ) {
        final double yawRad = yaw / 180.0F * (float) Math.PI;
        final double pitchRad = pitch / 180.0F * (float) Math.PI;
        final double climbRad = (pitch + pitchOffset) / 180.0F * (float) Math.PI;
        final Vec3 look = new Vec3(-Mth.sin((float) yawRad) * Mth.cos((float) pitchRad), -Mth.sin((float) climbRad), Mth.cos((float) yawRad) * Mth.cos((float) pitchRad)).normalize();
        return new Vec3(look.x + spreadX * 0.0075, look.y + spreadY * 0.0075, look.z + spreadZ * 0.0075).scale(speed);
    }
}
