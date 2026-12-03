package gg.hcfrevival.revival.obfuscator;

import static gg.hcfrevival.revival.obfuscator.GatedEntity.ABSENT;
import static gg.hcfrevival.revival.obfuscator.GatedEntity.DROPPED_ITEM;
import static gg.hcfrevival.revival.obfuscator.GatedEntity.FAILED;
import static gg.hcfrevival.revival.obfuscator.GatedEntity.OWNER;
import static gg.hcfrevival.revival.obfuscator.GatedEntity.PAIRED;
import static gg.hcfrevival.revival.obfuscator.GatedEntity.PENDING;
import static gg.hcfrevival.revival.obfuscator.GatedEntity.THROWN_POTION;
import static gg.hcfrevival.revival.obfuscator.PerceptionGate.HIDDEN;
import static gg.hcfrevival.revival.obfuscator.PerceptionGate.PERCEIVED;
import static gg.hcfrevival.revival.obfuscator.PerceptionGate.TEST;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import gg.hcfrevival.revival.RevivalTest;
import org.junit.jupiter.api.Test;

@RevivalTest
class GatedEntitiesTest {

    private static final double NEAR = 10.0 * 10.0;
    private static final double FAR = 20.0 * 20.0;

    private static int dueTicks(final int kind, final byte flags, final double distanceSq) {
        int due = 0;
        for (int tick = 0; tick < 20; tick++) {
            if (GatedEntities.due(kind, flags, tick, 7, distanceSq)) {
                due++;
            }
        }
        return due;
    }

    @Test
    void aNewViewerIsTestedAtOnce() {
        for (int tick = 0; tick < 10; tick++) {
            assertTrue(GatedEntities.due(THROWN_POTION, ABSENT, tick, 7, FAR));
            assertTrue(GatedEntities.due(DROPPED_ITEM, ABSENT, tick, 7, FAR));
        }
    }

    @Test
    void retestCadence() {
        assertEquals(10, dueTicks(THROWN_POTION, (byte) 0, FAR), "an unpaired potion viewer every 2 ticks");
        assertEquals(0, dueTicks(THROWN_POTION, PAIRED, FAR), "a paired potion viewer stays paired untested");
        assertEquals(5, dueTicks(DROPPED_ITEM, (byte) 0, NEAR), "an unpaired item viewer within 16 blocks every 4 ticks");
        assertEquals(2, dueTicks(DROPPED_ITEM, (byte) 0, FAR), "an unpaired item viewer beyond 16 blocks every 10 ticks");
        assertEquals(2, dueTicks(DROPPED_ITEM, PAIRED, NEAR), "a paired item viewer every 10 ticks");
        assertEquals(2, dueTicks(DROPPED_ITEM, (byte) (PAIRED | FAILED), NEAR));
        // Viewers are spread over the interval, not all tested on the same tick
        assertTrue(GatedEntities.due(DROPPED_ITEM, PAIRED, 3, 7, NEAR));
        assertFalse(GatedEntities.due(DROPPED_ITEM, PAIRED, 3, 8, NEAR));
    }

    @Test
    void aLineOfSightPairs() {
        assertEquals(PAIRED, GatedEntities.afterTest(THROWN_POTION, ABSENT, PERCEIVED));
        assertEquals(PAIRED, GatedEntities.afterTest(DROPPED_ITEM, (byte) 0, PERCEIVED));
        assertEquals(PAIRED, GatedEntities.afterTest(DROPPED_ITEM, (byte) (PAIRED | FAILED), PERCEIVED), "a line clears the failure");
        assertEquals(0, GatedEntities.afterTest(DROPPED_ITEM, ABSENT, HIDDEN));
        assertEquals(0, GatedEntities.afterTest(THROWN_POTION, (byte) 0, HIDDEN));
    }

    @Test
    void anItemIsUnpairedOnlyAfterTwoFailedTestsInARow() {
        byte flags = PAIRED;
        flags = GatedEntities.afterTest(DROPPED_ITEM, flags, HIDDEN);
        assertEquals(PAIRED | FAILED, flags, "still paired after one failure");
        flags = GatedEntities.afterTest(DROPPED_ITEM, flags, PERCEIVED);
        flags = GatedEntities.afterTest(DROPPED_ITEM, flags, HIDDEN);
        assertEquals(PAIRED | FAILED, flags, "a line in between starts the count again");
        flags = GatedEntities.afterTest(DROPPED_ITEM, flags, HIDDEN);
        assertEquals(0, flags, "unpaired on the second failure in a row");
    }

    @Test
    void aPairedPotionStaysPaired() {
        assertEquals(PAIRED | OWNER, GatedEntities.afterTest(THROWN_POTION, (byte) (PAIRED | OWNER), HIDDEN));
        assertEquals(PAIRED, GatedEntities.afterTest(THROWN_POTION, PAIRED, HIDDEN));
    }

    @Test
    void outOfBudgetSendsTheEntityAndRetriesAPairedViewerNextTick() {
        assertEquals(PAIRED | PENDING, GatedEntities.afterTest(THROWN_POTION, ABSENT, TEST), "not yet paired: sent without a test");
        assertEquals(PAIRED | PENDING, GatedEntities.afterTest(DROPPED_ITEM, (byte) 0, TEST), "tested hidden before: still sent when there is no answer now");
        assertEquals(PAIRED | FAILED | PENDING, GatedEntities.afterTest(DROPPED_ITEM, (byte) (PAIRED | FAILED), TEST), "never unpaired for lack of budget");
        // A pending viewer is due on every tick, whatever its interval, until a test runs
        for (int tick = 0; tick < 10; tick++) {
            assertTrue(GatedEntities.due(DROPPED_ITEM, (byte) (PAIRED | PENDING), tick, 7, FAR));
            assertTrue(GatedEntities.due(THROWN_POTION, PENDING, tick, 7, FAR));
        }
        assertEquals(PAIRED, GatedEntities.afterTest(DROPPED_ITEM, (byte) (PAIRED | PENDING), PERCEIVED), "a test clears pending");
        assertEquals(0, GatedEntities.afterTest(DROPPED_ITEM, PENDING, HIDDEN));
        assertEquals(PAIRED | FAILED, GatedEntities.afterTest(DROPPED_ITEM, (byte) (PAIRED | PENDING), HIDDEN));
    }

