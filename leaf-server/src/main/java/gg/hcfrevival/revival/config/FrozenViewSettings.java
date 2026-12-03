package gg.hcfrevival.revival.config;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.resources.Identifier;

/**
 * The {@code perception-gate.frozen-view} section: for a viewer who can't see a player, the player's held items (for
 * listed items), using-item flag and effect particles stop updating until just before the player comes into view.
 * Active only while {@code perception-gate.enabled} is on too.
 *
 * @param enabled whether frozen view runs; off, every value is sent exactly as before
 * @param handItems a hand slot change from or to one of these items is withheld from viewers who can't see the player
 * @param handItemsOnRemoval a hand slot change away from one of these items is withheld (equipping one is sent)
 * @param effectParticles withhold effect particle changes too
 * @param maxDistance viewers farther than this are treated as unable to see the player without a test
 * @param blockChecksPerTick block lookups the frozen-view retests may spend per tick on each world thread, inside
 *     {@code perception-gate.block-checks-per-tick}. 0 is no separate cap
 */
public record FrozenViewSettings(
    boolean enabled,
    Set<Identifier> handItems,
    Set<Identifier> handItemsOnRemoval,
    boolean effectParticles,
    double maxDistance,
    int blockChecksPerTick
) {

    static final String PATH = PerceptionGateSettings.PATH + "frozen-view.";
    static final List<String> DEFAULT_HAND_ITEMS = List.of("minecraft:splash_potion", "minecraft:lingering_potion", "minecraft:golden_apple", "minecraft:enchanted_golden_apple");
    static final List<String> DEFAULT_HAND_ITEMS_ON_REMOVAL = List.of("minecraft:totem_of_undying");

    static FrozenViewSettings read(final ConfigReader reader) {
        double maxDistance = reader.getDouble(PATH + "max-distance", 48.0);
        if (maxDistance < 0.0) {
            reader.problem(PATH + "max-distance", maxDistance, "0 or more", 48.0);
            maxDistance = 48.0;
        }
        int budget = reader.getInt(PATH + "block-checks-per-tick", 8000);
        if (budget < 0) {
            reader.problem(PATH + "block-checks-per-tick", budget, "0 or more", 8000);
            budget = 8000;
        }
        return new FrozenViewSettings(
            reader.getBoolean(PATH + "enabled", false),
            items(reader, "hand-items", DEFAULT_HAND_ITEMS),
            items(reader, "hand-items-on-removal", DEFAULT_HAND_ITEMS_ON_REMOVAL),
            reader.getBoolean(PATH + "effect-particles", true),
            maxDistance,
            budget
        );
    }

    private static Set<Identifier> items(final ConfigReader reader, final String key, final List<String> defaults) {
        final Set<Identifier> items = new HashSet<>();
        for (final String entry : reader.getStringList(PATH + key, defaults)) {
            final Identifier id = Identifier.tryParse(entry);
            if (id == null) {
                reader.problem(PATH + key, entry, "an item id such as minecraft:splash_potion", "skipping it");
            } else {
                items.add(id);
            }
        }
        return Set.copyOf(items);
    }
}
