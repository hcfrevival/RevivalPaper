package gg.hcfrevival.revival.config;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.minecraft.resources.Identifier;

/**
 * The global {@code perception-gate} section: one-off events about a player (a totem pop, eating, a thrown potion,
 * picking up a potion) are sent as they are only to players who could see them happen. Everyone else who would hear
 * the sound gets it from a nearby point instead, and nothing they could not draw.
 *
 * @param enabled whether the gate runs; off, every event is sent exactly as before
 * @param nearRadius viewers this close to the source always perceive it, without a line-of-sight test
 * @param viewAngle beyond {@code nearRadius}, a viewer perceives only what lies within this many degrees in all around
 *     the way it faces (half to each side); 0 is no facing rule, only the line of sight
 * @param blockChecksPerTick block lookups the gate may spend per tick on each world thread; past it there is no test
 *     and viewers are treated as perceiving. 0 is no limit
 * @param totemPop gate the totem-of-undying pop
 * @param consumeSounds gate every eating and drinking sound and every burp a player makes
 * @param thrownPotions gate the throw sound and the splash of splash and lingering potions
 * @param blurUnseenSounds listeners who don't perceive the source hear the sound from a nearby point ({@code blurred});
 *     otherwise they hear nothing ({@code none})
 * @param soundBlurRadius a blurred sound is heard from up to this far from the source on each horizontal axis (and up
 *     to 3 blocks up or down); at least 2
 * @param unseenSplashSound listeners who don't perceive a splash hear only the glass break, from a nearby point
 *     ({@code sound}); otherwise nothing ({@code none})
 * @param maxEventDistance the totem pop and the splash particles are sent no farther than this; 0 is no cap
 * @param droppedItemsEnabled gate the pickup animation of the items in {@code droppedItems}
 * @param droppedItems item ids whose pickup animation is shown only to players who perceive the picker
 * @param entityThrownPotions send a thrown splash or lingering potion only to players who saw it thrown or could see it
 * @param entityHideUnseenThrower a thrown potion's spawn names its thrower only to players who could see the thrower
 * @param entityDroppedItems send a dropped item in {@code droppedItems} only to players who could see it
 * @param entityBlockChecksPerTick block lookups the gated-entity tests may spend per tick on each world thread, inside
 *     {@code blockChecksPerTick}, so the events keep the rest. 0 is no separate cap
 * @param frozenView the {@code frozen-view} section
 */
public record PerceptionGateSettings(
    boolean enabled,
    double nearRadius,
    double viewAngle,
    int blockChecksPerTick,
    boolean totemPop,
    boolean consumeSounds,
    boolean thrownPotions,
    boolean blurUnseenSounds,
    double soundBlurRadius,
    boolean unseenSplashSound,
    double maxEventDistance,
    boolean droppedItemsEnabled,
    Set<Identifier> droppedItems,
    boolean entityThrownPotions,
    boolean entityHideUnseenThrower,
    boolean entityDroppedItems,
    int entityBlockChecksPerTick,
    FrozenViewSettings frozenView
) {

    static final String PATH = "perception-gate.";
    public static final double MIN_BLUR = 2.0;
    static final List<String> DEFAULT_DROPPED_ITEMS = List.of("minecraft:potion", "minecraft:splash_potion", "minecraft:lingering_potion");

    static PerceptionGateSettings read(final ConfigReader reader) {
        final Set<Identifier> items = new HashSet<>();
        for (final String entry : reader.getStringList(PATH + "dropped-items.items", DEFAULT_DROPPED_ITEMS)) {
            final Identifier id = Identifier.tryParse(entry);
            if (id == null) {
                reader.problem(PATH + "dropped-items.items", entry, "an item id such as minecraft:potion", "skipping it");
            } else {
                items.add(id);
            }
        }
        double blurRadius = reader.getDouble(PATH + "sound-blur-radius", 6.0);
        if (blurRadius < MIN_BLUR) {
            reader.problem(PATH + "sound-blur-radius", blurRadius, MIN_BLUR + " or more", 6.0);
            blurRadius = 6.0;
        }
        double viewAngle = reader.getDouble(PATH + "view-angle", 120.0);
        if (!(viewAngle >= 0.0 && viewAngle <= 360.0)) { // NaN too
            reader.problem(PATH + "view-angle", viewAngle, "0 to 360", 120.0);
            viewAngle = 120.0;
        }
        return new PerceptionGateSettings(
            reader.getBoolean(PATH + "enabled", false),
            nonNegative(reader, "near-radius", 8.0),
            viewAngle,
            nonNegative(reader, "block-checks-per-tick", 24000),
            reader.getBoolean(PATH + "totem-pop", true),
            reader.getBoolean(PATH + "consume-sounds", true),
            reader.getBoolean(PATH + "thrown-potions", true),
            choice(reader, "unseen-sounds", "blurred", "none"),
            blurRadius,
            choice(reader, "unseen-splash", "sound", "none"),
            nonNegative(reader, "max-event-distance", 32.0),
            reader.getBoolean(PATH + "dropped-items.enabled", true),
            Set.copyOf(items),
            reader.getBoolean(PATH + "entities.thrown-potions", true),
            reader.getBoolean(PATH + "entities.hide-unseen-thrower", true),
            reader.getBoolean(PATH + "entities.dropped-items", true),
            nonNegative(reader, "entities.block-checks-per-tick", 8000),
            FrozenViewSettings.read(reader)
        );
    }

    /** True for {@code on} (the default), false for {@code off}. */
    private static boolean choice(final ConfigReader reader, final String key, final String on, final String off) {
        final String value = reader.getString(PATH + key, on);
        final String normalized = value.toLowerCase(Locale.ROOT);
        if (normalized.equals(on) || normalized.equals(off)) {
            return normalized.equals(on);
        }
        reader.problem(PATH + key, value, on + " or " + off, on);
        return true;
    }

    private static double nonNegative(final ConfigReader reader, final String key, final double def) {
        final double value = reader.getDouble(PATH + key, def);
        if (value < 0.0) {
            reader.problem(PATH + key, value, "0 or more", def);
            return def;
        }
        return value;
    }

    private static int nonNegative(final ConfigReader reader, final String key, final int def) {
        final int value = reader.getInt(PATH + key, def);
        if (value < 0) {
            reader.problem(PATH + key, value, "0 or more", def);
            return def;
        }
        return value;
    }
}
