package gg.hcfr.revival.command;

import gg.hcfr.revival.config.DamageWindowSettings;
import gg.hcfr.revival.config.EquipmentSettings;
import gg.hcfr.revival.config.FrozenViewSettings;
import gg.hcfr.revival.config.KnockbackProfile;
import gg.hcfr.revival.config.LegacyCombatSettings;
import gg.hcfr.revival.config.LegacyProjectileSettings;
import gg.hcfr.revival.config.PerceptionGateSettings;
import gg.hcfr.revival.config.PlayerObfuscatorSettings;
import gg.hcfr.revival.config.RevivalConfig;
import gg.hcfr.revival.config.RevivalSettings;
import gg.hcfr.revival.config.SwordBlockingSettings;
import gg.hcfr.revival.obfuscator.PerceptionGate;
import gg.hcfr.revival.obfuscator.PlayerObfuscator;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;

/**
 * The text of {@code /revival status}: what RevivalPaper is running with and what it has been doing. Everything here
 * formats values handed to it, so it costs nothing until the command runs and needs no server to test.
 */
final class StatusReport {

    /** The parts of the page, in the order they are shown; {@code /revival status <section>} shows one. */
    enum Section {
        SERVER, COMBAT, OBFUSCATOR, GATE, NAMEPLATES, PERFORMANCE;

        String key() {
            return this.name().toLowerCase(Locale.ROOT);
        }
    }

    static final List<String> SECTION_KEYS = java.util.Arrays.stream(Section.values()).map(Section::key).toList();

    /** One line of the page; a heading starts a section. */
    record Line(String text, boolean heading) {
    }

    /**
     * What the server is doing right now, gathered by the command when it runs.
     *
     * @param build the build string
     * @param uptimeMillis how long the server has been up, which every "since start" counter covers
     * @param nowMillis the current time
     * @param load when revival.yml went live, and whether {@code /revival kb} edits are unsaved
     * @param ownKnockbackPlayers online players with their own knockback profile ({@code /revival kb use ... player})
     * @param knockbackDebugPlayers players with {@code /revival kb debug} on
     * @param loadedWorlds the names of the loaded worlds
     * @param itemObfuscation Paper's item obfuscation level for equipment other players see
     * @param equipmentCompared same-item equipment changes compared byte for byte since start
     * @param equipmentSkipped equipment updates left out since start
     * @param obfuscator the player obfuscator's load
     * @param gate the perception gate's load
     * @param nameplates what the nameplates and the name mask are showing
     */
    record Runtime(String build, long uptimeMillis, long nowMillis, RevivalConfig.LoadInfo load, int ownKnockbackPlayers, int knockbackDebugPlayers,
                   Set<String> loadedWorlds, String itemObfuscation, long equipmentCompared, long equipmentSkipped,
                   PlayerObfuscator.Stats obfuscator, PerceptionGate.Stats gate, gg.hcfr.revival.nameplate.Nameplates.Stats nameplates) {
    }

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss 'UTC'", Locale.ROOT).withZone(ZoneOffset.UTC);
    private static final String SEP = " · ";

    private StatusReport() {
    }

    static List<Line> lines(final RevivalSettings settings, final Runtime runtime, final Collection<Section> sections) {
        final List<Line> lines = new ArrayList<>();
        for (final Section section : Section.values()) {
            if (sections.contains(section)) {
                switch (section) {
                    case SERVER -> server(lines, settings, runtime);
                    case COMBAT -> combat(lines, settings, runtime);
                    case OBFUSCATOR -> obfuscator(lines, settings, runtime);
                    case GATE -> gate(lines, settings.perceptionGate(), runtime.gate());
                    case NAMEPLATES -> nameplates(lines, settings.nameplates(), runtime.nameplates());
                    case PERFORMANCE -> performance(lines, gg.hcfr.revival.perf.Perf.applied().switches(), gg.hcfr.revival.perf.Perf.applied().intervals().changed(), !settings.performance().equals(gg.hcfr.revival.perf.Perf.applied()));
                }
            }
        }
        return lines;
    }

    // Sections ----------------------------------------------------------------------------------------------------

