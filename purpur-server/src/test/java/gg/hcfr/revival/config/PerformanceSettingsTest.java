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
            """));
        assertTrue(settings.switches().values().stream().allMatch(Boolean::booleanValue), settings.switches().toString());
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
            """);
        final PerformanceSettings settings = PerformanceSettings.read(reader);
        assertFalse(settings.optimizeMobSpawning());
        assertEquals(new PerformanceSettings.SpawnThrottle(8, 25.0), settings.spawnThrottles().get(MobCategory.CREATURE));
        assertEquals(3, reader.problems().size(), reader.problems().toString());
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
                """)));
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
