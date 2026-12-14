package gg.hcfr.revival.config;

import gg.hcfr.revival.command.RevivalCommand;
import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import net.minecraft.server.MinecraftServer;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jspecify.annotations.Nullable;

/**
 * Loads revival.yml, the RevivalPaper counterpart of purpur.yml.
 * <p>
 * The server loads it once at startup ({@link #init}); {@code /revival reload} and {@code /reload}
 * re-read it ({@link #reload}). Every load produces a fresh {@link RevivalSettings} snapshot, which
 * replaces the live one only when the whole file loaded.
 */
public final class RevivalConfig {

    public static final int CURRENT_VERSION = 3;

    static final List<String> HEADER = List.of(
        "This is the main configuration file for RevivalPaper.",
        "It controls the 1.7.10 combat layer: legacy weapons, knockback profiles, hit cadence and sprint.",
        "",
        "Values under world-settings.default apply to every world. To change one world, add",
        "world-settings.<world name> with only the keys that differ.",
        "",
        "Knockback presets (legacy-1.7, legacy-1.8, kohi, minehq, badlion, mmc, lunar, velt, hcfr) are built in.",
        "Pick one with legacy-combat.knockback-profile. Under knockback-profiles, a profile named after a preset",
        "overrides only the keys it sets; any other name starts from legacy-1.7. Keys: friction, friction-vertical,",
        "horizontal, vertical, vertical-cap, extra-horizontal, extra-vertical, attacker-slowdown, velocity-clamp,",
        "resistance-mode (none, roll or scale), motion-model (sportbukkit, vanilla-1.7 or none),",
        "ground-prediction-distance (0 = off), ground-prediction-ping-offset, sprint-armed-level, sprint-held-level,",
        "sprint-arm-requires-ground and jump-horizontal (1 = off). Preset numbers come from the",
        "server-config archives curated by Mental (github.com/owengregson/Mental, MIT, (c) 2024 Owen Gregson);",
        "their authenticity can't be verified. A world that names no profile uses hcfr, the numbers HCF Revival's",
        "live server runs; legacy-1.7 is 1.7.10's.",
        "",
        "Apply changes with /revival reload. If the file has a mistake, the reload is refused and the",
        "previous settings stay live; the console says what is wrong. It is also refused while /revival kb",
        "edits are unsaved: save them with /revival kb save, or drop them with /revival reload force.",
        "",
        "The nameplates section places the server-side nameplates a plugin supplies and holds the name mask, which",
        "sends other players to each client under one shared name. Neither does anything until a plugin asks for plates.",
        "",
        "The performance section holds optimisations ported from Leaf. Every switch is off by default, and the",
        "section is only read at startup: restart the server to change it.",
        "",
        "Docs: https://github.com/hcfrevival/RevivalPaper/tree/ver/26.4/docs/revival"
    );

    private static final Logger LOGGER = LogManager.getLogger("RevivalPaper");

    private static @Nullable File configFile;
    private static volatile @Nullable RevivalSettings settings;
    // For /revival status: written by the load, reload and edit paths only, never on a hot path
    private static volatile long loadedAtMillis;
    private static volatile boolean reloaded;
    private static volatile int loadProblems;
    private static volatile long failedReloadAtMillis;
    private static volatile long unsavedKnockbackSinceMillis;

    private RevivalConfig() {
    }

    /** The live settings. Cheap to call on hot paths; hold the result for the length of one action. */
    public static RevivalSettings settings() {
        final RevivalSettings live = settings;
        return live != null ? live : RevivalSettings.DEFAULTS;
    }

    /**
     * Loads revival.yml at startup, creating it if it is missing. A file that cannot be parsed stops the
     * server instead of letting it start with combat settings nobody asked for.
     */
    public static void init(final File file) throws IOException, InvalidConfigurationException {
        configFile = file;
        final Loaded loaded = load(file);
        settings = loaded.settings();
        loaded(loaded, false);
        gg.hcfr.revival.perf.Perf.apply(loaded.settings().performance());
        gg.hcfr.revival.Revival.startApi();
    }

    /** Re-reads revival.yml. When the file cannot be parsed, the live settings stay in place. */
    public static synchronized Reload reload() {
        final File file = configFile;
        if (file == null) {
            LOGGER.warn("revival.yml was never loaded, so there is nothing to reload");
            return new Reload(false, List.of());
        }
        try {
            final Loaded loaded = load(file);
            settings = loaded.settings();
            loaded(loaded, true);
            return new Reload(true, loaded.problems());
        } catch (final InvalidConfigurationException e) {
            // The YAML error names the line and column; a stack trace adds nothing for the person fixing the file
            LOGGER.error("Could not reload {}; the previous settings are still live. {}", file, e.getMessage());
            failedReloadAtMillis = System.currentTimeMillis();
            return new Reload(false, List.of());
        } catch (final IOException e) {
            LOGGER.error("Could not reload {}; the previous settings are still live", file, e);
            failedReloadAtMillis = System.currentTimeMillis();
            return new Reload(false, List.of());
        }
    }