    private static void server(final List<Line> lines, final RevivalSettings settings, final Runtime runtime) {
        lines.add(heading("Server"));
        lines.add(line(runtime.build() + SEP + "up " + duration(runtime.uptimeMillis()) + " (every \"since start\" count covers this)"));
        final RevivalConfig.LoadInfo load = runtime.load();
        final String file = load.path() == null ? "revival.yml" : load.path();
        lines.add(line(file + ": config-version " + settings.configVersion() + SEP
            + (load.loadedAtMillis() == 0L ? "not loaded yet" : (load.reloaded() ? "reloaded " : "loaded at startup ") + ago(load.loadedAtMillis(), runtime.nowMillis()))
            + SEP + plural(load.problems(), "value") + " fell back to defaults"
            + (load.failedReloadAtMillis() > load.loadedAtMillis() ? SEP + "a reload was refused " + ago(load.failedReloadAtMillis(), runtime.nowMillis()) + ", so older settings are live" : "")));
        lines.add(line("Knockback edits: " + knockbackEdits(settings.knockbackAutosave(), load.unsavedKnockbackSinceMillis(), runtime.nowMillis())));
    }

    private static void combat(final List<Line> lines, final RevivalSettings settings, final Runtime runtime) {
        final LegacyCombatSettings combat = settings.legacyCombat();
        lines.add(heading("Legacy combat (world-settings.default)"));
        lines.add(line("Legacy weapons: " + (combat.enabled() ? weapons(combat) : "off, so every hit is 26.x")));
        lines.add(line("Weapon damage: " + weaponDamage(combat.weaponDamage())));
        lines.add(line("Knockback: " + profile(settings, combat.knockbackProfileName())
            + SEP + plural(runtime.ownKnockbackPlayers(), "online player") + " on their own profile"
            + SEP + plural(runtime.knockbackDebugPlayers(), "player") + " with kb debug on"));
        lines.add(line("Damage: strength x" + num(combat.strengthPerLevel()) + "/level, weakness -" + num(combat.weaknessPerLevel()) + "/level, sharpness +"
            + num(combat.sharpnessPerLevel()) + "/level, critical x" + num(combat.criticalMultiplier()) + ", sweep " + onOff(combat.sweepAttack())
            + ", attack sounds " + onOff(combat.attackSounds())
            + ", attacks per tick " + (combat.maxAttacksPerTick() <= 0 ? "unlimited" : Integer.toString(combat.maxAttacksPerTick()))));
        lines.add(line("Defence: 1.7 armor " + onOff(combat.legacyArmor()) + ", 1.7 protection " + onOff(combat.legacyEnchantProtection())
            + (combat.legacyEnchantProtection() ? combat.randomizeProtection() ? " (rolled per hit)" : " (full)" : "")
            + SEP + "cooldown bar " + (combat.hideCooldownIndicator() ? "hidden" : "shown")));
        lines.add(line("Damage windows: " + damageWindows(combat.damageWindows())));
        lines.add(line("Projectiles: " + projectiles(combat.projectiles())));
        lines.add(line("Ender pearls: " + pearlMomentum(combat.keepPearlMomentum())));
        lines.add(line("Sword blocking: " + swordBlocking(settings.swordBlocking())));
        if (settings.worldLegacyCombat().isEmpty()) {
            lines.add(line("World overrides: none"));
        } else {
            for (final Map.Entry<String, LegacyCombatSettings> world : new TreeMap<>(settings.worldLegacyCombat()).entrySet()) {
                final List<String> differences = differences(combat, world.getValue());
                lines.add(line("World " + world.getKey() + (runtime.loadedWorlds().contains(world.getKey()) ? "" : " (not loaded)") + ": "
                    + (differences.isEmpty() ? "same as default" : String.join("; ", differences))));
            }
        }
    }

