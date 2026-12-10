package gg.hcfr.revival.combat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import gg.hcfr.revival.RevivalTest;
import gg.hcfr.revival.config.KnockbackProfile;
import gg.hcfr.revival.config.KnockbackProfile.ResistanceMode;
import java.util.List;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

/**
 * Golden values for 1.7.10 knockback. EntityLivingBase.knockBack: motion /= 2, minus 0.4 × the unit vector toward
 * the attacker, motY += 0.4, capped at 0.4000000059604645. EntityPlayer.attackTargetEntityWithCurrentItem then adds
 * (-sin(yaw) × level × 0.5, 0.1, cos(yaw) × level × 0.5). A player standing still on the ground has motY -0.0784
 * (gravity 0.08 × drag 0.98).
 */
@RevivalTest
class KnockbackEngineTest {

    private static final double STANDING_Y = -0.0784000015258789;
    private static final Vec3 STANDING = new Vec3(0.0, STANDING_Y, 0.0);
    private static final double EPSILON = 1.0E-4;

    // Attacker 1 block toward -z of the victim, facing +z (yaw 0), so base and extra knock both push +z
    private static Vec3 hit(final KnockbackProfile profile, final double level) {
        return KnockbackEngine.knockback(STANDING, 0.0, -1.0, 0.0F, level, profile, 0.0, RandomSource.create(0L));
    }

    private static void assertKnock(final String preset, final double standingH, final double standingV, final double sprintH, final double sprintV) {
        final KnockbackProfile profile = KnockbackProfile.PRESETS.get(preset);
        final Vec3 standing = hit(profile, 0.0);
        final Vec3 sprint = hit(profile, 1.0);
        assertEquals(standingH, standing.z, EPSILON, preset + " standing horizontal");
        assertEquals(standingV, standing.y, EPSILON, preset + " standing vertical");
        assertEquals(sprintH, sprint.z, EPSILON, preset + " sprint horizontal");
        assertEquals(sprintV, sprint.y, EPSILON, preset + " sprint vertical");
        assertEquals(0.0, sprint.x, EPSILON, preset + " sideways");
    }

    @Test
    void presetsMatchThePlanTable() {
        assertKnock("legacy-1.7", 0.4, 0.3608, 0.9, 0.4608);
        assertKnock("legacy-1.8", 0.4, 0.3608, 0.9, 0.4608);
        assertKnock("kohi", 0.35, 0.3108, 0.775, 0.3958);
        assertKnock("minehq", 0.36, 0.3208, 0.81, 0.4108);
        assertKnock("badlion", 0.34, 0.3008, 0.82, 0.3858);
        assertKnock("mmc", 0.32, 0.2764, 0.82, 0.3764);
        assertKnock("lunar", 0.54, 0.3617, 0.92, 0.3617);
        assertKnock("velt", 0.325, 0.3522, 0.825, 0.3522);
    }

    @Test
    void verticalIsCappedBeforeTheExtraKnock() {
        final Vec3 rising = KnockbackEngine.knockback(new Vec3(0.0, 0.5, 0.0), 0.0, -1.0, 0.0F, 1.0, KnockbackProfile.LEGACY_1_7, 0.0, RandomSource.create(0L));
        assertEquals(0.4000000059604645 + 0.1, rising.y, 1.0E-9);
    }

    @Test
    void airborneVictimsStillGetLift() {
        // 26.x keeps airborne motY; 1.7.10 always halves it and adds 0.4
        final Vec3 falling = KnockbackEngine.knockback(new Vec3(0.0, -0.5, 0.0), 0.0, -1.0, 0.0F, 0.0, KnockbackProfile.LEGACY_1_7, 0.0, RandomSource.create(0L));
        assertEquals(0.15, falling.y, 1.0E-9);
    }

    @Test
    void victimMotionIsHalvedAndPushedAwayFromTheAttacker() {
        final Vec3 moving = KnockbackEngine.knockback(new Vec3(0.2, 0.0, 0.0), 3.0, 4.0, 0.0F, 0.0, KnockbackProfile.LEGACY_1_7, 0.0, RandomSource.create(0L));
        assertEquals(0.1 - 0.6 * 0.4, moving.x, 1.0E-9);
        assertEquals(-0.8 * 0.4, moving.z, 1.0E-9);
    }

    @Test
    void jumpHorizontalScalesThePushAndKeepsTheLift() {
        final Vec3 knocked = new Vec3(0.3, 0.3608, -0.4);
        // Not 1.7.10: the default leaves a jumper's knock alone
        assertEquals(knocked, KnockbackEngine.jumped(knocked, KnockbackProfile.LEGACY_1_7));
        final Vec3 scaled = KnockbackEngine.jumped(knocked, KnockbackProfile.LEGACY_1_7.with("jump-horizontal", "0.6"));
        assertEquals(0.18, scaled.x, 1.0E-9);
        assertEquals(0.3608, scaled.y);
        assertEquals(-0.24, scaled.z, 1.0E-9);
    }

