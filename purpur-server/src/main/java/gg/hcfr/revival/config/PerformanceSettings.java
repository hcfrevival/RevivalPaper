package gg.hcfr.revival.config;

import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.world.entity.MobCategory;

/**
 * The global {@code performance} section: optimisations ported from Leaf, under Leaf's key names. Every switch defaults
 * to off, which leaves Purpur's behaviour as it is. The section is read once at startup, so a change needs a restart.
 *
 * @param asyncMobSpawning count mobs for the spawn caps on a second thread; only worlds with Paper's {@code per-player-mob-spawns} use it
 * @param optimizeMobSpawning find the chunks to spawn in, and the player nearest a spawn position, from one index built per tick
 * @param optimizeMobDespawn find the player nearest each mob from one index built per tick, instead of a player scan per mob
 * @param throttleMobSpawning skip most spawn attempts in a chunk where attempts keep failing
 * @param spawnThrottles what {@code throttleMobSpawning} does for each mob category
 * @param optimizeRandomTick pick the blocks to random tick from all ticking chunks at once, weighted by how many tickable blocks each has
 * @param optimizePlayerMovement skip the server's own edge back-off for moves, and area map updates when a player stays in its chunk
 * @param optimizeBlockEntities keep each chunk's block entity tickers in a faster map
 */
public record PerformanceSettings(
    boolean asyncMobSpawning,
    boolean optimizeMobSpawning,
    boolean optimizeMobDespawn,
    boolean throttleMobSpawning,
    Map<MobCategory, SpawnThrottle> spawnThrottles,
    boolean optimizeRandomTick,
    boolean optimizePlayerMovement,
    boolean optimizeBlockEntities
) {

    /**
     * @param minFailed failed spawn attempts in a row before a chunk is throttled; -1 never throttles the category
     * @param spawnChance the percentage of attempts a throttled chunk still makes
     */
    public record SpawnThrottle(int minFailed, double spawnChance) {
    }

    static final String PATH = "performance.";

    static PerformanceSettings read(final ConfigReader reader) {
        final boolean asyncMobSpawning = reader.getBoolean(PATH + "async-mob-spawning.enabled", false);
        final boolean optimizeMobSpawning = reader.getBoolean(PATH + "optimize-mob-spawning", false);
        final boolean optimizeMobDespawn = reader.getBoolean(PATH + "optimize-mob-despawn", false);
        final boolean throttleMobSpawning = reader.getBoolean(PATH + "throttle-mob-spawning.enabled", false);
        final Map<MobCategory, SpawnThrottle> throttles = new EnumMap<>(MobCategory.class);
        for (final MobCategory category : MobCategory.values()) {
            if (category != MobCategory.MISC) { // nothing in it spawns naturally
                throttles.put(category, readThrottle(reader, PATH + "throttle-mob-spawning." + category.getSerializedName() + "."));
            }
        }
        return new PerformanceSettings(asyncMobSpawning, optimizeMobSpawning, optimizeMobDespawn, throttleMobSpawning, Collections.unmodifiableMap(throttles),
            reader.getBoolean(PATH + "optimize-random-tick", false),
            reader.getBoolean(PATH + "optimize-player-movement", false),
            reader.getBoolean(PATH + "optimize-block-entities", false));
    }

    private static SpawnThrottle readThrottle(final ConfigReader reader, final String path) {
        int minFailed = reader.getInt(path + "min-failed", 8);
        if (minFailed < -1) {
            reader.problem(path + "min-failed", Integer.toString(minFailed), "-1 or more", "8");
            minFailed = 8;
        }
        double spawnChance = reader.getDouble(path + "spawn-chance", 25.0);
        if (!(spawnChance >= 0.0 && spawnChance <= 100.0)) {
            reader.problem(path + "spawn-chance", Double.toString(spawnChance), "0 to 100", "25.0");
            spawnChance = 25.0;
        }
        return new SpawnThrottle(minFailed, spawnChance);
    }

    /** Every on/off switch by its key under {@code performance}, in file order. */
    public Map<String, Boolean> switches() {
        final Map<String, Boolean> switches = new LinkedHashMap<>();
        switches.put("async-mob-spawning", this.asyncMobSpawning);
        switches.put("optimize-mob-spawning", this.optimizeMobSpawning);
        switches.put("optimize-mob-despawn", this.optimizeMobDespawn);
        switches.put("throttle-mob-spawning", this.throttleMobSpawning);
        switches.put("optimize-random-tick", this.optimizeRandomTick);
        switches.put("optimize-player-movement", this.optimizePlayerMovement);
        switches.put("optimize-block-entities", this.optimizeBlockEntities);
        return switches;
    }
}
