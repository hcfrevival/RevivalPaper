package gg.hcfr.revival.perf;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import gg.hcfr.revival.RevivalTest;
import java.util.Random;
import net.minecraft.util.LinearCongruentialGenerator;
import net.minecraft.world.level.biome.BiomeManager;
import org.junit.jupiter.api.Test;

/**
 * Leaf's getBiome (from Carpet-Fixes) skips corners that can't be the nearest. 26.4 rewrote the method around it, so
 * the port is checked against the method it replaced: both must ask the biome source for the same position.
 */
@RevivalTest
class BiomeLookupTest {

    @Test
    void asksForTheSamePositionAsTheMethodItReplaced() {
        final Random random = new Random(264);
        final int[] asked = new int[3];
        for (int round = 0; round < 20; round++) {
            final long seed = round == 0 ? 0L : random.nextLong();
            final BiomeManager manager = new BiomeManager((x, y, z) -> {
                asked[0] = x;
                asked[1] = y;
                asked[2] = z;
                return null;
            }, seed);
            for (int i = 0; i < 20_000; i++) {
                final int spread = i % 2 == 0 ? 64 : 30_000_000; // near the origin, where signs change, and far out
                final int x = random.nextInt(-spread, spread);
                final int y = random.nextInt(-64, 320);
                final int z = random.nextInt(-spread, spread);
                manager.getBiome(x, y, z);
                assertArrayEquals(replaced(seed, x, y, z), asked, "seed " + seed + " at " + x + " " + y + " " + z);
            }
        }
    }

    // BiomeManager.getBiome as Purpur 26.4 has it, with Paper's getFiddle
    private static int[] replaced(final long seed, final int x, final int y, final int z) {
        final int absX = x - 2;
        final int absY = y - 2;
        final int absZ = z - 2;
        final int parentX = absX >> 2;
        final int parentY = absY >> 2;
        final int parentZ = absZ >> 2;
        final double fractX = (absX & 3) / 4.0;
        final double fractY = (absY & 3) / 4.0;
        final double fractZ = (absZ & 3) / 4.0;
        int minI = 0;
        double minFiddledDistance = Double.POSITIVE_INFINITY;
        for (int i = 0; i < 8; i++) {
            final boolean xEven = (i & 4) == 0;
            final boolean yEven = (i & 2) == 0;
            final boolean zEven = (i & 1) == 0;
            final int cornerX = xEven ? parentX : parentX + 1;
            final int cornerY = yEven ? parentY : parentY + 1;
            final int cornerZ = zEven ? parentZ : parentZ + 1;
            long fiddleSeed = seed;
            fiddleSeed = LinearCongruentialGenerator.next(fiddleSeed, cornerX);
            fiddleSeed = LinearCongruentialGenerator.next(fiddleSeed, cornerY);
            fiddleSeed = LinearCongruentialGenerator.next(fiddleSeed, cornerZ);
            fiddleSeed = LinearCongruentialGenerator.next(fiddleSeed, cornerX);
            fiddleSeed = LinearCongruentialGenerator.next(fiddleSeed, cornerY);
            fiddleSeed = LinearCongruentialGenerator.next(fiddleSeed, cornerZ);
            final double fiddleX = fiddle(fiddleSeed);
            fiddleSeed = LinearCongruentialGenerator.next(fiddleSeed, seed);
            final double fiddleY = fiddle(fiddleSeed);
            fiddleSeed = LinearCongruentialGenerator.next(fiddleSeed, seed);
            final double fiddleZ = fiddle(fiddleSeed);
            final double distanceX = (xEven ? fractX : fractX - 1.0) + fiddleX;
            final double distanceY = (yEven ? fractY : fractY - 1.0) + fiddleY;
            final double distanceZ = (zEven ? fractZ : fractZ - 1.0) + fiddleZ;
            final double next = distanceZ * distanceZ + distanceY * distanceY + distanceX * distanceX;
            if (minFiddledDistance > next) {
                minI = i;
                minFiddledDistance = next;
            }
        }
        return new int[]{(minI & 4) == 0 ? parentX : parentX + 1, (minI & 2) == 0 ? parentY : parentY + 1, (minI & 1) == 0 ? parentZ : parentZ + 1};
    }

    private static double fiddle(final long rval) {
        return (double) (((rval >> 24) & (1024 - 1)) - (1024 / 2)) * (0.9 / 1024.0);
    }
}
