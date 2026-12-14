package gg.hcfr.revival.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import gg.hcfr.revival.RevivalTest;
import gg.hcfr.revival.config.KnockbackProfile;
import gg.hcfr.revival.config.RevivalConfig;
import gg.hcfr.revival.config.RevivalSettings;
import gg.hcfr.revival.obfuscator.PerceptionGate;
import gg.hcfr.revival.obfuscator.PlayerObfuscator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** {@code /revival status}: the page's text from settings and counters. */
@RevivalTest
class StatusReportTest {

    private static final long NOW = 1_796_000_000_000L;
    private static final PlayerObfuscator.Stats NO_OBFUSCATOR = new PlayerObfuscator.Stats(0, 0, 0, 0, 0, 0L);
    private static final gg.hcfr.revival.nameplate.Nameplates.Stats NO_PLATES = new gg.hcfr.revival.nameplate.Nameplates.Stats(false, false, 0, 0, 0, 0);
    private static final PerceptionGate.Stats NO_GATE = new PerceptionGate.Stats(0, 0, 0L, 0L, 0L, 0L, 0L, 0L, 0L, 0, 0, 0, 0L, 0, 0, 0, 0L);

    @TempDir
    Path dir;

    /** Loads the YAML the way the server does, through revival.yml. */
    private RevivalSettings read(final String yaml) throws Exception {
        final Path file = this.dir.resolve("revival.yml");
        Files.writeString(file, yaml);
        RevivalConfig.init(file.toFile());
        final RevivalSettings settings = RevivalConfig.settings();
        RevivalConfig.init(this.dir.resolve("defaults.yml").toFile()); // other tests read the live settings
        return settings;
    }

    private static StatusReport.Runtime runtime(final PlayerObfuscator.Stats obfuscator, final PerceptionGate.Stats gate) {
        return new StatusReport.Runtime("RevivalPaper 26.2-test", 3_720_000L, NOW, new RevivalConfig.LoadInfo("revival.yml", NOW - 60_000L, true, 0, 0L, 0L),
            2, 1, Set.of("world", "arena"), "ALL", 10L, 7L, obfuscator, gate, NO_PLATES);
    }

    private static List<String> texts(final RevivalSettings settings, final StatusReport.Runtime runtime, final Set<StatusReport.Section> sections) {
        return StatusReport.lines(settings, runtime, sections).stream().map(StatusReport.Line::text).toList();
    }

    private static List<String> page(final RevivalSettings settings, final StatusReport.Runtime runtime) {
        return texts(settings, runtime, EnumSet.allOf(StatusReport.Section.class));
    }

    private static String find(final List<String> lines, final String prefix) {
        return lines.stream().filter(line -> line.startsWith(prefix)).findFirst().orElseThrow(() -> new AssertionError("no line starts with " + prefix + " in " + lines));
    }

    @Test
    void everySectionInOrder() {
        final List<String> headings = StatusReport.lines(RevivalSettings.DEFAULTS, runtime(NO_OBFUSCATOR, NO_GATE), EnumSet.allOf(StatusReport.Section.class)).stream()
            .filter(StatusReport.Line::heading).map(StatusReport.Line::text).toList();
        assertEquals(List.of("Server", "Legacy combat (world-settings.default)", "Player obfuscator", "Perception gate", "Nameplates", "Performance"), headings);
    }

    @Test
    void oneSectionOnly() {
        final List<StatusReport.Line> lines = StatusReport.lines(RevivalSettings.DEFAULTS, runtime(NO_OBFUSCATOR, NO_GATE), EnumSet.of(StatusReport.Section.GATE));
        assertEquals("Perception gate", lines.getFirst().text());
        assertEquals(1, lines.stream().filter(StatusReport.Line::heading).count());
        assertEquals(List.of("server", "combat", "obfuscator", "gate", "nameplates", "performance"), StatusReport.SECTION_KEYS);
    }

