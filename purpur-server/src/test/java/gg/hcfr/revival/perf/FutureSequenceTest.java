package gg.hcfr.revival.perf;

import static org.junit.jupiter.api.Assertions.assertEquals;

import gg.hcfr.revival.RevivalTest;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;
import net.minecraft.util.Util;
import org.junit.jupiter.api.Test;

/** Leaf's faster way to collect a list of futures has to give the same list, in the same order, as vanilla's. */
@RevivalTest
class FutureSequenceTest {

    @Test
    void sameListInTheSameOrder() {
        for (final int size : new int[] {0, 1, 2, 300}) {
            final List<Integer> expected = IntStream.range(0, size).boxed().toList();
            for (final boolean faster : new boolean[] {false, true}) {
                final List<CompletableFuture<Integer>> futures = new ArrayList<>();
                for (int i = 0; i < size; i++) {
                    futures.add(new CompletableFuture<>());
                }
                final CompletableFuture<List<Integer>> all = Util.sequence(futures, faster);
                for (int i = size - 1; i >= 0; i--) { // completed last to first, so order can't come from timing
                    futures.get(i).complete(i);
                }
                assertEquals(expected, all.join(), size + " futures, faster " + faster);
            }
        }
    }
}
