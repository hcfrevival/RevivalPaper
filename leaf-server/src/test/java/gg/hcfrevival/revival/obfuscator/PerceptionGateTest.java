package gg.hcfrevival.revival.obfuscator;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import gg.hcfrevival.revival.RevivalTest;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

@RevivalTest
class PerceptionGateTest {

    private static final double NEAR = 8.0;
    private static final long KEY = PerceptionGate.key(5, 9);

    private static PerceptionGate.State fresh(final int tick) {
        return new PerceptionGate.State().at(tick);
    }

    @Test
    void selfSeesEveryoneAndNearPerceiveWithoutATest() {
        final PerceptionGate.State state = fresh(1);
        state.lookups = 1_000_000; // even out of budget
        assertEquals(PerceptionGate.PERCEIVED, state.precheck(KEY, true, false, 400.0, NEAR, true, 10));
        assertEquals(PerceptionGate.PERCEIVED, state.precheck(KEY, false, true, 400.0, NEAR, true, 10));
        assertEquals(PerceptionGate.PERCEIVED, state.precheck(KEY, false, false, 64.0, NEAR, true, 10), "exactly near-radius away");
        assertEquals(0, state.tests);
    }

    @Test
    void beyondNearRadiusNeedsATest() {
        final PerceptionGate.State state = fresh(1);
        assertEquals(PerceptionGate.TEST, state.precheck(KEY, false, false, 64.01, NEAR, true, 10));
        assertEquals(PerceptionGate.TEST, state.precheck(KEY, false, false, 10_000.0, NEAR, true, 0), "0 is no budget limit");
    }

    @Test
    void outOfBudgetIsShownAndCounted() {
        final PerceptionGate.State state = fresh(1);
        state.record(PerceptionGate.key(1, 2), true, 10);
        final long before = PerceptionGate.budgetRunouts();
        assertEquals(PerceptionGate.PERCEIVED, state.precheck(KEY, false, false, 400.0, NEAR, true, 10), "no test, so the real event is sent");
        assertEquals(before + 1, PerceptionGate.budgetRunouts());
        assertEquals(PerceptionGate.TEST, state.precheck(KEY, false, false, 400.0, NEAR, true, 0), "a guess is never cached as an answer");
    }

    @Test
    void aViewerTurnedAwayIsHiddenWithoutATestOrBudget() {
        final PerceptionGate.State state = fresh(1);
        state.lookups = 1_000_000; // out of budget
        final long before = PerceptionGate.budgetRunouts();
        assertEquals(PerceptionGate.HIDDEN, state.precheck(KEY, false, false, 400.0, NEAR, false, 10));
        assertEquals(before, PerceptionGate.budgetRunouts(), "not a budget runout");
        assertEquals(0, state.tests, "not a line-of-sight test");
        assertEquals(PerceptionGate.HIDDEN, state.precheck(KEY, false, false, 400.0, NEAR, true, 0), "cached for the tick");
        assertEquals(PerceptionGate.PERCEIVED, state.precheck(KEY, true, false, 400.0, NEAR, false, 10), "the source itself");
        assertEquals(PerceptionGate.PERCEIVED, state.precheck(KEY, false, true, 400.0, NEAR, false, 10), "a viewer who sees everyone");
        assertEquals(PerceptionGate.PERCEIVED, state.precheck(KEY, false, false, 64.0, NEAR, false, 10), "within near-radius");
    }

    // Facing ------------------------------------------------------------------------------------------------------

    private static final double COS_60 = Math.cos(Math.toRadians(60.0));
    private static final double SIN_60 = Math.sin(Math.toRadians(60.0));

