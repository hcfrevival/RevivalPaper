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
        assertEquals(PerceptionGate.PERCEIVED, state.precheck(KEY, true, false, 400.0, NEAR, 10));
        assertEquals(PerceptionGate.PERCEIVED, state.precheck(KEY, false, true, 400.0, NEAR, 10));
        assertEquals(PerceptionGate.PERCEIVED, state.precheck(KEY, false, false, 64.0, NEAR, 10), "exactly near-radius away");
        assertEquals(0, state.tests);
    }

    @Test
    void beyondNearRadiusNeedsATest() {
        final PerceptionGate.State state = fresh(1);
        assertEquals(PerceptionGate.TEST, state.precheck(KEY, false, false, 64.01, NEAR, 10));
        assertEquals(PerceptionGate.TEST, state.precheck(KEY, false, false, 10_000.0, NEAR, 0), "0 is no budget limit");
    }

    @Test
    void outOfBudgetIsShownAndCounted() {
        final PerceptionGate.State state = fresh(1);
        state.record(PerceptionGate.key(1, 2), true, 10);
        final long before = PerceptionGate.budgetRunouts();
        assertEquals(PerceptionGate.PERCEIVED, state.precheck(KEY, false, false, 400.0, NEAR, 10), "no test, so the real event is sent");
        assertEquals(before + 1, PerceptionGate.budgetRunouts());
        assertEquals(PerceptionGate.TEST, state.precheck(KEY, false, false, 400.0, NEAR, 0), "a guess is never cached as an answer");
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
        assertEquals(PerceptionGate.TEST, state.precheck(PerceptionGate.splashKey(7, 3), false, false, 400.0, NEAR, 0), "the cloud is a bigger box and gets its own test");
    }

    @Test
    void answersAreCachedForTheTick() {
        final PerceptionGate.State state = fresh(1);
        assertTrue(state.record(KEY, true, 40));
        assertEquals(1, state.tests);
        assertEquals(40, state.lookups);
        assertEquals(PerceptionGate.PERCEIVED, state.precheck(KEY, false, false, 400.0, NEAR, 10), "cached, even past the budget");
        assertFalse(state.record(PerceptionGate.key(5, 10), false, 5));
        assertEquals(PerceptionGate.HIDDEN, state.precheck(PerceptionGate.key(5, 10), false, false, 400.0, NEAR, 0));

        state.at(2);
        assertEquals(PerceptionGate.TEST, state.precheck(KEY, false, false, 400.0, NEAR, 10), "a new tick forgets");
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
