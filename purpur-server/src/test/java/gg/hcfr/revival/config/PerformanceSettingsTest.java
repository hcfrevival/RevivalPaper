package gg.hcfr.revival.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import gg.hcfr.revival.RevivalTest;
import gg.hcfr.revival.perf.Perf;
import net.minecraft.world.entity.MobCategory;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

@RevivalTest
class PerformanceSettingsTest {

    private static ConfigReader reader(final String yaml) throws InvalidConfigurationException {
        final YamlConfiguration config = new YamlConfiguration();
        config.loadFromString(yaml);
        return new ConfigReader(config);
    }

    @Test
    void everySwitchDefaultsToOffAndIsWrittenBack() throws InvalidConfigurationException {
        final ConfigReader reader = reader("");
        final PerformanceSettings settings = PerformanceSettings.read(reader);
        assertTrue(settings.switches().values().stream().noneMatch(Boolean::booleanValue), settings.switches().toString());
        assertEquals(new PerformanceSettings.SpawnThrottle(8, 25.0), settings.spawnThrottles().get(MobCategory.MONSTER));
        assertFalse(settings.spawnThrottles().containsKey(MobCategory.MISC));
        assertTrue(reader.problems().isEmpty());
        reader.config().options().copyDefaults(true);
        final YamlConfiguration saved = new YamlConfiguration();
        saved.loadFromString(reader.config().saveToString());
        for (final String key : settings.switches().keySet()) {
            final String path = "performance." + key;
            assertTrue(saved.isBoolean(path) || saved.isBoolean(path + ".enabled"), path + " is not in the saved file");
        }
        assertEquals(8, saved.getInt("performance.throttle-mob-spawning.water_ambient.min-failed"));
        assertEquals(25.0, saved.getDouble("performance.throttle-mob-spawning.water_ambient.spawn-chance"));
        // Gale's intervals default to what vanilla does, and are written back with those values
        assertEquals(PerformanceSettings.Intervals.VANILLA, settings.intervals());
        assertTrue(settings.intervals().changed().isEmpty(), settings.intervals().changed().toString());
        assertEquals(1, saved.getInt("performance.reduced-intervals.check-stuck-in-wall"));
        assertEquals(-1, saved.getInt("performance.max-projectile-chunk-loads.per-projectile.max"));
        assertTrue(saved.getBoolean("performance.load-chunks-to-spawn-phantoms"));
    }

    @Test
    void asyncPathfindingSizesItselfAndReportsABadPolicy() throws InvalidConfigurationException {
        final PerformanceSettings.AsyncPathfinding stock = PerformanceSettings.read(reader("")).asyncPathfinding();
        assertEquals(new PerformanceSettings.AsyncPathfinding(false, 0, 0, 0, PerformanceSettings.RejectPolicy.CALLER_RUNS), stock);
        assertEquals(0, stock.threads(16)); // off: no threads at all
        final ConfigReader reader = reader("""
            performance:
              async-pathfinding:
                enabled: true
                keepalive: -5
                reject-policy: sometimes
            """);
        final PerformanceSettings settings = PerformanceSettings.read(reader);
        final PerformanceSettings.AsyncPathfinding paths = settings.asyncPathfinding();
        assertEquals(new PerformanceSettings.AsyncPathfinding(true, 0, 0, 0, PerformanceSettings.RejectPolicy.CALLER_RUNS), paths);
        assertEquals(2, reader.problems().size(), reader.problems().toString());
        // Leaf's sizing: a quarter of the processors and at least one thread, 256 queued paths per thread
        assertEquals(4, paths.threads(16));
        assertEquals(1, paths.threads(2));
        assertEquals(1024, paths.queue(16));
        final PerformanceSettings.AsyncPathfinding fixed = PerformanceSettings.read(reader("""
            performance:
              async-pathfinding:
                enabled: true
                max-threads: 3
                queue-size: 100
                reject-policy: flush_all
            """)).asyncPathfinding();
        assertEquals(3, fixed.threads(16));
        assertEquals(100, fixed.queue(16));
        assertEquals(PerformanceSettings.RejectPolicy.FLUSH_ALL, fixed.rejectPolicy());
        try {
            Perf.apply(settings);
            assertTrue(Perf.asyncPathfinding);
            assertEquals(Math.max(Runtime.getRuntime().availableProcessors() / 4, 1), Perf.asyncPathfindingMaxThreads);
            assertEquals(Perf.asyncPathfindingMaxThreads * 256, Perf.asyncPathfindingQueueSize);
        } finally {
            Perf.apply(RevivalSettings.DEFAULTS.performance());
        }
        assertFalse(Perf.asyncPathfinding);
        assertEquals(0, Perf.asyncPathfindingMaxThreads);
    }