    @Test
    void wedgeGoldenValues() {
        // A 120 degree wedge: its edge runs through (5, 8.6603)
        assertTrue(PerceptionGate.inWedge(5.0, 8.66, COS_60, SIN_60, 0.0));
        assertFalse(PerceptionGate.inWedge(5.0, 8.67, COS_60, SIN_60, 0.0));
        // 70 degrees off at 10 blocks is 10 * sin(10 degrees) = 1.7365 past the edge
        final double ahead = 10.0 * Math.cos(Math.toRadians(70.0));
        final double side = 10.0 * Math.sin(Math.toRadians(70.0));
        assertTrue(PerceptionGate.inWedge(ahead, side, COS_60, SIN_60, 1.74 * 1.74));
        assertFalse(PerceptionGate.inWedge(ahead, side, COS_60, SIN_60, 1.73 * 1.73));
        // Straight behind, the nearest point of the wedge is its apex
        assertTrue(PerceptionGate.inWedge(-3.0, 0.0, COS_60, SIN_60, 3.0 * 3.0));
        assertFalse(PerceptionGate.inWedge(-3.0, 0.0, COS_60, SIN_60, 2.99 * 2.99));
    }

    @Test
    void wedgeMatchesTheAngleForEveryHalfAngle() {
        for (int half = 1; half < 180; half++) {
            final double cos = Math.cos(Math.toRadians(half));
            final double sin = Math.sin(Math.toRadians(half));
            for (int angle = 0; angle <= 180; angle++) {
                if (angle == half) {
                    continue; // on the edge
                }
                final double ahead = 10.0 * Math.cos(Math.toRadians(angle));
                final double side = 10.0 * Math.sin(Math.toRadians(angle));
                assertEquals(angle < half, PerceptionGate.inWedge(ahead, side, cos, sin, 0.0), "half-angle " + half + ", point at " + angle);
            }
        }
    }

    /** A viewer at the origin, eye height 1.62, and a player's box standing at (x, feetY, z). */
    private static boolean facesPlayer(final float yRot, final float xRot, final double x, final double feetY, final double z, final double viewAngle) {
        return PerceptionGate.faces(0.0, 1.62, 0.0, yRot, xRot, x - 0.3, feetY, z - 0.3, x + 0.3, feetY + 1.8, z + 0.3, viewAngle);
    }

    /** {@link #facesPlayer} for a player {@code distance} away on level ground, {@code bearing} degrees off the way a yaw of 0 faces (+z). */
    private static boolean facesAt(final double bearing, final double distance, final double viewAngle) {
        return facesPlayer(0.0F, 0.0F, distance * Math.sin(Math.toRadians(bearing)), 0.0, distance * Math.cos(Math.toRadians(bearing)), viewAngle);
    }

    @Test
    void facingGoldenValues() {
        // Entity.calculateViewVector: yaw 0 faces +z, yaw 90 faces -x
        assertTrue(facesPlayer(0.0F, 0.0F, 0.0, 0.0, 20.0, 120.0));
        assertFalse(facesPlayer(0.0F, 0.0F, 0.0, 0.0, -20.0, 120.0));
        assertTrue(facesPlayer(90.0F, 0.0F, -20.0, 0.0, 0.0, 120.0));
        assertFalse(facesPlayer(90.0F, 0.0F, 20.0, 0.0, 0.0, 120.0));
        // 60 degrees to each side, plus the player's size: about 3 degrees at 20 blocks and 7 at 8.5
        assertTrue(facesAt(55.0, 20.0, 120.0));
        assertTrue(facesAt(-55.0, 20.0, 120.0));
        assertTrue(facesAt(62.0, 20.0, 120.0));
        assertFalse(facesAt(64.0, 20.0, 120.0));
        assertFalse(facesAt(-64.0, 20.0, 120.0));
        assertTrue(facesAt(65.0, 8.5, 120.0));
        assertFalse(facesAt(70.0, 8.5, 120.0));
        // The viewer inside the box, and a player straight above, are faced whichever way the viewer looks
        assertTrue(facesPlayer(180.0F, 0.0F, 0.0, 0.0, 0.1, 120.0));
        assertTrue(facesPlayer(0.0F, 0.0F, 0.0, 30.0, -0.2, 120.0));
    }