    /** Whether revival.yml now asks for performance settings other than the ones this server started with. */
    public static boolean performanceRestartNeeded() {
        return !settings().performance().equals(gg.hcfr.revival.perf.Perf.applied());
    }

    /**
     * Applies a {@code /revival kb} edit: builds the new snapshot from the live one and swaps it in whole, then
     * saves it when {@code knockback-autosave} is on.
     *
     * @throws IllegalArgumentException when the edit is invalid; nothing changes
     */
    public static synchronized void update(final UnaryOperator<RevivalSettings> edit) throws IOException {
        final RevivalSettings updated = edit.apply(settings());
        settings = updated;
        if (unsavedKnockbackSinceMillis == 0L) {
            unsavedKnockbackSinceMillis = System.currentTimeMillis(); // cleared by a successful save or a reload
        }
        if (updated.knockbackAutosave()) {
            saveKnockback();
        }
    }

    /**
     * Writes the live knockback profiles and each world's profile to revival.yml. A preset is written only while it
     * differs from its built-in values, so preset fixes keep reaching servers that never changed it.
     */
    public static synchronized void saveKnockback() throws IOException {
        final File file = configFile;
        if (file == null) {
            throw new IOException("revival.yml was never loaded");
        }
        final YamlConfiguration yaml = new YamlConfiguration();
        try {
            if (file.exists()) {
                yaml.load(file);
            }
        } catch (final InvalidConfigurationException e) {
            throw new IOException("revival.yml can't be parsed, so it wasn't overwritten: " + e.getMessage(), e);
        }
        writeKnockback(yaml, settings());
        yaml.options().setHeader(HEADER);
        yaml.save(file);
        unsavedKnockbackSinceMillis = 0L;
    }

    static void writeKnockback(final YamlConfiguration yaml, final RevivalSettings live) {
        final ConfigurationSection section = yaml.createSection(KnockbackProfile.PROFILES);
        live.knockbackProfiles().forEach((name, profile) -> {
            if (!profile.equals(KnockbackProfile.PRESETS.get(name))) {
                section.createSection(name, profile.values());
            }
        });
        yaml.set(ConfigReader.worldPath(ConfigReader.DEFAULT_WORLD, LegacyCombatSettings.PATH + "knockback-profile"), live.legacyCombat().knockbackProfileName());
        live.worldLegacyCombat().forEach((world, settings) -> {
            final String path = ConfigReader.worldPath(world, LegacyCombatSettings.PATH + "knockback-profile");
            if (yaml.contains(path, true) || !settings.knockbackProfileName().equals(live.legacyCombat().knockbackProfileName())) {
                yaml.set(path, settings.knockbackProfileName());
            }
        });
    }

    public static void registerCommands() {
        RevivalCommand.registerPermissions();
        MinecraftServer.getServer().server.getCommandMap().register(RevivalCommand.LABEL, "RevivalPaper", new RevivalCommand());
    }

    private static void loaded(final Loaded loaded, final boolean reload) {
        loadedAtMillis = System.currentTimeMillis();
        reloaded = reload;
        loadProblems = loaded.problems().size();
        if (reload && unsavedKnockbackSinceMillis != 0L) {
            LOGGER.warn("The reload dropped unsaved /revival kb edits"); // /revival reload asks first; /reload can't
        }
        unsavedKnockbackSinceMillis = 0L; // the file's profiles are live again
    }

    /** What {@code /revival status} shows about revival.yml. Any thread. */
    public static LoadInfo loadInfo() {
        final File file = configFile;
        return new LoadInfo(file == null ? null : file.getPath(), loadedAtMillis, reloaded, loadProblems, failedReloadAtMillis, unsavedKnockbackSinceMillis);
    }

    static Loaded load(final File file) throws IOException, InvalidConfigurationException {
        final YamlConfiguration yaml = new YamlConfiguration();
        if (file.exists()) {
            yaml.load(file); // a parse error throws before anything is saved, so a broken file is never overwritten
        }
        final ConfigReader reader = new ConfigReader(yaml);
        final RevivalSettings loaded = read(reader);
        for (final String problem : reader.problems()) {
            LOGGER.warn(problem);
        }
        yaml.options().setHeader(HEADER);
        yaml.options().copyDefaults(true);
        yaml.save(file);
        return new Loaded(loaded, reader.problems());
    }

