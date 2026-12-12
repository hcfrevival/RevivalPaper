package gg.hcfr.revival.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import gg.hcfr.revival.RevivalTest;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

@RevivalTest
class NameplateSettingsTest {

    private static ConfigReader reader(final String yaml) throws InvalidConfigurationException {
        final YamlConfiguration config = new YamlConfiguration();
        config.loadFromString(yaml);
        return new ConfigReader(config);
    }

    @Test
    void defaultsMatchAVanillaNameTagWithTheMaskOff() throws InvalidConfigurationException {
        final ConfigReader reader = reader("");
        assertEquals(new NameplateSettings(0.275, 0.05, 1000, 32, 0.5, false, "§kHCFR", true, 10), NameplateSettings.read(reader));
        assertTrue(reader.problems().isEmpty());
        reader.config().options().copyDefaults(true);
        final YamlConfiguration saved = new YamlConfiguration();
        saved.loadFromString(reader.config().saveToString());
        assertFalse(saved.getBoolean("nameplates.mask-names.enabled"));
        assertEquals(0.275, saved.getDouble("nameplates.height"));
        assertEquals(0.05, saved.getDouble("nameplates.line-gap"));
        assertEquals("§kHCFR", saved.getString("nameplates.mask-names.name"));
        assertEquals(10, saved.getInt("nameplates.mask-names.swap-cooldown-ticks"));
    }

    @Test
    void badValuesFallBackAndAreReported() throws InvalidConfigurationException {
        final ConfigReader reader = reader("""
            nameplates:
              height: 0.4
              line-gap: 0.1
              line-width: 0
              sneak-opacity: 2
              sneak-view-range: -1
              mask-names:
                enabled: true
                name: "a profile name far too long"
                reveal-invisible-allies: false
                swap-cooldown-ticks: -4
            """);
        // An opacity under 4 is drawn fully opaque by the client, so it is refused rather than passed on
        assertEquals(new NameplateSettings(0.4, 0.1, 1000, 32, 0.5, true, "§kHCFR", false, 10), NameplateSettings.read(reader));
        assertEquals(5, reader.problems().size());
        assertTrue(reader.problems().getFirst().contains("nameplates.line-width"));
        assertTrue(reader.problems().getLast().contains("nameplates.mask-names.swap-cooldown-ticks"));
    }
}