    @Test
    void viewersWhoLeftAreForgottenOnceASecondSpreadOverItByEntity() {
        for (int entity = 0; entity < 40; entity++) {
            int forgets = 0;
            for (int tick = 0; tick < 60; tick++) {
                if (GatedEntities.forgetsNow(tick, entity)) {
                    forgets++;
                }
            }
            assertEquals(3, forgets, "entity " + entity + " in 3 seconds");
        }
        assertTrue(GatedEntities.forgetsNow(13, 7));
        assertFalse(GatedEntities.forgetsNow(13, 8), "the next entity forgets on another tick");
        assertTrue(GatedEntities.forgetsNow(-27, 7), "a tick counter that wrapped still divides evenly");
    }

    @Test
    void theWalkStartsAtARotatingOffsetAndVisitsEveryEntryOnce() {
        for (int n = 1; n <= 7; n++) {
            for (int tick = 0; tick < 2 * n; tick++) {
                final int start = Math.floorMod(tick, n);
                final boolean[] seen = new boolean[n];
                for (int k = 0; k < n; k++) {
                    final int index = GatedEntities.rotated(start, k, n);
                    assertFalse(seen[index]);
                    seen[index] = true;
                }
                assertEquals(start, GatedEntities.rotated(start, 0, n), "tick " + tick + " starts at " + start);
            }
        }
    }

    @Test
    void theEntityCapStopsEntityTestsAndCountsItsOwnRunouts() {
        final PerceptionGate.State state = new PerceptionGate.State().at(1);
        final long shared = PerceptionGate.budgetRunouts();
        final long entities = PerceptionGate.poolRunouts(PerceptionGate.POOL_ENTITIES);
        state.lookups = 500;
        state.poolLookups[PerceptionGate.POOL_ENTITIES] = 500;
        assertFalse(state.outOfBudget(1000, PerceptionGate.POOL_ENTITIES, 600));
        state.poolLookups[PerceptionGate.POOL_ENTITIES] = 600;
        assertTrue(state.outOfBudget(1000, PerceptionGate.POOL_ENTITIES, 600), "the entity cap is reached first");
        assertEquals(entities + 1, PerceptionGate.poolRunouts(PerceptionGate.POOL_ENTITIES));
        assertEquals(shared, PerceptionGate.budgetRunouts(), "counted as the cap's runout, not the shared budget's");
        assertFalse(state.outOfBudget(1000, PerceptionGate.POOL_ENTITIES, 0), "0 is no cap");
        state.lookups = 1000;
        assertTrue(state.outOfBudget(1000, PerceptionGate.POOL_ENTITIES, 0), "the shared budget still applies");
        assertEquals(shared + 1, PerceptionGate.budgetRunouts());
        // Events outside the pool keep what the entities left
        assertFalse(new PerceptionGate.State().at(2).outOfBudget(1000, PerceptionGate.POOL_ENTITIES, 600));
    }

    @Test
    void itemsInOneBlockShareATestPerViewer() {
        final net.minecraft.core.BlockPos block = new net.minecraft.core.BlockPos(10, 64, -3);
        assertEquals(PerceptionGate.blockKey(block, 5), PerceptionGate.blockKey(new net.minecraft.core.BlockPos(10, 64, -3), 5), "same block, same viewer");
        assertTrue(PerceptionGate.blockKey(block, 5) != PerceptionGate.blockKey(block, 6), "another viewer tests on its own");
        assertTrue(PerceptionGate.blockKey(block, 5) != PerceptionGate.blockKey(block.above(), 5), "another block tests on its own");
    }

    @Test
    void publishedPairsAndOwners() {
        final GatedEntity state = new GatedEntity(THROWN_POTION, null, 64.0 * 64.0);
        assertFalse(state.pairs(1), "nobody before the first decision");
        state.set(1, ABSENT, (byte) (PAIRED | OWNER));
        state.set(2, ABSENT, PAIRED);
        state.set(3, ABSENT, (byte) 0);
        state.publish();
        assertTrue(state.pairs(1) && state.showsOwner(1));
        assertTrue(state.pairs(2) && !state.showsOwner(2));
        assertFalse(state.pairs(3) || state.showsOwner(3));
        state.forget(state.viewers.remove(2));
        state.publish();
        assertFalse(state.pairs(2), "a forgotten viewer is unpaired");
        state.open();
        assertTrue(state.pairs(3) && state.showsOwner(3), "open pairs everyone and names the owner");
        state.set(1, ABSENT, PAIRED);
        state.publish();
        assertTrue(state.pairs(1) && !state.pairs(3), "closed again from the next decision");
    }

    @Test
    void aFailureAloneDoesNotRepublish() {
        final GatedEntity state = new GatedEntity(DROPPED_ITEM, null, 32.0 * 32.0);
        state.set(1, ABSENT, PAIRED);
        state.publish();
        state.set(1, PAIRED, (byte) (PAIRED | FAILED));
        assertFalse(state.dirty);
        state.set(1, (byte) (PAIRED | FAILED), (byte) 0);
        assertTrue(state.dirty);
    }
}
