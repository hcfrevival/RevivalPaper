package gg.hcfrevival.revival.obfuscator;

import static gg.hcfrevival.revival.obfuscator.FrozenView.FREEZE;
import static gg.hcfrevival.revival.obfuscator.FrozenView.HOLD;
import static gg.hcfrevival.revival.obfuscator.FrozenView.SEND;
import static gg.hcfrevival.revival.obfuscator.FrozenView.UNFREEZE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import gg.hcfrevival.revival.RevivalTest;
import gg.hcfrevival.revival.config.FrozenViewSettings;
import java.util.Set;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

@RevivalTest
class FrozenViewTest {

    private static final Identifier AIR = Identifier.withDefaultNamespace("air");
    private static final Identifier SWORD = Identifier.withDefaultNamespace("diamond_sword");
    private static final Identifier POTION = Identifier.withDefaultNamespace("splash_potion");
    private static final Identifier APPLE = Identifier.withDefaultNamespace("golden_apple");
    private static final Identifier TOTEM = Identifier.withDefaultNamespace("totem_of_undying");
    private static final Set<Identifier> HAND = Set.of(POTION, APPLE);
    private static final Set<Identifier> ON_REMOVAL = Set.of(TOTEM);

    private static int slot(final Identifier old, final Identifier now) {
        return FrozenView.slot(false, false, old, now, HAND, ON_REMOVAL);
    }

    @Test
    void aHandItemFreezesTheSlotEitherWay() {
        assertEquals(FREEZE, slot(SWORD, POTION), "selecting a potion");
        assertEquals(FREEZE, slot(POTION, AIR), "throwing the last one");
        assertEquals(FREEZE, slot(POTION, SWORD), "back to the sword");
        assertEquals(FREEZE, slot(AIR, APPLE));
        assertEquals(SEND, slot(SWORD, AIR), "unlisted items are untouched");
        assertEquals(SEND, slot(AIR, SWORD));
    }

    @Test
    void anOnRemovalItemFreezesOnlyWhenItLeaves() {
        assertEquals(SEND, slot(AIR, TOTEM), "equipping a totem is sent");
        assertEquals(SEND, slot(SWORD, TOTEM));
        assertEquals(FREEZE, slot(TOTEM, AIR), "losing it on a pop is withheld");
        assertEquals(FREEZE, slot(TOTEM, SWORD));
    }

    @Test
    void aFrozenSlotHoldsEveryChangeUntilItIsBack() {
        assertEquals(HOLD, FrozenView.slot(true, false, SWORD, AIR, HAND, ON_REMOVAL), "unlisted, but the slot is frozen");
        assertEquals(HOLD, FrozenView.slot(true, false, AIR, SWORD, Set.of(), Set.of()));
        assertEquals(UNFREEZE, FrozenView.slot(true, true, POTION, SWORD, HAND, ON_REMOVAL), "the viewer already has it: unfrozen silently");
    }

    @Test
    void aTestRunsOnlyWhenItCanChangeWhatIsSent() {
        assertEquals(FrozenView.AS_IS, FrozenView.route(false, 0), "nothing frozen and nothing that could freeze: sent whole, no test");
        assertEquals(FrozenView.TESTED, FrozenView.route(false, FrozenView.MAIN), "a listed item in a hand: test");
        assertEquals(FrozenView.TESTED, FrozenView.route(false, FrozenView.MAIN | FrozenView.OFF));
        assertEquals(FrozenView.HELD, FrozenView.route(true, 0), "already frozen: held without a test, left to the cadence retest");
        assertEquals(FrozenView.HELD, FrozenView.route(true, FrozenView.OFF));
        // Scrolling between unlisted items is never a candidate
        assertEquals(SEND, slot(SWORD, Identifier.withDefaultNamespace("bow")));
    }

    @Test
    void retestCadenceByDistance() {
        assertEquals(2, FrozenView.interval(10.0 * 10.0, false));
        assertEquals(2, FrozenView.interval(16.0 * 16.0, false));
        assertEquals(4, FrozenView.interval(17.0 * 17.0, false));
        assertEquals(4, FrozenView.interval(32.0 * 32.0, false));
        assertEquals(10, FrozenView.interval(40.0 * 40.0, false));
        assertEquals(4, FrozenView.interval(10.0 * 10.0, true), "doubled when only particles are frozen");
        assertEquals(20, FrozenView.interval(40.0 * 40.0, true));
        assertEquals(0, FrozenView.tier(5.0));
        assertEquals(2, FrozenView.tier(1.0e6));
    }

    @Test
    void viewersAreSpreadOverTheInterval() {
        int due = 0;
        for (int tick = 0; tick < 20; tick++) {
            if (FrozenView.due(tick, 7, 4)) {
                due++;
            }
        }
        assertEquals(5, due);
        assertTrue(FrozenView.due(1, 7, 4));
        assertFalse(FrozenView.due(1, 8, 4), "another viewer on another tick");
    }

    @Test
    void maxDistance() {
        final FrozenViewSettings view = new FrozenViewSettings(true, HAND, ON_REMOVAL, true, 48.0, 8000);
        assertEquals(48.0 * 48.0, FrozenView.maxDistanceSq(view));
        assertEquals(Double.POSITIVE_INFINITY, FrozenView.maxDistanceSq(new FrozenViewSettings(true, HAND, ON_REMOVAL, true, 0.0, 8000)), "0 is no limit");
    }

    @Test
    void theFrozenCapIsItsOwnPool() {
        final PerceptionGate.State state = new PerceptionGate.State().at(1);
        final long frozen = PerceptionGate.poolRunouts(PerceptionGate.POOL_FROZEN);
        final long entities = PerceptionGate.poolRunouts(PerceptionGate.POOL_ENTITIES);
        state.lookups = 900;
        state.poolLookups[PerceptionGate.POOL_ENTITIES] = 900;
        assertFalse(state.outOfBudget(20000, PerceptionGate.POOL_FROZEN, 800), "the entities' spend is not frozen view's");
        state.poolLookups[PerceptionGate.POOL_FROZEN] = 800;
        assertTrue(state.outOfBudget(20000, PerceptionGate.POOL_FROZEN, 800));
        assertEquals(frozen + 1, PerceptionGate.poolRunouts(PerceptionGate.POOL_FROZEN));
        assertEquals(entities, PerceptionGate.poolRunouts(PerceptionGate.POOL_ENTITIES));
        final PerceptionGate.State next = state.at(2);
        assertFalse(next.outOfBudget(20000, PerceptionGate.POOL_FROZEN, 800), "a new tick, a new cap");
        assertEquals(800, next.lastPoolLookups[PerceptionGate.POOL_FROZEN]);
    }

    @Test
    void aTestIsCountedAndCachedForTheTick() {
        final PerceptionGate.State state = new PerceptionGate.State().at(3);
        final long key = PerceptionGate.key(4, 5);
        assertEquals(PerceptionGate.HIDDEN, state.count(state.seen, key, false, PerceptionGate.POOL_FROZEN, 40));
        assertEquals(PerceptionGate.HIDDEN, state.seen.get(key));
        assertEquals(1, state.tests);
        assertEquals(40, state.lookups);
        assertEquals(1, state.poolTests[PerceptionGate.POOL_FROZEN]);
        assertEquals(0, state.poolTests[PerceptionGate.POOL_ENTITIES]);
        state.frozenPairs = 3;
        assertEquals(3, state.at(4).lastFrozenPairs);
        assertEquals(0, state.frozenPairs);
    }
}
