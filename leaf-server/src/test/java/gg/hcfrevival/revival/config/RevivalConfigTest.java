package gg.hcfrevival.revival.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import gg.hcfrevival.revival.RevivalTest;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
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