    @Test
    void resultIsClampedToTheVelocityPacketLimit() {
        final Vec3 fast = KnockbackEngine.knockback(new Vec3(20.0, 0.0, 0.0), 0.0, -1.0, 0.0F, 0.0, KnockbackProfile.LEGACY_1_7, 0.0, RandomSource.create(0L));
        assertEquals(3.9, fast.x, 1.0E-9);
    }

    @Test
    void resistanceModes() {
        final KnockbackProfile none = KnockbackProfile.LEGACY_1_7;
        final KnockbackProfile roll = withResistance(ResistanceMode.ROLL);
        final KnockbackProfile scale = withResistance(ResistanceMode.SCALE);

        assertEquals(0.4, KnockbackEngine.knockback(STANDING, 0.0, -1.0, 0.0F, 0.0, none, 1.0, RandomSource.create(0L)).z, EPSILON);
        assertSame(STANDING, KnockbackEngine.knockback(STANDING, 0.0, -1.0, 0.0F, 0.0, roll, 1.0, RandomSource.create(0L)));
        assertEquals(0.4, KnockbackEngine.knockback(STANDING, 0.0, -1.0, 0.0F, 0.0, roll, 0.0, RandomSource.create(0L)).z, EPSILON);
        assertEquals(0.2, KnockbackEngine.knockback(STANDING, 0.0, -1.0, 0.0F, 0.0, scale, 0.5, RandomSource.create(0L)).z, EPSILON);
    }

    @Test
    void overflowHitGetsTheExtraKnockAlone() {
        final Vec3 current = new Vec3(0.1, 0.2, 0.0);
        final Vec3 sprint = KnockbackEngine.extraKnock(current, 0.0F, 1.0, KnockbackProfile.LEGACY_1_7);
        assertEquals(0.1, sprint.x, EPSILON);
        assertEquals(0.3, sprint.y, 1.0E-9);
        assertEquals(0.5, sprint.z, EPSILON);
        assertSame(current, KnockbackEngine.extraKnock(current, 0.0F, 0.0, KnockbackProfile.LEGACY_1_7));
    }

    @Test
    void coincidingPositionsStillKnock() {
        final Vec3 knocked = KnockbackEngine.knockback(STANDING, 0.0, 0.0, 0.0F, 0.0, KnockbackProfile.LEGACY_1_7, 0.0, RandomSource.create(0L));
        assertEquals(0.4, Math.sqrt(knocked.x * knocked.x + knocked.z * knocked.z), EPSILON);
    }

    /** The live factions server's profile (its {@code /revival kb show}, 2026-12-10), which a world uses by default. */
    @Test
    void hcfrIsTheLiveProfile() {
        assertEquals(
            "{friction=1.46, friction-vertical=10.0, horizontal=0.54, vertical=0.44, vertical-cap=0.361735, extra-horizontal=0.38, "
                + "extra-vertical=0.0, attacker-slowdown=0.6, velocity-clamp=3.9, resistance-mode=none, motion-model=none, "
                + "ground-prediction-distance=0.0, ground-prediction-ping-offset=25.0, sprint-armed-level=1.0, sprint-held-level=0.0, "
                + "sprint-arm-requires-ground=false, jump-horizontal=0.6}",
            KnockbackProfile.PRESETS.get("hcfr").values().toString());
        assertEquals("hcfr", KnockbackProfile.DEFAULT);
    }

    private static KnockbackProfile withResistance(final ResistanceMode mode) {
        final KnockbackProfile p = KnockbackProfile.LEGACY_1_7;
        return new KnockbackProfile(p.friction(), p.frictionVertical(), p.horizontal(), p.vertical(), p.verticalCap(), p.extraHorizontal(), p.extraVertical(), p.attackerSlowdown(), p.velocityClamp(), mode, p.motionModel(), p.groundPredictionDistance(), p.groundPredictionPingOffset(), p.sprintArmedLevel(), p.sprintHeldLevel(), p.sprintArmRequiresGround(), p.jumpHorizontal());
    }

    @Test
    void everyPresetIsListed() {
        assertEquals(List.of("legacy-1.7", "legacy-1.8", "kohi", "minehq", "badlion", "mmc", "lunar", "velt", "hcfr", "hcfr-projectile"), List.copyOf(KnockbackProfile.PRESETS.keySet()));
    }
}