    @Test
    void performanceShowsWhatIsRunningAndWhenTheFileDiffers() {
        final Map<String, Boolean> running = new java.util.LinkedHashMap<>();
        running.put("async-mob-spawning", true);
        running.put("optimize-mob-spawning", false);
        running.put("optimize-mob-despawn", true);
        final List<StatusReport.Line> same = new java.util.ArrayList<>();
        StatusReport.performance(same, running, Map.of(), false);
        assertEquals(List.of("Performance", "On: async-mob-spawning, optimize-mob-despawn", "Off: optimize-mob-spawning", "Intervals and limits: vanilla's"),
            same.stream().map(StatusReport.Line::text).toList());
        final List<StatusReport.Line> changed = new java.util.ArrayList<>();
        StatusReport.performance(changed, Map.of("optimize-mob-spawning", false), Map.of("reduced-intervals.check-stuck-in-wall", 10), true);
        assertEquals("On: none", changed.get(1).text());
        assertEquals("Intervals and limits: reduced-intervals.check-stuck-in-wall 10", changed.get(3).text());
        assertTrue(changed.getLast().text().contains("restart"), changed.getLast().text());
    }

    @Test
    void defaultsReadAs1710() {
        final List<String> lines = page(RevivalSettings.DEFAULTS, runtime(NO_OBFUSCATOR, NO_GATE));
        assertEquals("Weapon damage: golden_sword 5, wooden_sword 5, copper_sword 6, stone_sword 6, iron_sword 7, diamond_sword 8, netherite_sword 9", find(lines, "Weapon damage:"));
        assertEquals("Legacy weapons: stacks marked custom_data revival_legacy", find(lines, "Legacy weapons:"));
        assertTrue(find(lines, "Knockback: ").startsWith("Knockback: hcfr (preset, none motion) · 2 online players on their own profile · 1 player with kb debug on"));
        assertEquals("Damage windows: off, one shared window as in 26.x", find(lines, "Damage windows:"));
        assertTrue(find(lines, "Sword blocking:").startsWith("Sword blocking: on"));
        assertEquals("World overrides: none", find(lines, "World overrides:"));
        assertEquals("Off", lines.get(lines.indexOf("Player obfuscator") + 1));
        assertEquals("Off, so every event, entity and value is sent as before", lines.get(lines.indexOf("Perception gate") + 1));
        assertEquals("Quiet equipment updates: on · 7 updates left out of 10 same-item changes compared since start", find(lines, "Quiet equipment updates:"));
    }

    @Test
    void serverSection() {
        final List<String> lines = page(RevivalSettings.DEFAULTS, runtime(NO_OBFUSCATOR, NO_GATE));
        assertEquals("RevivalPaper 26.2-test · up 1h 2m (every \"since start\" count covers this)", lines.get(1));
        assertTrue(lines.get(2).startsWith("revival.yml: config-version " + gg.hcfr.revival.config.RevivalConfig.CURRENT_VERSION + " · reloaded 1m 0s ago ("), lines.get(2));
        assertTrue(lines.get(2).endsWith(" · 0 values fell back to defaults"), lines.get(2));
        assertEquals("Knockback edits: none unsaved (autosave off)", find(lines, "Knockback edits:"));
    }

    @Test
    void unsavedKnockbackEditsAndRefusedReloadsStandOut() {
        assertTrue(StatusReport.knockbackEdits(false, NOW - 120_000L, NOW).startsWith("UNSAVED since 2m 0s ago ("));
        assertTrue(StatusReport.knockbackEdits(true, NOW - 1_000L, NOW).contains("autosave failed"));
        assertEquals("saved (autosave on)", StatusReport.knockbackEdits(true, 0L, NOW));

        final StatusReport.Runtime refused = new StatusReport.Runtime("b", 0L, NOW, new RevivalConfig.LoadInfo(null, NOW - 60_000L, false, 2, NOW - 1_000L, 0L),
            0, 0, Set.of(), "ALL", 0L, 0L, NO_OBFUSCATOR, NO_GATE, NO_PLATES);
        final String config = texts(RevivalSettings.DEFAULTS, refused, EnumSet.of(StatusReport.Section.SERVER)).get(2);
        assertTrue(config.contains("loaded at startup 1m 0s ago"), config);
        assertTrue(config.contains("2 values fell back to defaults"), config);
        assertTrue(config.contains("a reload was refused 1s ago"), config);
    }