    @Test
    void readsGaleIntervals() throws InvalidConfigurationException {
        try {
            final PerformanceSettings settings = PerformanceSettings.read(reader("""
                performance:
                  reduced-intervals:
                    check-stuck-in-wall: 10
                    villager-item-repickup: 100
                    update-entity-line-of-sight: 4
                    increase-time-statistics: 0
                  max-projectile-chunk-loads:
                    per-tick: 10
                    per-projectile:
                      max: 10
                      reset-movement-after-reach-limit: true
                  load-chunks-to-spawn-phantoms: false
                """));
            assertEquals(new PerformanceSettings.Intervals(10, 100, 4, 0, 10, 10, true, false, false), settings.intervals());
            assertEquals(8, settings.intervals().changed().size(), settings.intervals().changed().toString());
            assertFalse(settings.intervals().changed().containsKey("max-projectile-chunk-loads.per-projectile.remove-from-world-after-reach-limit"));
            Perf.apply(settings);
            assertEquals(10, Perf.checkStuckInWallInterval);
            assertEquals(4, Perf.updateEntityLineOfSightInterval);
            assertEquals(1, Perf.increaseTimeStatisticsInterval); // a player's tick divides by it, so never below 1
            assertEquals(10, Perf.projectileChunkLoadsPerProjectile);
            assertFalse(Perf.loadChunksToSpawnPhantoms);
        } finally {
            Perf.apply(RevivalSettings.DEFAULTS.performance());
        }
        assertEquals(1, Perf.checkStuckInWallInterval);
        assertTrue(Perf.loadChunksToSpawnPhantoms);
    }

    @Test
    void readsLeafKeyNames() throws InvalidConfigurationException {
        final PerformanceSettings settings = PerformanceSettings.read(reader("""
            performance:
              async-mob-spawning:
                enabled: true
              optimize-mob-spawning: true
              optimize-mob-despawn: true
              throttle-mob-spawning:
                enabled: true
                monster:
                  min-failed: -1
                  spawn-chance: 50
              optimize-random-tick: true
              optimize-player-movement: true
              optimize-block-entities: true
              dab:
                enabled: true
                start-distance: 16
                max-tick-freq: 10
                activation-dist-mod: 7
                dont-enable-if-in-water: true
                blacklisted-entities: [minecraft:piglin]
              optimize-entity-activation: true
              faster-structure-gen-future-sequencing: true
              async-pathfinding:
                enabled: true
            """));
        assertTrue(settings.switches().values().stream().allMatch(Boolean::booleanValue), settings.switches().toString());
        assertEquals(new PerformanceSettings.Dab(true, 16.0, 10, 7.0, true, java.util.List.of("minecraft:piglin")), settings.dab());
        assertEquals(new PerformanceSettings.SpawnThrottle(-1, 50.0), settings.spawnThrottles().get(MobCategory.MONSTER));
    }

    @Test
    void badThrottleValuesFallBackAndAreReported() throws InvalidConfigurationException {
        final ConfigReader reader = reader("""
            performance:
              optimize-mob-spawning: sometimes
              throttle-mob-spawning:
                creature:
                  min-failed: -2
                  spawn-chance: 250
              dab:
                max-tick-freq: 0
            """);
        final PerformanceSettings settings = PerformanceSettings.read(reader);
        assertFalse(settings.optimizeMobSpawning());
        assertEquals(new PerformanceSettings.SpawnThrottle(8, 25.0), settings.spawnThrottles().get(MobCategory.CREATURE));
        assertEquals(new PerformanceSettings.Dab(false, 12.0, 20, 8.0, false, java.util.List.of("villager", "axolotl", "hoglin", "zombified_piglin", "goat")), settings.dab()); // Leaf's defaults
        assertEquals(4, reader.problems().size(), reader.problems().toString());
    }

    @Test
    void appliesToTheStatics() throws InvalidConfigurationException {
        try {
            Perf.apply(PerformanceSettings.read(reader("""
                performance:
                  throttle-mob-spawning:
                    enabled: true
                    monster:
                      min-failed: 3
                      spawn-chance: 25
                  dab:
                    start-distance: 16
                """)));
            assertEquals(256.0, Perf.dabStartDistanceSquared);
            assertTrue(Perf.throttleMobSpawning);
            assertFalse(Perf.asyncMobSpawning);
            assertEquals(3L, Perf.throttleMinFailed[MobCategory.MONSTER.ordinal()]);
            assertEquals(-1L, Perf.throttleMinFailed[MobCategory.MISC.ordinal()]); // never throttled: nothing in it spawns
            assertEquals(Math.round(0.25 * Integer.MAX_VALUE), Perf.throttleSpawnChance[MobCategory.MONSTER.ordinal()]);
        } finally {
            Perf.apply(RevivalSettings.DEFAULTS.performance());
        }
    }
}
