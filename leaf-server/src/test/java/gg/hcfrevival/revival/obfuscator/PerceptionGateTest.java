package gg.hcfrevival.revival.obfuscator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import gg.hcfrevival.revival.RevivalTest;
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
    void outOfBudgetFailsClosedAndIsCounted() {
        final PerceptionGate.State state = fresh(1);
        state.record(PerceptionGate.key(1, 2), true, 10);
        final long before = PerceptionGate.budgetRunouts();
        assertEquals(PerceptionGate.HIDDEN, state.precheck(KEY, false, false, 400.0, NEAR, 10));
        assertEquals(before + 1, PerceptionGate.budgetRunouts());
        assertEquals(PerceptionGate.HIDDEN, state.precheck(KEY, false, false, 400.0, NEAR, 0), "cached for the rest of the tick");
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

    private static double[] blur(final int source, final int listener, final int tick, final double lx, final double lz) {
        final double[] out = new double[2];
        PerceptionGate.blur(SALT, source, listener, tick, RADIUS, 100.0, 64.0, 100.0, lx, 64.0, lz, 16.0, out);
        return out;
    }

    private static double offset(final double[] point) {
        return Math.hypot(point[0] - 100.0, point[1] - 100.0);
    }

    @Test
    void blurMovesBetweenTwoBlocksAndTheRadius() {
        for (int listener = 0; listener < 500; listener++) {
            final double d = offset(blur(1, listener, 0, 100.0, 108.0));
            assertTrue(d >= 2.0 - 1.0E-9 && d <= RADIUS + 1.0E-9, "offset " + d);
        }
    }

    @Test
    void blurIsStableWithinABucketAndChangesAcrossThem() {
        final double[] a = blur(1, 2, 200, 100.0, 108.0);
        final double[] b = blur(1, 2, 399, 100.0, 108.0);
        assertEquals(a[0], b[0]);
        assertEquals(a[1], b[1]);
        int changed = 0;
        for (int bucket = 1; bucket <= 20; bucket++) {
            final double[] next = blur(1, 2, bucket * PerceptionGate.BLUR_BUCKET_TICKS, 100.0, 108.0);
            final double[] previous = blur(1, 2, (bucket - 1) * PerceptionGate.BLUR_BUCKET_TICKS, 100.0, 108.0);
            if (next[0] != previous[0] || next[1] != previous[1]) {
                changed++;
            }
        }
        assertTrue(changed >= 19, "a new bucket moves the point (" + changed + " of 20)");
    }

    @Test
    void blurDiffersBetweenListenersAndSources() {
        assertNotEquals(blur(1, 2, 0, 100.0, 108.0)[0], blur(1, 3, 0, 100.0, 108.0)[0]);
        assertNotEquals(blur(1, 2, 0, 100.0, 108.0)[0], blur(4, 2, 0, 100.0, 108.0)[0]);
    }

    @Test
    void blurStaysAudible() {
        // Listeners just inside the 16-block range, all around the source
        for (int listener = 0; listener < 360; listener++) {
            final double angle = Math.toRadians(listener);
            final double lx = 100.0 + Math.cos(angle) * 15.9;
            final double lz = 100.0 + Math.sin(angle) * 15.9;
            final double[] point = blur(7, listener, 0, lx, lz);
            final double heard = Math.hypot(point[0] - lx, point[1] - lz);
            assertTrue(heard < 16.0, "listener " + listener + " hears it from " + heard);
            assertTrue(offset(point) >= 2.0 - 1.0E-9, "still moved at least 2 blocks: " + offset(point));
        }
    }
}