    private static void obfuscator(final List<Line> lines, final RevivalSettings settings, final Runtime runtime) {
        final PlayerObfuscatorSettings obfuscator = settings.playerObfuscator();
        lines.add(heading("Player obfuscator"));
        if (obfuscator.enabled()) {
            lines.add(line("On" + SEP + "hidden after " + obfuscator.hideDelayTicks() + " ticks out of sight, lead " + obfuscator.leadTicks() + " ticks, camera "
                + num(obfuscator.cameraDistance()) + " blocks, budget " + budget(obfuscator.blockChecksPerTick()) + " lookups per player per tick"));
            final PlayerObfuscator.Stats stats = runtime.obfuscator();
            lines.add(line("Last tick: " + plural(stats.tested(), "sneaking or invisible player") + " checked, " + plural(stats.tests(), "line-of-sight test")
                + ", " + plural(stats.lookups(), "block lookup")));
            lines.add(line("Now: " + plural(stats.withheldPlayers(), "player") + " withheld from " + plural(stats.withheldPairs(), "viewer pair")
                + SEP + "budget ran out in " + plural(stats.budgetRunouts(), "player tick") + " since start"));
        } else {
            lines.add(line("Off"));
        }
        final EquipmentSettings equipment = settings.equipment();
        lines.add(line("Quiet equipment updates: " + (!equipment.skipIdenticalObfuscatedUpdates() ? "off"
            : "on" + (runtime.itemObfuscation().equalsIgnoreCase("ALL") ? "" : ", but idle: it needs Paper's item obfuscation level ALL, and it is " + runtime.itemObfuscation())
            + SEP + plural(runtime.equipmentSkipped(), "update") + " left out of " + plural(runtime.equipmentCompared(), "same-item change") + " compared since start")));
    }

    private static void gate(final List<Line> lines, final PerceptionGateSettings gate, final PerceptionGate.Stats stats) {
        lines.add(heading("Perception gate"));
        if (!gate.enabled()) {
            lines.add(line("Off, so every event, entity and value is sent as before"));
            return;
        }
        final boolean facing = gate.viewAngle() > 0.0 && gate.viewAngle() < 360.0;
        lines.add(line("On" + SEP + "seen within " + num(gate.nearRadius()) + " blocks, " + (facing ? "past that only inside a " + num(gate.viewAngle()) + " degree view" : "no facing rule")
            + ", events sent up to " + (gate.maxEventDistance() > 0.0 ? num(gate.maxEventDistance()) + " blocks" : "any distance")
            + ", unseen sounds " + (gate.blurUnseenSounds() ? "blurred up to " + num(gate.soundBlurRadius()) + " blocks" : "dropped")
            + ", unseen splashes " + (gate.unseenSplashSound() ? "blurred glass sound only" : "silent")
            + ", budget " + budget(gate.blockChecksPerTick()) + " lookups per world thread per tick"));
        lines.add(line("Gated events: totem pops " + onOff(gate.totemPop()) + ", eating and drinking sounds " + onOff(gate.consumeSounds())
            + ", thrown potions " + onOff(gate.thrownPotions()) + ", pickups " + (gate.droppedItemsEnabled() ? "of " + ids(gate.droppedItems()) : "off")));
        lines.add(line("Since start: " + plural(stats.totemPops(), "totem pop") + ", " + plural(stats.sounds(), "sound") + ", " + plural(stats.splashes(), "splash", "splashes")
            + ", " + plural(stats.pickups(), "pickup") + SEP + plural(stats.decisions(), "viewer decision") + ", " + percent(stats.hidden(), stats.decisions()) + " got the hidden version"));
        lines.add(line("Last tick: " + plural(stats.tests(), "line-of-sight test") + ", " + plural(stats.lookups(), "block lookup") + " (entities and frozen view included)"
            + SEP + "budget ran out " + plural(stats.budgetRunouts(), "time") + " since start"));
        final boolean entities = gate.entityThrownPotions() || gate.entityDroppedItems();
        lines.add(line("Gated entities: " + (!entities ? "off"
            : "thrown potions " + onOff(gate.entityThrownPotions()) + " (thrower hidden " + onOff(gate.entityHideUnseenThrower()) + "), dropped items " + onOff(gate.entityDroppedItems())
            + ", cap " + budget(gate.entityBlockChecksPerTick()) + SEP + plural(stats.gatedEntities(), "entity", "entities") + " tracked, last tick " + plural(stats.entityTests(), "test")
            + ", " + plural(stats.entityLookups(), "lookup") + SEP + "cap ran out " + plural(stats.entityRunouts(), "time"))));
        final FrozenViewSettings view = gate.frozenView();
        lines.add(line("Frozen view: " + (!view.enabled() ? "off"
            : "on" + SEP + "hand items " + ids(view.handItems()) + ", on removal " + ids(view.handItemsOnRemoval()) + ", effect particles " + onOff(view.effectParticles())
            + ", up to " + num(view.maxDistance()) + " blocks, cap " + budget(view.blockChecksPerTick())
            + SEP + plural(stats.frozenPairs(), "frozen pair") + ", last tick " + plural(stats.frozenTests(), "retest") + ", " + plural(stats.frozenLookups(), "lookup")
            + SEP + "cap ran out " + plural(stats.frozenRunouts(), "time"))));
    }

