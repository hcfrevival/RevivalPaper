package gg.hcfr.revival.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import gg.hcfr.revival.RevivalTest;
import java.util.List;
import java.util.Set;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

@RevivalTest
class LegacyCombatSettingsTest {

    private static ConfigReader reader(final String yaml) throws InvalidConfigurationException {
        final YamlConfiguration config = new YamlConfiguration();
        config.loadFromString(yaml);
        return new ConfigReader(config);
    }

    @Test
    void defaultsMarkStacksAndAreWrittenBack() throws InvalidConfigurationException {
        final ConfigReader reader = reader("");
        final RevivalSettings settings = RevivalConfig.read(reader);

        assertTrue(settings.legacyCombat().enabled());
        assertEquals(LegacyCombatSettings.DEFAULT_WEAPON_MARKER, settings.legacyCombat().weaponMarker());
        assertTrue(settings.legacyCombat().weaponTags().isEmpty());
        assertTrue(settings.legacyCombat().weaponItems().isEmpty());
        assertEquals(8.0F, settings.legacyCombat().weaponDamage().get(Identifier.withDefaultNamespace("diamond_sword")));
        reader.config().options().copyDefaults(true);
        final YamlConfiguration saved = new YamlConfiguration();
        saved.loadFromString(reader.config().saveToString());
        assertEquals(List.of(), saved.getStringList("world-settings.default.legacy-combat.weapons"));
        assertTrue(saved.isList("world-settings.default.legacy-combat.weapons"));
        assertTrue(saved.getBoolean("world-settings.default.legacy-combat.enabled"));
        assertEquals("revival_legacy", saved.getString("world-settings.default.legacy-combat.weapon-marker"));
        assertEquals(9.0, saved.getDouble("world-settings.default.legacy-combat.weapon-damage.netherite_sword"));
        assertEquals(1.25, saved.getDouble("world-settings.default.legacy-combat.sharpness-per-level"));
        assertTrue(reader.problems().isEmpty());
    }

    @Test
    void environmentVelocityDefaultsToLegacyAndRejectsTypos() throws InvalidConfigurationException {
        assertEquals(DamageWindowSettings.EnvironmentVelocity.LEGACY, RevivalConfig.read(reader("")).legacyCombat().damageWindows().environmentVelocity());

        final ConfigReader reader = reader("""
            world-settings:
              default:
                legacy-combat:
                  damage-windows:
                    environment-velocity: never
              arena:
                legacy-combat:
                  damage-windows:
                    environment-velocity: sometimes
            """);
        final RevivalSettings settings = RevivalConfig.read(reader);
        assertEquals(DamageWindowSettings.EnvironmentVelocity.NEVER, settings.legacyCombat().damageWindows().environmentVelocity());
        assertEquals(DamageWindowSettings.EnvironmentVelocity.LEGACY, settings.legacyCombat("arena").damageWindows().environmentVelocity());
        assertEquals(1, reader.problems().size());
    }

    @Test
    void worldOverridesSingleKeysAndInheritsTheRest() throws InvalidConfigurationException {
        final RevivalSettings settings = RevivalConfig.read(reader("""
            world-settings:
              default:
                legacy-combat:
                  sharpness-per-level: 1.0
              arena:
                legacy-combat:
                  weapons: [minecraft:diamond_sword, minecraft:mace]
                  weapon-damage:
                    diamond_sword: 10
                    minecraft:mace: 6.5
            """));

        final LegacyCombatSettings arena = settings.legacyCombat("arena");
        assertEquals(Set.of(Identifier.withDefaultNamespace("diamond_sword"), Identifier.withDefaultNamespace("mace")), arena.weaponItems());
        assertTrue(arena.weaponTags().isEmpty());
        assertEquals(10.0F, arena.weaponDamage().get(Identifier.withDefaultNamespace("diamond_sword")));
        assertEquals(6.5F, arena.weaponDamage().get(Identifier.withDefaultNamespace("mace")));
        assertEquals(7.0F, arena.weaponDamage().get(Identifier.withDefaultNamespace("iron_sword")));
        assertEquals(1.0, arena.sharpnessPerLevel());
        assertEquals(1.0, settings.legacyCombat().sharpnessPerLevel());
        assertSame(settings.legacyCombat(), settings.legacyCombat("world_nether"));
    }

    @Test
    void defenceDefaultsToOneSevenTenAndCanBeTurnedOffPerWorld() throws InvalidConfigurationException {
        final RevivalSettings settings = RevivalConfig.read(reader("""
            world-settings:
              arena:
                legacy-combat:
                  legacy-armor: false
                  randomize-protection: false
            """));

        assertTrue(settings.legacyCombat().legacyArmor());
        assertTrue(settings.legacyCombat().legacyEnchantProtection());
        assertTrue(settings.legacyCombat().randomizeProtection());
        assertFalse(settings.legacyCombat("arena").legacyArmor());
        assertTrue(settings.legacyCombat("arena").legacyEnchantProtection());
        assertFalse(settings.legacyCombat("arena").randomizeProtection());
    }

