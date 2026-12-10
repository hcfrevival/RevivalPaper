package gg.hcfr.revival.combat;

import gg.hcfr.revival.config.KnockbackProfile;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

/**
 * 1.7.10 knockback with a profile's constants, kept free of entities so it can be tested on its own. Base knock
 * from EntityLivingBase.knockBack, then the extra knock from EntityPlayer.attackTargetEntityWithCurrentItem, as one
 * vector so plugins see one knockback event per hit.
 */
public final class KnockbackEngine {

    private KnockbackEngine() {
    }

    /**
     * The victim's motion after a legacy hit.
     *
     * @param current the victim's motion before the hit
     * @param xd attacker x minus victim x
     * @param zd attacker z minus victim z
     * @param attackerYaw the attacker's yaw in degrees, for the extra knock
     * @param level Knockback enchant level, plus 1 when the attacker is sprinting
     * @param resistance the victim's knockback-resistance attribute
     */
    public static Vec3 knockback(final Vec3 current, double xd, double zd, final float attackerYaw, final double level, final KnockbackProfile profile, final double resistance, final RandomSource random) {
        final double scale = switch (profile.resistanceMode()) {
            case NONE -> 1.0;
            case ROLL -> random.nextDouble() < resistance ? 0.0 : 1.0;
            case SCALE -> Math.max(0.0, 1.0 - resistance);
        };
        if (scale == 0.0) {
            return current; // 1.7.10 skips the whole knock on a successful roll
        }

        // 1.7.10 only jitters when attacker and victim stand on the same spot
        while (xd * xd + zd * zd < 1.0E-4) {
            xd = (random.nextDouble() - random.nextDouble()) * 0.01;
            zd = (random.nextDouble() - random.nextDouble()) * 0.01;
        }
        final double distance = Math.sqrt(xd * xd + zd * zd);
        final double horizontal = profile.horizontal() * scale;
        double x = current.x / profile.friction() - xd / distance * horizontal;
        double y = Math.min(current.y / profile.frictionVertical() + profile.vertical() * scale, profile.verticalCap());
        double z = current.z / profile.friction() - zd / distance * horizontal;

        if (level > 0.0) {
            final double extra = level * profile.extraHorizontal() * scale;
            x += -Mth.sin(attackerYaw * Mth.DEG_TO_RAD) * extra;
            y += profile.extraVertical() * scale;
            z += Mth.cos(attackerYaw * Mth.DEG_TO_RAD) * extra;
        }

        return clamp(x, y, z, profile);
    }

    /**
     * A knock on a player who is in the air because they jumped, with its horizontal part scaled by the profile's
     * jump-horizontal. A standing or just-landed victim loses 45% of the push to ground friction on the first tick
     * (× 0.546); a victim hit mid-jump only loses 9% (× 0.91), flies about 1.8 times as far and leaves combo range.
     * Not in 1.7.10, where the default of 1 leaves the knock as it is.
     */
    public static Vec3 jumped(final Vec3 knocked, final KnockbackProfile profile) {
        return new Vec3(knocked.x * profile.jumpHorizontal(), knocked.y, knocked.z * profile.jumpHorizontal());
    }

    /**
     * The extra knock alone, for an overflow hit inside the damage window: 1.7.10's attackEntityFrom still returned
     * true, so EntityPlayer added {@code (-sin(yaw) × level × 0.5, 0.1, cos(yaw) × level × 0.5)} with addVelocity,
     * which ignores knockback resistance.
     */
    public static Vec3 extraKnock(final Vec3 current, final float attackerYaw, final double level, final KnockbackProfile profile) {
        if (level <= 0.0) {
            return current;
        }
        final double extra = level * profile.extraHorizontal();
        return clamp(current.x - Mth.sin(attackerYaw * Mth.DEG_TO_RAD) * extra, current.y + profile.extraVertical(), current.z + Mth.cos(attackerYaw * Mth.DEG_TO_RAD) * extra, profile);
    }

    /**
     * Punch on top of an arrow's knock: 1.7.10 EntityArrow added {@code (motX / speed × level × 0.6, 0.1,
     * motZ / speed × level × 0.6)} along the arrow's flight with addVelocity, ignoring knockback resistance.
     */
    public static Vec3 punch(final Vec3 knocked, final double flightX, final double flightZ, final int level, final double perLevel, final double vertical, final KnockbackProfile profile) {
        final double speed = Math.sqrt(flightX * flightX + flightZ * flightZ);
        if (level <= 0 || speed <= 0.0) {
            return knocked;
        }
        final double push = level * perLevel / speed;
        return clamp(knocked.x + flightX * push, knocked.y + vertical, knocked.z + flightZ * push, profile);
    }

    private static Vec3 clamp(final double x, final double y, final double z, final KnockbackProfile profile) {
        final double clamp = profile.velocityClamp();
        return new Vec3(clamp(x, clamp), clamp(y, clamp), clamp(z, clamp));
    }

    /** 26.4 dropped {@code Mth.clamp}; {@code Math.clamp} throws on a negative limit, which revival.yml can hold. */
    private static double clamp(final double value, final double limit) {
        return value < -limit ? -limit : Math.min(value, limit);
    }
}