    private static void nameplates(final List<Line> lines, final gg.hcfr.revival.config.NameplateSettings settings, final gg.hcfr.revival.nameplate.Nameplates.Stats stats) {
        lines.add(heading("Nameplates"));
        if (!stats.provider()) {
            lines.add(line("Off: no plugin has set a nameplate provider, so names are vanilla"
                + (settings.maskNames() ? " and the name mask, which is on in revival.yml, is idle" : "")));
            return;
        }
        lines.add(line("On" + SEP + plural(stats.plates(), "plate") + " shown across " + plural(stats.pairs(), "viewer and player pair")
            + SEP + "first line " + num(settings.height()) + " blocks above the head, " + num(settings.lineGap()) + " between lines"));
        lines.add(line("Name mask: " + (stats.masking()
            ? "on, other players are sent as \"" + settings.maskName() + "\"" + SEP + plural(stats.revealed(), "invisible ally", "invisible allies") + " sent under their own name"
            : "off, players are sent under their own names")
            + SEP + plural(stats.anonymous(), "pair") + " sent with no name or skin"));
    }

    // Pieces ------------------------------------------------------------------------------------------------------

    static String knockbackEdits(final boolean autosave, final long unsavedSinceMillis, final long nowMillis) {
        if (unsavedSinceMillis != 0L) {
            return "UNSAVED since " + ago(unsavedSinceMillis, nowMillis) + (autosave ? " (autosave failed; see the console)" : "")
                + "; '/revival kb save' keeps them, '/revival reload force' or a restart drops them";
        }
        return autosave ? "saved (autosave on)" : "none unsaved (autosave off)";
    }

    /** The profile's name and whether it is a preset as built in, an edited preset, or custom. */
    static String profile(final RevivalSettings settings, final String name) {
        final KnockbackProfile profile = settings.knockbackProfile(name);
        final KnockbackProfile preset = KnockbackProfile.PRESETS.get(name);
        final String kind = preset == null ? "custom" : preset.equals(profile) ? "preset" : "preset, edited";
        return name + " (" + kind + (profile == null ? "" : ", " + profile.values().get("motion-model") + " motion") + ")";
    }

    private static String weapons(final LegacyCombatSettings combat) {
        final List<String> all = new ArrayList<>();
        for (final TagKey<Item> tag : combat.weaponTags()) {
            all.add("#" + tag.location());
        }
        combat.weaponItems().stream().map(Identifier::toString).sorted().forEach(all::add);
        if (!combat.weaponMarker().isEmpty()) {
            all.add("stacks marked custom_data " + combat.weaponMarker());
        }
        return all.isEmpty() ? "none, so every hit is 26.x" : String.join(", ", all);
    }

    /** Every weapon's damage, weakest first; a value that differs from 1.7.10 shows the 1.7.10 one after it. */
    static String weaponDamage(final Map<Identifier, Float> damage) {
        if (damage.isEmpty()) {
            return "none";
        }
        final List<Map.Entry<Identifier, Float>> entries = new ArrayList<>(damage.entrySet());
        entries.sort(Comparator.<Map.Entry<Identifier, Float>>comparingDouble(e -> e.getValue().doubleValue()).thenComparing(e -> e.getKey().toString()));
        final List<String> parts = new ArrayList<>(entries.size());
        for (final Map.Entry<Identifier, Float> entry : entries) {
            final Identifier id = entry.getKey();
            final double value = Double.parseDouble(Float.toString(entry.getValue())); // 8.5f prints as 8.5, not 8.5000001
            final Double original = Identifier.DEFAULT_NAMESPACE.equals(id.getNamespace()) ? LegacyCombatSettings.DEFAULT_WEAPON_DAMAGE.get(id.getPath()) : null;
            final String name = Identifier.DEFAULT_NAMESPACE.equals(id.getNamespace()) ? id.getPath() : id.toString();
            parts.add(name + " " + num(value) + (original == null ? " (not 1.7.10)" : original.floatValue() != entry.getValue() ? " (1.7.10: " + num(original) + ")" : ""));
        }
        return String.join(", ", parts);
    }

