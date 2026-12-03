package gg.hcfrevival.revival.config;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import gg.hcfrevival.revival.RevivalTest;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

@RevivalTest
class EquipmentSettingsTest {

    @Test
    void onByDefaultAndWrittenBack() throws InvalidConfigurationException {
        final ConfigReader reader = new ConfigReader(new YamlConfiguration());
        assertTrue(EquipmentSettings.read(reader).skipIdenticalObfuscatedUpdates());
        assertTrue(RevivalSettings.DEFAULTS.equipment().skipIdenticalObfuscatedUpdates());
        reader.config().options().copyDefaults(true);
        final YamlConfiguration saved = new YamlConfiguration();
        saved.loadFromString(reader.config().saveToString());
        assertTrue(saved.getBoolean("equipment.skip-identical-obfuscated-updates", false));
    }

    @Test
    void canBeTurnedOff() throws InvalidConfigurationException {
        final YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString("equipment:\n  skip-identical-obfuscated-updates: false\n");
        assertFalse(EquipmentSettings.read(new ConfigReader(yaml)).skipIdenticalObfuscatedUpdates());
    }
}