    @Test
    void changedWeaponDamageShowsThe1710Value() throws Exception {
        final RevivalSettings settings = read("""
            world-settings:
              default:
                legacy-combat:
                  weapon-damage:
                    netherite_sword: 8.5
                    minecraft:mace: 7
            """);
        assertEquals("Weapon damage: golden_sword 5, wooden_sword 5, copper_sword 6, stone_sword 6, iron_sword 7, mace 7 (not 1.7.10), diamond_sword 8, netherite_sword 8.5 (1.7.10: 9)",
            find(page(settings, runtime(NO_OBFUSCATOR, NO_GATE)), "Weapon damage:"));
    }

    @Test
    void worldOverridesListOnlyWhatDiffers() throws Exception {
        final RevivalSettings settings = read("""
            world-settings:
              arena:
                legacy-combat:
                  knockback-profile: kohi
                  weapon-damage:
                    netherite_sword: 8.5
              nether:
                legacy-combat:
                  sweep-attack: false
            """);
        final List<String> lines = page(settings, runtime(NO_OBFUSCATOR, NO_GATE));
        assertEquals("World arena: weapon damage netherite_sword 8.5 (1.7.10: 9); knockback kohi", find(lines, "World arena"));
        assertEquals("World nether (not loaded): same as default", find(lines, "World nether"));
        assertFalse(lines.contains("World overrides: none"));
    }

    @Test
    void attackSounds() throws Exception {
        final List<String> lines = page(read("""
            world-settings:
              arena:
                legacy-combat:
                  attack-sounds: true
            """), runtime(NO_OBFUSCATOR, NO_GATE));
        assertTrue(find(lines, "Damage:").contains("attack sounds off"));
        assertEquals("World arena: attack sounds on", find(lines, "World arena"));
    }

    @Test
    void pearlMomentum() throws Exception {
        final List<String> lines = page(read("""
            world-settings:
              arena:
                legacy-combat:
                  ender-pearl:
                    keep-momentum: true
            """), runtime(NO_OBFUSCATOR, NO_GATE));
        assertEquals("Ender pearls: momentum reset, as in 26.4", find(lines, "Ender pearls:"));
        assertEquals("World arena: ender pearls momentum kept, as before 26.3", find(lines, "World arena"));
    }

    @Test
    void knockbackProfileKind() throws Exception {
        assertEquals("kohi (preset, " + KnockbackProfile.PRESETS.get("kohi").values().get("motion-model") + " motion)", StatusReport.profile(RevivalSettings.DEFAULTS, "kohi"));
        final RevivalSettings vanilla = RevivalSettings.DEFAULTS.withProfile("legacy-1.7", KnockbackProfile.LEGACY_1_7.with("motion-model", "vanilla-1.7"));
        assertEquals("legacy-1.7 (preset, edited, vanilla-1.7 motion)", StatusReport.profile(vanilla, "legacy-1.7"), "options read as their revival.yml names");
        final RevivalSettings edited = RevivalSettings.DEFAULTS.withProfile("kohi", KnockbackProfile.PRESETS.get("kohi").with("horizontal", "0.1"));
        assertTrue(StatusReport.profile(edited, "kohi").startsWith("kohi (preset, edited, "));
        final RevivalSettings custom = RevivalSettings.DEFAULTS.withProfile("mine", KnockbackProfile.LEGACY_1_7);
        assertTrue(StatusReport.profile(custom, "mine").startsWith("mine (custom, "));
    }

