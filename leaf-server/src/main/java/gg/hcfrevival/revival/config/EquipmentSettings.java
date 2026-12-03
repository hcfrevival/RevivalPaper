package gg.hcfrevival.revival.config;

/**
 * The global {@code equipment} section.
 *
 * @param skipIdenticalObfuscatedUpdates with Paper's item obfuscation on, a player's equipment change that other players
 *     would receive as the exact bytes they already have (durability or stack count only) is not sent to them
 */
public record EquipmentSettings(boolean skipIdenticalObfuscatedUpdates) {

    static final String PATH = "equipment.";

    static EquipmentSettings read(final ConfigReader reader) {
        return new EquipmentSettings(reader.getBoolean(PATH + "skip-identical-obfuscated-updates", true));
    }
}
