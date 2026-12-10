package gg.hcfr.revival.perf;

import static org.junit.jupiter.api.Assertions.assertEquals;

import gg.hcfr.revival.RevivalTest;
import gg.hcfr.revival.perf.util.KDTree2D;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * The tree answers "is a player within activation range" for optimize-entity-activation. A wrong answer freezes mobs
 * next to a player, so it is checked against a plain scan.
 */
@RevivalTest
class KDTree2DTest {

    @Test
    void nearestMatchesAPlainScan() {
        final Random random = new Random(1710L);
        final KDTree2D tree = new KDTree2D(); // reused across sizes, as the server reuses one per world
        for (final int size : new int[]{1, 2, 3, 7, 64, 500, 5}) {
            final double[] xs = new double[size];
            final double[] zs = new double[size];
            for (int i = 0; i < size; i++) {
                // players cluster and stand on the same block
                xs[i] = random.nextInt(4) == 0 ? 8.5 : random.nextDouble(-512.0, 512.0);
                zs[i] = random.nextInt(4) == 0 ? -8.5 : random.nextDouble(-512.0, 512.0);
            }
            tree.build(new double[][]{xs, zs}, new int[size]);
            for (int query = 0; query < 400; query++) {
                final double x = random.nextDouble(-600.0, 600.0);
                final double z = random.nextDouble(-600.0, 600.0);
                double best = Double.POSITIVE_INFINITY;
                for (int i = 0; i < size; i++) {
                    best = Math.min(best, (xs[i] - x) * (xs[i] - x) + (zs[i] - z) * (zs[i] - z));
                }
                final String where = size + " points, query " + x + " " + z;
                assertEquals(best, tree.nearestSqr(x, z, Double.POSITIVE_INFINITY), 1.0E-6, where);
                // the activation range caps the answer, and exactly the cap back means "no player in range"
                final double cap = 32.0 * 32.0;
                assertEquals(Math.min(best, cap), tree.nearestSqr(x, z, cap), best < cap ? 1.0E-6 : 0.0, where);
            }
        }
    }
}