    static String damageWindows(final DamageWindowSettings windows) {
        if (!windows.enabled()) {
            return "off, one shared window as in 26.x";
        }
        return "on (projectile " + ticks(windows.projectileTicks()) + ", mob " + ticks(windows.mobTicks()) + ", other " + ticks(windows.otherTicks())
            + "; melee projectiles " + ids(windows.meleeProjectiles()) + "; environment velocity " + windows.environmentVelocity().name().toLowerCase(Locale.ROOT) + ")";
    }

    static String projectiles(final LegacyProjectileSettings projectiles) {
        if (!projectiles.enabled()) {
            return "off, every projectile is 26.x";
        }
        final List<String> kinds = new ArrayList<>(5);
        if (projectiles.arrows()) {
            kinds.add("arrows from " + ids(projectiles.arrowLaunchers()));
        }
        if (projectiles.snowballs()) {
            kinds.add("snowballs");
        }
        if (projectiles.iceBalls()) {
            kinds.add("ice balls");
        }
        if (projectiles.eggs()) {
            kinds.add("eggs");
        }
        if (projectiles.rods()) {
            kinds.add("rods");
        }
        return (kinds.isEmpty() ? "on, but no projectile kind is" : String.join(", ", kinds))
            + SEP + "knock from " + (projectiles.knockbackFromShooter() ? "shooter" : "flight") + ", profile " + projectiles.knockbackProfile()
            + (projectiles.playerShootersOnly() ? ", player shooters only" : "") + (projectiles.playerVictimsOnly() ? ", player victims only" : "")
            + ", 0-damage hits " + onOff(projectiles.zeroDamageHits());
    }

    static String pearlMomentum(final boolean keep) {
        return keep ? "momentum kept, as before 26.3" : "momentum reset, as in 26.4";
    }

    static String swordBlocking(final SwordBlockingSettings blocking) {
        if (!blocking.enabled()) {
            return "off";
        }
        return "on" + SEP + "blocked hit (damage + " + num(blocking.damageOffset()) + ") x " + num(blocking.damageFactor()) + ", speed x" + num(blocking.useSpeedMultiplier())
            + ", client decoration " + onOff(blocking.clientDecoration()) + ", re-arms sprint " + onOff(blocking.rearmSprintOnBlock());
    }

    /** What a world's {@code legacy-combat} changes from the default section, by key. */
    static List<String> differences(final LegacyCombatSettings base, final LegacyCombatSettings world) {
        final List<String> out = new ArrayList<>();
        if (base.enabled() != world.enabled() || !base.weaponMarker().equals(world.weaponMarker())
            || !base.weaponItems().equals(world.weaponItems()) || !base.weaponTags().equals(world.weaponTags())) {
            out.add("weapons " + (world.enabled() ? weapons(world) : "off"));
        }
        if (!base.weaponDamage().equals(world.weaponDamage())) {
            final Map<Identifier, Float> changed = new java.util.HashMap<>();
            world.weaponDamage().forEach((id, value) -> {
                if (!value.equals(base.weaponDamage().get(id))) {
                    changed.put(id, value);
                }
            });
            out.add("weapon damage " + (changed.isEmpty() ? "has fewer entries" : weaponDamage(changed)));
        }
        if (!base.knockbackProfileName().equals(world.knockbackProfileName())) {
            out.add("knockback " + world.knockbackProfileName());
        }
        differs(out, "strength x", base.strengthPerLevel(), world.strengthPerLevel());
        differs(out, "weakness -", base.weaknessPerLevel(), world.weaknessPerLevel());
        differs(out, "sharpness +", base.sharpnessPerLevel(), world.sharpnessPerLevel());
        differs(out, "critical x", base.criticalMultiplier(), world.criticalMultiplier());
        if (base.sweepAttack() != world.sweepAttack()) {
            out.add("sweep " + onOff(world.sweepAttack()));
        }
        if (base.attackSounds() != world.attackSounds()) {
            out.add("attack sounds " + onOff(world.attackSounds()));
        }
        if (base.legacyArmor() != world.legacyArmor()) {
            out.add("1.7 armor " + onOff(world.legacyArmor()));
        }
        if (base.legacyEnchantProtection() != world.legacyEnchantProtection() || base.randomizeProtection() != world.randomizeProtection()) {
            out.add("1.7 protection " + onOff(world.legacyEnchantProtection()) + (world.randomizeProtection() ? " (rolled)" : " (full)"));
        }
        if (base.hideCooldownIndicator() != world.hideCooldownIndicator()) {
            out.add("cooldown bar " + (world.hideCooldownIndicator() ? "hidden" : "shown"));
        }
        if (base.maxAttacksPerTick() != world.maxAttacksPerTick()) {
            out.add("attacks per tick " + (world.maxAttacksPerTick() <= 0 ? "unlimited" : Integer.toString(world.maxAttacksPerTick())));
        }
        if (!base.damageWindows().equals(world.damageWindows())) {
            out.add("damage windows " + damageWindows(world.damageWindows()));
        }
        if (!base.projectiles().equals(world.projectiles())) {
            out.add("projectiles " + projectiles(world.projectiles()));
        }
        if (base.keepPearlMomentum() != world.keepPearlMomentum()) {
            out.add("ender pearls " + pearlMomentum(world.keepPearlMomentum()));
        }
        return out;
    }

