package gg.hcfr.revival.perf;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import gg.hcfr.revival.RevivalTest;
import gg.hcfr.revival.perf.util.KDTree3D;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * The tree answers "how far is the nearest player" for mob despawning and spawning. A wrong answer despawns mobs next
 * to a player or keeps far ones, so it is checked against a plain scan.
 */
@RevivalTest
class KDTree3DTest {

    @Test
    void emptyTreeFindsNothing() {
        final KDTree3D tree = new KDTree3D();
        assertTrue(tree.isEmpty());
        tree.build(new double[][]{{}, {}, {}}, new int[0]);
        assertTrue(tree.isEmpty());
        assertEquals(Double.POSITIVE_INFINITY, tree.nearestSqr(0.0, 0.0, 0.0, Double.POSITIVE_INFINITY));
        assertEquals(-1, tree.nearestIdx(0.0, 0.0, 0.0, Double.POSITIVE_INFINITY));
    }

    @Test
    void nearestMatchesAPlainScan() {
        final Random random = new Random(1710L);
        final KDTree3D tree = new KDTree3D(); // reused across sizes, as the server reuses one per world
        for (final int size : new int[]{1, 2, 3, 7, 64, 500, 5}) {
            final double[] xs = new double[size];
            final double[] ys = new double[size];
            final double[] zs = new double[size];
            for (int i = 0; i < size; i++) {
                // players cluster, share columns and stand on the same block
                xs[i] = random.nextInt(4) == 0 ? 8.5 : random.nextDouble(-512.0, 512.0);
                ys[i] = random.nextBoolean() ? 64.0 : random.nextDouble(-64.0, 320.0);
                zs[i] = random.nextInt(4) == 0 ? -8.5 : random.nextDouble(-512.0, 512.0);
            }
            tree.build(new double[][]{xs.clone(), ys.clone(), zs.clone()}, new int[size]);
            for (int query = 0; query < 400; query++) {
                final double x = random.nextDouble(-600.0, 600.0);
                final double y = random.nextDouble(-80.0, 340.0);
                final double z = random.nextDouble(-600.0, 600.0);
                double best = Double.POSITIVE_INFINITY;
                for (int i = 0; i < size; i++) {
                    best = Math.min(best, sqr(xs[i] - x) + sqr(ys[i] - y) + sqr(zs[i] - z));
                }
                final String where = size + " points, query " + x + " " + y + " " + z;
                assertEquals(best, tree.nearestSqr(x, y, z, Double.POSITIVE_INFINITY), 1.0E-6, where);
                final int index = tree.nearestIdx(x, y, z, Double.POSITIVE_INFINITY);
                assertEquals(best, sqr(xs[index] - x) + sqr(ys[index] - y) + sqr(zs[index] - z), 1.0E-6, where);
                // a search radius caps the answer: nothing nearer than it means "no player in range"
                final double cap = 128.0 * 128.0;
                assertEquals(Math.min(best, cap), tree.nearestSqr(x, y, z, cap), 1.0E-6, where);
            }
        }
    }

    private static double sqr(final double value) {
        return value * value;
    }
}
