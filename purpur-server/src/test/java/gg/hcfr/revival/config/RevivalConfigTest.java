package gg.hcfr.revival.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import gg.hcfr.revival.RevivalTest;
import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

@RevivalTest
class RevivalConfigTest {

    private static final String BROKEN = "config-version: 1\nworld-settings: [\n";

    @TempDir
    Path dir;

    private File file;

    @BeforeEach
    void setUp() {
        this.file = this.dir.resolve("revival.yml").toFile();
    }

    @Test
    void createsMissingFileWithDefaults() throws Exception {
        RevivalConfig.init(this.file);

        assertTrue(this.file.isFile());
        final YamlConfiguration saved = YamlConfiguration.loadConfiguration(this.file);
        assertEquals(RevivalConfig.CURRENT_VERSION, saved.getInt("config-version"));
        assertTrue(saved.isConfigurationSection("world-settings.default"));
        assertTrue(Files.readString(this.file.toPath()).startsWith("# " + RevivalConfig.HEADER.getFirst()));
        assertEquals(RevivalConfig.CURRENT_VERSION, RevivalConfig.settings().configVersion());
    }

    @Test
    void versionOneFileIsMigrated() throws Exception {
        // What a version 1 file meant when it named no profile: legacy-1.7, the default before hcfr
        Files.writeString(this.file.toPath(), """
            config-version: 1
            world-settings:
              default:
                legacy-combat:
                  projectiles:
                    snowball:
                      enabled: false
            """);

        RevivalConfig.init(this.file);

        final YamlConfiguration saved = YamlConfiguration.loadConfiguration(this.file);
        assertEquals(RevivalConfig.CURRENT_VERSION, saved.getInt("config-version"));
        assertEquals(List.of("#minecraft:swords"), saved.getStringList("world-settings.default.legacy-combat.weapons"), "it keeps the swords it had by default");
        assertEquals("legacy-1.7", saved.getString("world-settings.default.legacy-combat.knockback-profile"));
        assertEquals("legacy-1.7", RevivalConfig.settings().legacyCombat(ConfigReader.DEFAULT_WORLD).knockbackProfileName());
        assertFalse(saved.getBoolean("world-settings.default.legacy-combat.projectiles.snowball.enabled"), "its own values stand");
        assertTrue(saved.getBoolean("world-settings.default.legacy-combat.projectiles.ice-ball.enabled"), "new keys arrive with their defaults");
        assertTrue(saved.isConfigurationSection("performance"));
    }

    @Test
    void versionOneFileKeepsTheProfileItNames() throws Exception {
        Files.writeString(this.file.toPath(), """
            config-version: 1
            world-settings:
              default:
                legacy-combat:
                  knockback-profile: lunar
            """);

        RevivalConfig.init(this.file);

        assertEquals("lunar", YamlConfiguration.loadConfiguration(this.file).getString("world-settings.default.legacy-combat.knockback-profile"));
    }

    @Test
    void legacyWrittenFileUpgrades() throws Exception {
        // The fixture is revival.yml as RevivalPaper-Legacy 26.2-bc64ee3 wrote it, after /revival kb create, set, use and save
        try (InputStream in = RevivalConfigTest.class.getResourceAsStream("/revival/legacy-26.2-revival.yml")) {
            Files.copy(in, this.file.toPath());
        }
        final YamlConfiguration legacy = YamlConfiguration.loadConfiguration(this.file);
        final File fresh = this.dir.resolve("fresh.yml").toFile();
        RevivalConfig.init(fresh);
        final YamlConfiguration known = YamlConfiguration.loadConfiguration(fresh);

        RevivalConfig.init(this.file);

        final YamlConfiguration saved = YamlConfiguration.loadConfiguration(this.file);
        assertEquals(RevivalConfig.CURRENT_VERSION, saved.getInt("config-version"));
        assertEquals(0, RevivalConfig.loadInfo().problems());
        for (final String key : legacy.getKeys(true)) {
            if (legacy.isConfigurationSection(key) || key.equals("config-version")) {
                continue;
            }
            assertEquals(legacy.get(key), saved.get(key), key + " changed");
            if (!key.startsWith(KnockbackProfile.PROFILES + ".")) {
                assertTrue(known.contains(key.replaceFirst("^world-settings\\.[^.]+\\.", "world-settings.default.")), key + " is no longer read");
            }
        }
        final RevivalSettings live = RevivalConfig.settings();
        for (final String profile : List.of("upgrade-test", "lunar")) { // a custom profile and an edited preset
            assertEquals(legacy.getConfigurationSection(KnockbackProfile.PROFILES + "." + profile).getValues(false), live.knockbackProfiles().get(profile).values());
        }
        assertEquals("upgrade-test", live.legacyCombat(ConfigReader.DEFAULT_WORLD).knockbackProfileName());
        assertEquals("lunar", live.legacyCombat("world_nether").knockbackProfileName());
    }