    @Test
    void projectileDefaultsAndOverrides() throws InvalidConfigurationException {
        final ConfigReader reader = reader("""
            world-settings:
              arena:
                legacy-combat:
                  projectiles:
                    knockback-profile: hcfr-projectile
                    knockback-origin: projectile
                    victims: players
                    ice-ball:
                      enabled: false
                    arrow:
                      launchers: [minecraft:bow, minecraft:crossbow]
                    fishing-rod:
                      reel-pull-players: vanilla
                      reel-durability: 5
              hub:
                legacy-combat:
                  projectiles:
                    shooters: everyone
            """);
        final RevivalSettings settings = RevivalConfig.read(reader);

        final LegacyProjectileSettings defaults = settings.legacyCombat().projectiles();
        assertTrue(defaults.enabled());
        assertEquals("inherit", defaults.knockbackProfile());
        assertTrue(defaults.knockbackFromShooter());
        assertFalse(defaults.playerShootersOnly());
        assertTrue(defaults.zeroDamageHits());
        assertTrue(defaults.iceBalls());
        assertEquals(Set.of(Identifier.withDefaultNamespace("bow")), defaults.arrowLaunchers());
        assertEquals(0.6, defaults.punchPerLevel());
        assertTrue(defaults.rodHookOnlyIfHit());
        assertTrue(defaults.rodReelPullsPlayers());
        assertEquals(3, defaults.rodReelDurability());
        assertEquals(1.5, defaults.rodCastSpeed());
        assertEquals(0.04, defaults.rodGravity());
        assertTrue(defaults.enderPearls());
        assertEquals(1.5, defaults.enderPearlSpeed());
        assertTrue(defaults.potions());
        assertEquals(0.5, defaults.potionSpeed());
        assertEquals(-20.0, defaults.potionPitchOffset());

        final LegacyProjectileSettings arena = settings.legacyCombat("arena").projectiles();
        assertEquals("hcfr-projectile", arena.knockbackProfile());
        assertFalse(arena.knockbackFromShooter());
        assertTrue(arena.playerVictimsOnly());
        assertFalse(arena.iceBalls());
        assertEquals(Set.of(Identifier.withDefaultNamespace("bow"), Identifier.withDefaultNamespace("crossbow")), arena.arrowLaunchers());
        assertFalse(arena.rodReelPullsPlayers());
        assertEquals(5, arena.rodReelDurability());

        assertEquals(1, reader.problems().size()); // shooters: everyone
        assertFalse(settings.legacyCombat("hub").projectiles().playerShootersOnly());
    }

    @Test
    void pearlMomentumDefaultsToVanillaAndIsPerWorld() throws InvalidConfigurationException {
        final ConfigReader reader = reader("""
            world-settings:
              arena:
                legacy-combat:
                  ender-pearl:
                    keep-momentum: true
            """);
        final RevivalSettings settings = RevivalConfig.read(reader);

        assertFalse(settings.legacyCombat().keepPearlMomentum(), "a stock jar resets momentum, as 26.4 does");
        assertTrue(settings.legacyCombat("arena").keepPearlMomentum());
        assertFalse(settings.legacyCombat("world_nether").keepPearlMomentum());
        reader.config().options().copyDefaults(true);
        final YamlConfiguration saved = new YamlConfiguration();
        saved.loadFromString(reader.config().saveToString());
        assertTrue(saved.isBoolean("world-settings.default.legacy-combat.ender-pearl.keep-momentum"), "the key is written back");
        assertTrue(reader.problems().isEmpty());
    }

    @Test
    void enabledFalseTurnsLegacyCombatOffPerWorld() throws InvalidConfigurationException {
        final RevivalSettings settings = RevivalConfig.read(reader("""
            world-settings:
              default:
                legacy-combat:
                  weapons: ['#minecraft:swords']
              hub:
                legacy-combat:
                  enabled: false
              arena:
                legacy-combat:
                  weapon-marker: arena_kit
            """));

        assertTrue(settings.legacyCombat().enabled());
        assertFalse(settings.legacyCombat("hub").enabled());
        assertEquals("arena_kit", settings.legacyCombat("arena").weaponMarker());
        assertEquals(settings.legacyCombat().weaponTags(), settings.legacyCombat("arena").weaponTags());
    }

    @Test
    void versionTwoKeepsSwordsAndEmptyListsStayOff() throws InvalidConfigurationException {
        // Before version 3, weapons defaulted to swords and weapons: [] turned legacy combat off
        final ConfigReader reader = reader("""
            config-version: 2
            world-settings:
              hub:
                legacy-combat:
                  weapons: []
              arena:
                legacy-combat:
                  weapons: []
                  enabled: true
            """);
        final RevivalSettings settings = RevivalConfig.read(reader);

        assertEquals(List.of(TagKey.create(Registries.ITEM, Identifier.withDefaultNamespace("swords"))), settings.legacyCombat().weaponTags());
        assertTrue(settings.legacyCombat().enabled());
        assertFalse(settings.legacyCombat("hub").enabled());
        assertTrue(settings.legacyCombat("arena").enabled(), "an enabled key already set stands");

        final RevivalSettings offByDefault = RevivalConfig.read(reader("""
            config-version: 2
            world-settings:
              default:
                legacy-combat:
                  weapons: []
              arena:
                legacy-combat:
                  weapons: ['minecraft:diamond_sword']
            """));
        assertFalse(offByDefault.legacyCombat().enabled());
        assertTrue(offByDefault.legacyCombat("arena").enabled(), "a world with its own weapons stays on");
        assertEquals(RevivalConfig.CURRENT_VERSION, reader.config().getInt("config-version"));
    }

    @Test
    void badEntriesAreReportedAndSkipped() throws InvalidConfigurationException {
        final ConfigReader reader = reader("""
            world-settings:
              default:
                legacy-combat:
                  weapons: ['#minecraft:swords', 'Not An Item']
                  weapon-damage:
                    diamond_sword: lots
            """);
        final RevivalSettings settings = RevivalConfig.read(reader);

        assertEquals(2, reader.problems().size());
        assertTrue(settings.legacyCombat().weaponItems().isEmpty());
        assertEquals(8.0F, settings.legacyCombat().weaponDamage().get(Identifier.withDefaultNamespace("diamond_sword")));
    }
}