    @Test
    void obfuscatorAndGateCounters() throws Exception {
        final RevivalSettings settings = read("""
            player-obfuscator:
              enabled: true
            perception-gate:
              enabled: true
              frozen-view:
                enabled: true
            """);
        final PlayerObfuscator.Stats obfuscator = new PlayerObfuscator.Stats(3, 12, 900, 1, 2, 4L);
        final PerceptionGate.Stats gate = new PerceptionGate.Stats(20, 3000, 1L, 1L, 2L, 0L, 1L, 4L, 1L, 5, 6, 70, 0L, 2, 3, 40, 0L);
        final List<String> lines = page(settings, runtime(obfuscator, gate));
        assertEquals("Last tick: 3 sneaking or invisible players checked, 12 line-of-sight tests, 900 block lookups", find(lines, "Last tick: 3 sneaking"));
        assertEquals("Now: 1 player withheld from 2 viewer pairs · budget ran out in 4 player ticks since start", find(lines, "Now:"));
        assertTrue(find(lines, "On · seen within").startsWith("On · seen within 8 blocks, past that only inside a 120 degree view, events sent up to 32 blocks, unseen sounds blurred up to 6 blocks, unseen splashes blurred glass sound only"),
            find(lines, "On · seen within"));
        assertEquals("Since start: 1 totem pop, 2 sounds, 0 splashes, 1 pickup · 4 viewer decisions, 25% got the hidden version", find(lines, "Since start:"));
        assertEquals("Last tick: 20 line-of-sight tests, 3000 block lookups (entities and frozen view included) · budget ran out 1 time since start", find(lines, "Last tick: 20"));
        assertTrue(find(lines, "Gated entities:").endsWith("5 entities tracked, last tick 6 tests, 70 lookups · cap ran out 0 times"));
        assertTrue(find(lines, "Frozen view:").endsWith("2 frozen pairs, last tick 3 retests, 40 lookups · cap ran out 0 times"));
    }

    @Test
    void nameplatesSayWhoDrawsNamesAndWhatTheMaskHides() {
        final StatusReport.Runtime idle = new StatusReport.Runtime("b", 0L, NOW, new RevivalConfig.LoadInfo(null, NOW, false, 0, 0L, 0L),
            0, 0, Set.of(), "ALL", 0L, 0L, NO_OBFUSCATOR, NO_GATE, NO_PLATES);
        assertEquals(List.of("Nameplates", "Off: no plugin has set a nameplate provider, so names are vanilla"),
            texts(RevivalSettings.DEFAULTS, idle, EnumSet.of(StatusReport.Section.NAMEPLATES)));
        final StatusReport.Runtime masking = new StatusReport.Runtime("b", 0L, NOW, new RevivalConfig.LoadInfo(null, NOW, false, 0, 0L, 0L),
            0, 0, Set.of(), "ALL", 0L, 0L, NO_OBFUSCATOR, NO_GATE, new gg.hcfr.revival.nameplate.Nameplates.Stats(true, true, 12, 9, 1, 2));
        final List<String> lines = texts(RevivalSettings.DEFAULTS, masking, EnumSet.of(StatusReport.Section.NAMEPLATES));
        assertEquals("On · 9 plates shown across 12 viewer and player pairs · first line 0.275 blocks above the head, 0.05 between lines", lines.get(1));
        assertTrue(lines.get(2).endsWith("1 invisible ally sent under their own name · 2 pairs sent with no name or skin"), lines.get(2));
    }

    @Test
    void quietEquipmentSaysWhenPaperObfuscationKeepsItIdle() {
        final StatusReport.Runtime runtime = new StatusReport.Runtime("b", 0L, NOW, new RevivalConfig.LoadInfo(null, NOW, false, 0, 0L, 0L),
            0, 0, Set.of(), "NONE", 0L, 0L, NO_OBFUSCATOR, NO_GATE, NO_PLATES);
        assertTrue(find(texts(RevivalSettings.DEFAULTS, runtime, EnumSet.of(StatusReport.Section.OBFUSCATOR)), "Quiet equipment updates:")
            .contains("idle: it needs Paper's item obfuscation level ALL, and it is NONE"));
    }

    @Test
    void formatting() {
        assertEquals("45s", StatusReport.duration(45_000L));
        assertEquals("12m 5s", StatusReport.duration(725_000L));
        assertEquals("3h 2m", StatusReport.duration(10_920_000L));
        assertEquals("2d 4h", StatusReport.duration(187_200_000L));
        assertEquals("8", StatusReport.num(8.0));
        assertEquals("0.05", StatusReport.num(0.05));
        assertEquals("1 entity", StatusReport.plural(1, "entity", "entities"));
        assertEquals("0%", StatusReport.percent(0, 0));
        assertEquals("33%", StatusReport.percent(1, 3));
    }
}