    @Test
    void keepsOwnerComments() throws Exception {
        Files.writeString(this.file.toPath(), """
            config-version: 1
            # arena overrides, tuned by staff
            world-settings:
              default: {}
            """);

        RevivalConfig.init(this.file);

        assertTrue(Files.readString(this.file.toPath()).contains("# arena overrides, tuned by staff"));
    }

    @Test
    void malformedFileStopsStartupAndIsNotOverwritten() throws Exception {
        Files.writeString(this.file.toPath(), BROKEN);

        assertThrows(InvalidConfigurationException.class, () -> RevivalConfig.init(this.file));
        assertEquals(BROKEN, Files.readString(this.file.toPath()));
    }

    @Test
    void failedReloadKeepsLiveSettings() throws Exception {
        RevivalConfig.init(this.file);
        final RevivalSettings live = RevivalConfig.settings();
        Files.writeString(this.file.toPath(), BROKEN);

        final RevivalConfig.Reload result = RevivalConfig.reload();

        assertFalse(result.loaded());
        assertSame(live, RevivalConfig.settings());
        assertEquals(BROKEN, Files.readString(this.file.toPath()));
    }

    @Test
    void loadInfoTracksLoadsAndUnsavedKnockbackEdits() throws Exception {
        RevivalConfig.init(this.file);
        RevivalConfig.LoadInfo info = RevivalConfig.loadInfo();
        assertEquals(this.file.getPath(), info.path());
        assertTrue(info.loadedAtMillis() > 0L);
        assertFalse(info.reloaded());
        assertEquals(0L, info.unsavedKnockbackSinceMillis());

        RevivalConfig.update(settings -> settings.withProfile("status-test", KnockbackProfile.LEGACY_1_7));
        final long since = RevivalConfig.loadInfo().unsavedKnockbackSinceMillis();
        assertTrue(since > 0L);
        RevivalConfig.update(settings -> settings.withWorldProfile(ConfigReader.DEFAULT_WORLD, "kohi"));
        assertEquals(since, RevivalConfig.loadInfo().unsavedKnockbackSinceMillis(), "the first unsaved edit's time stands");
        RevivalConfig.saveKnockback();
        assertEquals(0L, RevivalConfig.loadInfo().unsavedKnockbackSinceMillis());

        RevivalConfig.update(settings -> settings.withWorldProfile(ConfigReader.DEFAULT_WORLD, "lunar"));
        assertTrue(RevivalConfig.reload().loaded());
        info = RevivalConfig.loadInfo();
        assertTrue(info.reloaded());
        assertEquals(0L, info.unsavedKnockbackSinceMillis(), "a reload drops the edits");
        assertEquals(0, info.problems());
    }

    @Test
    void refusedReloadIsRecorded() throws Exception {
        RevivalConfig.init(this.file);
        final long loaded = RevivalConfig.loadInfo().loadedAtMillis();
        Files.writeString(this.file.toPath(), BROKEN);

        assertFalse(RevivalConfig.reload().loaded());

        final RevivalConfig.LoadInfo info = RevivalConfig.loadInfo();
        assertEquals(loaded, info.loadedAtMillis(), "the live settings are still the startup ones");
        assertTrue(info.failedReloadAtMillis() >= loaded);
    }

    @Test
    void reloadReportsValuesWithTheWrongType() throws Exception {
        Files.writeString(this.file.toPath(), "config-version: one\n");
        RevivalConfig.init(this.file);

        final RevivalConfig.Reload result = RevivalConfig.reload();

        assertTrue(result.loaded());
        assertEquals(1, result.problems().size());
        assertEquals(RevivalConfig.CURRENT_VERSION, RevivalConfig.settings().configVersion());
    }

    @Test
    void newerConfigVersionIsNotDowngraded() throws Exception {
        Files.writeString(this.file.toPath(), "config-version: 99\n");

        RevivalConfig.init(this.file);

        assertEquals(99, YamlConfiguration.loadConfiguration(this.file).getInt("config-version"));
        assertEquals(99, RevivalConfig.settings().configVersion());
    }
}