    static RevivalSettings read(final ConfigReader reader) {
        final YamlConfiguration yaml = reader.config();
        final int version = reader.getInt("config-version", CURRENT_VERSION);
        if (version > CURRENT_VERSION) {
            LOGGER.warn("revival.yml has config-version {}, but this build only knows up to {}; newer keys are ignored", version, CURRENT_VERSION);
        } else if (version < CURRENT_VERSION) {
            // Migrations from older versions go here, oldest first
            if (version < 2) {
                // 2: a world that names no knockback profile gets hcfr; in version 1 it got legacy-1.7, which such a
                // file keeps. The performance section and ice-ball are new keys, written with their defaults
                final String profile = ConfigReader.worldPath(ConfigReader.DEFAULT_WORLD, LegacyCombatSettings.PATH + "knockback-profile");
                if (!yaml.isSet(profile)) {
                    reader.set(profile, "legacy-1.7");
                }
            }
            if (version < 3) {
                // 3: weapons defaults to [] (marked stacks are legacy) and legacy-combat.enabled is new. A file that never
                // wrote weapons keeps swords, and a world whose weapons: [] turned legacy combat off keeps it off. A world
                // that lists its own weapons says it is on, so it doesn't inherit a default turned off that way
                final String weapons = ConfigReader.worldPath(ConfigReader.DEFAULT_WORLD, LegacyCombatSettings.PATH + "weapons");
                if (!yaml.isSet(weapons)) {
                    reader.set(weapons, LegacyCombatSettings.OLD_DEFAULT_WEAPONS);
                }
                final ConfigurationSection worlds = yaml.getConfigurationSection(ConfigReader.WORLD_SETTINGS);
                if (worlds != null) {
                    for (final String world : worlds.getKeys(false)) {
                        final String path = ConfigReader.worldPath(world, LegacyCombatSettings.PATH);
                        if (yaml.isList(path + "weapons") && !yaml.isSet(path + "enabled")) {
                            reader.set(path + "enabled", !yaml.getList(path + "weapons").isEmpty());
                        }
                    }
                }
            }
            reader.set("config-version", CURRENT_VERSION);
        }
        if (!yaml.isConfigurationSection(ConfigReader.WORLD_SETTINGS + "." + ConfigReader.DEFAULT_WORLD)) {
            yaml.createSection(ConfigReader.WORLD_SETTINGS + "." + ConfigReader.DEFAULT_WORLD);
        }
        final Map<String, KnockbackProfile> profiles = KnockbackProfile.readAll(reader);
        final Map<String, LegacyCombatSettings> worlds = new HashMap<>();
        for (final String world : yaml.getConfigurationSection(ConfigReader.WORLD_SETTINGS).getKeys(false)) {
            if (!ConfigReader.DEFAULT_WORLD.equals(world)) {
                worlds.put(world, LegacyCombatSettings.read(reader, world, profiles));
            }
        }
        return new RevivalSettings(
            Math.max(version, CURRENT_VERSION),
            LegacyCombatSettings.read(reader, ConfigReader.DEFAULT_WORLD, profiles),
            Map.copyOf(worlds),
            profiles,
            reader.getBoolean("knockback-autosave", false),
            SwordBlockingSettings.read(reader),
            PlayerObfuscatorSettings.read(reader),
            EquipmentSettings.read(reader),
            PerceptionGateSettings.read(reader),
            NameplateSettings.read(reader),
            PerformanceSettings.read(reader)
        );
    }

    /** The outcome of {@link #reload()}: whether the new settings went live, and any values that fell back to defaults. */
    public record Reload(boolean loaded, List<String> problems) {
    }

    /**
     * When revival.yml last went live, for {@code /revival status}. Times are epoch milliseconds, 0 for never.
     *
     * @param path the file, or null before startup loaded it
     * @param loadedAtMillis when the live file was loaded
     * @param reloaded whether that was {@code /revival reload} rather than startup
     * @param problems values that fell back to their defaults in that load
     * @param failedReloadAtMillis the last reload that was refused, leaving the previous settings live
     * @param unsavedKnockbackSinceMillis the first {@code /revival kb} edit not yet written to the file
     */
    public record LoadInfo(@Nullable String path, long loadedAtMillis, boolean reloaded, int problems, long failedReloadAtMillis, long unsavedKnockbackSinceMillis) {
    }

    record Loaded(RevivalSettings settings, List<String> problems) {
    }
}