    @Test
    void lookingDownDoesNotTurnAwayAndLookingUpFindsWhatIsAbove() {
        assertTrue(facesPlayer(0.0F, 89.0F, 0.0, 0.0, 20.0, 120.0), "the yaw alone decides for someone ahead");
        assertFalse(facesPlayer(0.0F, 89.0F, 0.0, 0.0, -20.0, 120.0));
        // 20 blocks up and 3 behind: behind by yaw, but 9 degrees from the look direction at pitch -80
        assertFalse(facesPlayer(0.0F, 0.0F, 0.0, 20.0, -3.0, 120.0));
        assertTrue(facesPlayer(0.0F, -80.0F, 0.0, 20.0, -3.0, 120.0));
    }

    @Test
    void theViewAngleSetsTheWidth() {
        assertTrue(facesAt(180.0, 20.0, 0.0), "0 is no facing rule");
        assertTrue(facesAt(180.0, 20.0, 360.0));
        assertTrue(facesAt(85.0, 20.0, 180.0));
        assertFalse(facesAt(95.0, 20.0, 180.0));
        assertTrue(facesAt(140.0, 20.0, 300.0));
        assertFalse(facesAt(160.0, 20.0, 300.0));
        assertFalse(facesAt(20.0, 20.0, 30.0));
    }

    @Test
    void aSplashCloudIsFacedByItsWholeWidth() {
        // The 4 x 2.5 x 4 cloud at 20 blocks reaches about 8 degrees past the edge
        assertTrue(PerceptionGate.faces(0.0, 1.62, 0.0, 0.0F, 0.0F, 18.410 - 2.0, 0.0, 7.815 - 2.0, 18.410 + 2.0, 2.5, 7.815 + 2.0, 120.0), "67 degrees off");
        assertFalse(PerceptionGate.faces(0.0, 1.62, 0.0, 0.0F, 0.0F, 18.910 - 2.0, 0.0, 6.511 - 2.0, 18.910 + 2.0, 2.5, 6.511 + 2.0, 120.0), "71 degrees off");
    }

    @Test
    void eventDecisionsAreCountedSinceStart() {
        final PerceptionGate.State state = fresh(1);
        assertTrue(state.decided(true));
        assertFalse(state.decided(false));
        state.events[PerceptionGate.EVENT_TOTEM]++;
        state.at(2);
        assertEquals(2, state.decisions, "not reset with the tick");
        assertEquals(1, state.hidden);
        assertEquals(1, state.events[PerceptionGate.EVENT_TOTEM]);
    }

    @Test
    void gatedEntityCountRollsOverWithTheTick() {
        final PerceptionGate.State state = fresh(1);
        state.gatedEntities += 5;
        state.at(2);
        assertEquals(5, state.lastGatedEntities);
        assertEquals(0, state.gatedEntities);
    }

    @Test
    void aSplashDoesNotShareTheFlyingPotionsAnswer() {
        final PerceptionGate.State state = fresh(1);
        state.count(state.seen, PerceptionGate.key(7, 3), false, PerceptionGate.POOL_ENTITIES, 5); // the potion's box, hidden
        assertEquals(PerceptionGate.TEST, state.precheck(PerceptionGate.splashKey(7, 3), false, false, 400.0, NEAR, true, 0), "the cloud is a bigger box and gets its own test");
    }

    @Test
    void answersAreCachedForTheTick() {
        final PerceptionGate.State state = fresh(1);
        assertTrue(state.record(KEY, true, 40));
        assertEquals(1, state.tests);
        assertEquals(40, state.lookups);
        assertEquals(PerceptionGate.PERCEIVED, state.precheck(KEY, false, false, 400.0, NEAR, true, 10), "cached, even past the budget");
        assertFalse(state.record(PerceptionGate.key(5, 10), false, 5));
        assertEquals(PerceptionGate.HIDDEN, state.precheck(PerceptionGate.key(5, 10), false, false, 400.0, NEAR, true, 0));

        state.at(2);
        assertEquals(PerceptionGate.TEST, state.precheck(KEY, false, false, 400.0, NEAR, true, 10), "a new tick forgets");
        assertEquals(0, state.lookups);
        assertEquals(1, state.lastTick);
        assertEquals(2, state.lastTests);
        assertEquals(45, state.lastLookups);
    }

