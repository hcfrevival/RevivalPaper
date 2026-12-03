package gg.hcfrevival.revival.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import gg.hcfrevival.revival.RevivalTest;
import java.util.Set;
import net.minecraft.resources.Identifier;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

@RevivalTest
class PerceptionGateSettingsTest {

    private static ConfigReader reader(final String yaml) throws InvalidConfigurationException {
        final YamlConfiguration config = new YamlConfiguration();
        config.loadFromString(yaml);
        return new ConfigReader(config);
    }

    @Test
    void defaultsAreOffAndWrittenBack() throws InvalidConfigurationException {
        final ConfigReader reader = reader("");
        final PerceptionGateSettings settings = PerceptionGateSettings.read(reader);
        assertEquals(new PerceptionGateSettings(false, 8.0, 120.0, 24000, true, true, true, true, 6.0, true, 32.0, true,
            Set.of(Identifier.parse("minecraft:potion"), Identifier.parse("minecraft:splash_potion"), Identifier.parse("minecraft:lingering_potion")),
            true, true, true, 8000, new FrozenViewSettings(false,
                Set.of(Identifier.parse("minecraft:splash_potion"), Identifier.parse("minecraft:lingering_potion"), Identifier.parse("minecraft:golden_apple"), Identifier.parse("minecraft:enchanted_golden_apple")),
                Set.of(Identifier.parse("minecraft:totem_of_undying")), true, 48.0, 8000)), settings);
        assertTrue(reader.problems().isEmpty());
        assertEquals(settings, RevivalSettings.DEFAULTS.perceptionGate());
        reader.config().options().copyDefaults(true);
        final YamlConfiguration saved = new YamlConfiguration();
        saved.loadFromString(reader.config().saveToString());
        assertFalse(saved.getBoolean("perception-gate.enabled", true));
        assertEquals(120.0, saved.getDouble("perception-gate.view-angle"));
        assertEquals("blurred", saved.getString("perception-gate.unseen-sounds"));
        assertEquals("sound", saved.getString("perception-gate.unseen-splash"));
        assertEquals(32.0, saved.getDouble("perception-gate.max-event-distance"));
        assertEquals(3, saved.getStringList("perception-gate.dropped-items.items").size());
        assertTrue(saved.getBoolean("perception-gate.entities.thrown-potions", false));
        assertTrue(saved.getBoolean("perception-gate.entities.hide-unseen-thrower", false));
        assertTrue(saved.getBoolean("perception-gate.entities.dropped-items", false));
        assertEquals(8000, saved.getInt("perception-gate.entities.block-checks-per-tick"));
    }

    @Test
    void valuesAreRead() throws InvalidConfigurationException {
        final PerceptionGateSettings settings = PerceptionGateSettings.read(reader("""
            perception-gate:
              enabled: true
              near-radius: 4
              view-angle: 0
              block-checks-per-tick: 0
              totem-pop: false
              consume-sounds: false
              thrown-potions: false
              unseen-sounds: NONE
              sound-blur-radius: 3.5
              unseen-splash: none
              max-event-distance: 0
              dropped-items:
                enabled: false
                items: [minecraft:golden_apple]
              entities:
                thrown-potions: false
                hide-unseen-thrower: false
                dropped-items: false
                block-checks-per-tick: 0
              frozen-view:
                enabled: true
                hand-items: [minecraft:bread]
                hand-items-on-removal: []
                effect-particles: false
                max-distance: 20
                block-checks-per-tick: 100
            """));
        assertEquals(new PerceptionGateSettings(true, 4.0, 0.0, 0, false, false, false, false, 3.5, false, 0.0, false, Set.of(Identifier.parse("minecraft:golden_apple")),
            false, false, false, 0, new FrozenViewSettings(true, Set.of(Identifier.parse("minecraft:bread")), Set.of(), false, 20.0, 100)), settings);
    }

    @Test
    void badValuesFallBackAndAreReported() throws InvalidConfigurationException {
        final ConfigReader reader = reader("""
            perception-gate:
              near-radius: -1
              view-angle: 400
              block-checks-per-tick: -5
              unseen-sounds: loud
              sound-blur-radius: 1.0
              unseen-splash: maybe
              max-event-distance: -2
              dropped-items:
                items: ["not an id!", minecraft:potion]
            """);
        final PerceptionGateSettings settings = PerceptionGateSettings.read(reader);
        assertEquals(8.0, settings.nearRadius());
        assertEquals(120.0, settings.viewAngle());
        assertEquals(24000, settings.blockChecksPerTick());
        assertTrue(settings.blurUnseenSounds());
        assertEquals(6.0, settings.soundBlurRadius());
        assertTrue(settings.unseenSplashSound());
        assertEquals(32.0, settings.maxEventDistance());
        assertEquals(Set.of(Identifier.parse("minecraft:potion")), settings.droppedItems());
        assertEquals(8, reader.problems().size(), String.join("\n", reader.problems()));
    }

    @Test
    void aViewAngleBelowZeroFallsBack() throws InvalidConfigurationException {
        final ConfigReader reader = reader("""
            perception-gate:
              view-angle: -5
            """);
        assertEquals(120.0, PerceptionGateSettings.read(reader).viewAngle());
        assertEquals(1, reader.problems().size(), String.join("\n", reader.problems()));
    }
}