    private static void differs(final List<String> out, final String label, final double base, final double world) {
        if (Double.compare(base, world) != 0) {
            out.add(label + num(world));
        }
    }

    /** The switches and intervals the server started with, and whether revival.yml has since been changed to something else. */
    static void performance(final List<Line> lines, final Map<String, Boolean> running, final Map<String, Object> intervals, final boolean fileDiffers) {
        lines.add(heading("Performance"));
        final List<String> on = new ArrayList<>();
        final List<String> off = new ArrayList<>();
        running.forEach((key, enabled) -> (enabled ? on : off).add(key));
        lines.add(line("On: " + (on.isEmpty() ? "none" : String.join(", ", on))));
        lines.add(line("Off: " + (off.isEmpty() ? "none" : String.join(", ", off))));
        final List<String> changed = new ArrayList<>();
        intervals.forEach((key, value) -> changed.add(key + " " + value));
        lines.add(line("Intervals and limits: " + (changed.isEmpty() ? "vanilla's" : String.join(", ", changed))));
        if (fileDiffers) {
            lines.add(line("revival.yml now differs from this. The section is only read at startup, so restart to apply it."));
        }
    }

    // Formatting --------------------------------------------------------------------------------------------------

    private static Line heading(final String text) {
        return new Line(text, true);
    }

    private static Line line(final String text) {
        return new Line(text, false);
    }

    private static String ticks(final int ticks) {
        return ticks == DamageWindowSettings.INHERIT ? "entity's own" : ticks + " ticks";
    }

    private static String budget(final int lookups) {
        return lookups <= 0 ? "unlimited" : Integer.toString(lookups);
    }

    private static String onOff(final boolean on) {
        return on ? "on" : "off";
    }

    /** Ids without the {@code minecraft:} namespace, sorted. */
    static String ids(final Set<Identifier> ids) {
        if (ids.isEmpty()) {
            return "none";
        }
        return String.join(", ", ids.stream().map(id -> Identifier.DEFAULT_NAMESPACE.equals(id.getNamespace()) ? id.getPath() : id.toString()).sorted().toList());
    }

    /** A number without a trailing {@code .0}. */
    static String num(final double value) {
        return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
    }

    static String plural(final long count, final String noun) {
        return plural(count, noun, noun + "s");
    }

    static String plural(final long count, final String noun, final String nouns) {
        return count + " " + (count == 1 ? noun : nouns);
    }

    static String percent(final long part, final long whole) {
        return whole <= 0 ? "0%" : Math.round(part * 100.0 / whole) + "%";
    }

    /** "5m ago (2026-12-03 05:17:25 UTC)". */
    static String ago(final long thenMillis, final long nowMillis) {
        return duration(Math.max(0L, nowMillis - thenMillis)) + " ago (" + TIME.format(Instant.ofEpochMilli(thenMillis)) + ")";
    }

    /** The two largest units: "45s", "12m 5s", "3h 2m", "2d 4h". */
    static String duration(final long millis) {
        final long seconds = millis / 1000L;
        if (seconds < 60L) {
            return seconds + "s";
        }
        final long minutes = seconds / 60L;
        if (minutes < 60L) {
            return minutes + "m " + seconds % 60L + "s";
        }
        final long hours = minutes / 60L;
        if (hours < 24L) {
            return hours + "h " + minutes % 60L + "m";
        }
        return hours / 24L + "d " + hours % 24L + "h";
    }
}