    @Test
    void lineOfSightOnAGrid() {
        // A wall at z = 3 between a box at z = 12 and an eye at z = 0, as the gate's test sees it
        final LineOfSight.Occluder wall = (x, y, z) -> z == 3 && x >= -3 && x <= 3 && y >= 0 && y <= 3;
        final double[] eye = {0.5, 1.62, 0.5};
        assertFalse(LineOfSight.visible(wall, 0.2, 0.0, 12.2, 0.8, 1.8, 12.8, eye, 1, 1));
        final LineOfSight.Occluder open = (x, y, z) -> false;
        assertTrue(LineOfSight.visible(open, 0.2, 0.0, 12.2, 0.8, 1.8, 12.8, eye, 1, 1));
    }

    // Blurred sounds ----------------------------------------------------------------------------------------------

    private static final long SALT = 0x5EEDL;
    private static final double RADIUS = 6.0;

    private static double[] blur(final int source, final int listener, final int tick, final double x, final double y, final double z) {
        final double[] out = new double[3];
        PerceptionGate.blur(SALT, source, listener, tick, RADIUS, x, y, z, out);
        return out;
    }

    private static double[] blur(final int source, final int listener, final int tick) {
        return blur(source, listener, tick, 100.0, 64.0, 100.0);
    }

    @Test
    void blurStaysWithinOneCellOfTheSource() {
        for (int listener = 0; listener < 2000; listener++) {
            final double x = 100.0 + listener * 0.37;
            final double y = 64.0 + listener % 7 * 0.29;
            final double z = -50.0 - listener * 0.13;
            final double[] point = blur(1, listener, listener * 7, x, y, z);
            assertTrue(Math.abs(point[0] - x) < RADIUS && Math.abs(point[2] - z) < RADIUS, "horizontal offset " + (point[0] - x) + ", " + (point[2] - z));
            assertTrue(Math.abs(point[1] - y) < PerceptionGate.BLUR_CELL_HEIGHT, "vertical offset " + (point[1] - y));
        }
    }

    @Test
    void blurDoesNotFollowTheSourceWithinACell() {
        // A source that moves half a block mostly stays in its cell; while it does, the point is identical
        int same = 0;
        for (int listener = 0; listener < 200; listener++) {
            final double[] a = blur(1, listener, 0, 100.0, 64.0, 100.0);
            final double[] b = blur(1, listener, 0, 100.5, 64.0, 100.0);
            if (Arrays.equals(a, b)) {
                same++;
            } else {
                assertFalse(b[0] - a[0] == 0.5 && b[1] == a[1] && b[2] == a[2], "a new cell is a new point, not the old one shifted");
            }
        }
        assertTrue(same >= 160, "0.5 blocks of 6 crosses a cell edge about 1 time in 12 (" + same + " of 200 unchanged)");
    }

    @Test
    void blurIsStableWithinABucketAndChangesAcrossThem() {
        assertArrayEquals(blur(1, 2, 200), blur(1, 2, 399));
        int changed = 0;
        for (int bucket = 1; bucket <= 20; bucket++) {
            if (!Arrays.equals(blur(1, 2, bucket * PerceptionGate.BLUR_BUCKET_TICKS), blur(1, 2, (bucket - 1) * PerceptionGate.BLUR_BUCKET_TICKS))) {
                changed++;
            }
        }
        assertEquals(20, changed, "a new bucket moves the point");
    }

    @Test
    void blurDiffersBetweenListenersAndSources() {
        assertFalse(Arrays.equals(blur(1, 2, 0), blur(1, 3, 0)));
        assertFalse(Arrays.equals(blur(1, 2, 0), blur(4, 2, 0)));
    }

    @Test
    void blurOutOfEarshotIsNotSent() {
        final double[] point = {110.0, 64.0, 100.0};
        assertTrue(PerceptionGate.audible(point, 100.0, 64.0, 100.0, 16.0));
        assertFalse(PerceptionGate.audible(point, 94.0, 64.0, 100.0, 16.0), "exactly at the range");
        assertFalse(PerceptionGate.audible(point, 100.0, 64.0, 87.0, 16.0));
    }
}
