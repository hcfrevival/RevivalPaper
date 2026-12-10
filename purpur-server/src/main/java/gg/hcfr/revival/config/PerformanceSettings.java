package gg.hcfr.revival.config;

import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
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
 * @param dab dynamic activation of brain: mobs with a brain think less often the further they are from every player
 * @param optimizeEntityActivation decide which entities are active from one index of players built per tick, instead of a box search per player
 * @param fasterStructureGenFutureSequencing collect the positions of ring structures (strongholds) on a pool thread once they are all found
 * @param asyncPathfinding find mob paths on worker threads; the mob walks once its path is ready
 * @param intervals Gale's reduced intervals and limits; each defaults to what vanilla does
 */
public record PerformanceSettings(
    boolean asyncMobSpawning,
    boolean optimizeMobSpawning,
    boolean optimizeMobDespawn,
    boolean throttleMobSpawning,
    Map<MobCategory, SpawnThrottle> spawnThrottles,
    boolean optimizeRandomTick,
    boolean optimizePlayerMovement,
    boolean optimizeBlockEntities,
    Dab dab,
    boolean optimizeEntityActivation,
    boolean fasterStructureGenFutureSequencing,
    AsyncPathfinding asyncPathfinding,
    Intervals intervals
) {

    /**
     * @param minFailed failed spawn attempts in a row before a chunk is throttled; -1 never throttles the category
     * @param spawnChance the percentage of attempts a throttled chunk still makes
     */
    public record SpawnThrottle(int minFailed, double spawnChance) {
    }

    /**
     * @param startDistance blocks from the nearest player beyond which a brain is slowed
     * @param maxTickFreq the most ticks between two brain ticks, for the furthest mobs
     * @param activationDistMod a brain ticks every {@code distance² / 2^activationDistMod} ticks
     * @param dontEnableIfInWater leave mobs in water alone unless they breathe under it, so they don't drown before they think
     * @param blacklistedEntities entity types that always think every tick, as ids with or without {@code minecraft:}
     */
    public record Dab(boolean enabled, double startDistance, int maxTickFreq, double activationDistMod, boolean dontEnableIfInWater, List<String> blacklistedEntities) {
    }

    /**
     * Gale's reduced intervals and limits. These are values, not switches: each defaults to what vanilla does, and
     * Gale's own default (which production ran on Leaf) is in brackets.
     *
     * @param checkStuckInWall ticks between an entity's suffocation checks; 1 is every tick [10]
     * @param villagerItemRepickup ticks before a villager can pick up an item it threw; -1 keeps vanilla's delay [100]
     * @param updateEntityLineOfSight ticks a mob keeps a line-of-sight result before it looks again; 1 is every tick [4]
     * @param increaseTimeStatistics ticks between updates of a player's time statistics; 1 is every tick [1]
     * @param projectileChunkLoadsPerTick chunks all projectiles together may load in one tick; -1 is no limit [10]
     * @param projectileChunkLoadsPerProjectile chunks one projectile may load in its life; -1 is no limit [10]
     * @param projectileResetMovementAtLimit stop a projectile's sideways movement when it reaches its own limit [false]
     * @param projectileRemoveAtLimit remove a projectile when it reaches its own limit [false]
     * @param loadChunksToSpawnPhantoms load the chunk a phantom would spawn in, as vanilla does [false]
     */
    public record Intervals(int checkStuckInWall, int villagerItemRepickup, int updateEntityLineOfSight, int increaseTimeStatistics,
                            int projectileChunkLoadsPerTick, int projectileChunkLoadsPerProjectile, boolean projectileResetMovementAtLimit,
                            boolean projectileRemoveAtLimit, boolean loadChunksToSpawnPhantoms) {

        public static final Intervals VANILLA = new Intervals(1, -1, 1, 1, -1, -1, false, false, true);

        /** The values that are not vanilla's, by key under {@code performance}, in file order. */
        public Map<String, Object> changed() {
            final Map<String, Object> changed = this.values();
            final Map<String, Object> vanilla = VANILLA.values();
            changed.entrySet().removeIf(entry -> entry.getValue().equals(vanilla.get(entry.getKey())));
            return changed;
        }

        private Map<String, Object> values() {
            final Map<String, Object> changed = new LinkedHashMap<>();
            changed.put("reduced-intervals.check-stuck-in-wall", this.checkStuckInWall);
            changed.put("reduced-intervals.villager-item-repickup", this.villagerItemRepickup);
            changed.put("reduced-intervals.update-entity-line-of-sight", this.updateEntityLineOfSight);
            changed.put("reduced-intervals.increase-time-statistics", this.increaseTimeStatistics);
            changed.put("max-projectile-chunk-loads.per-tick", this.projectileChunkLoadsPerTick);
            changed.put("max-projectile-chunk-loads.per-projectile.max", this.projectileChunkLoadsPerProjectile);
            changed.put("max-projectile-chunk-loads.per-projectile.reset-movement-after-reach-limit", this.projectileResetMovementAtLimit);
            changed.put("max-projectile-chunk-loads.per-projectile.remove-from-world-after-reach-limit", this.projectileRemoveAtLimit);
            changed.put("load-chunks-to-spawn-phantoms", this.loadChunksToSpawnPhantoms);
            return changed;
        }
    }

    /**
     * @param maxThreads worker threads; 0 or less means a quarter of the processors, and at least one
     * @param keepalive seconds an idle worker thread lives; 0 keeps them for good
     * @param queueSize paths that may wait for a worker; 0 or less means 256 per thread
     * @param rejectPolicy what happens when the queue is full
     */
    public record AsyncPathfinding(boolean enabled, int maxThreads, int keepalive, int queueSize, RejectPolicy rejectPolicy) {

        /** The worker threads this asks for on a machine with that many processors; none when it is off. */
        public int threads(final int processors) {
            return !this.enabled ? 0 : this.maxThreads > 0 ? this.maxThreads : Math.max(processors / 4, 1);
        }

        /** The queue length that goes with {@link #threads}. */
        public int queue(final int processors) {
            return this.queueSize > 0 ? this.queueSize : this.threads(processors) * 256;
        }
    }

    /** What async pathfinding does with a new path when its queue is full. Either way the main thread does the work. */
    public enum RejectPolicy {
        /** Every waiting path is found on the main thread, then the new one. */
        FLUSH_ALL,
        /** Only the new path is found on the main thread. */
        CALLER_RUNS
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
            reader.getBoolean(PATH + "optimize-block-entities", false),
            readDab(reader),
            reader.getBoolean(PATH + "optimize-entity-activation", false),
            reader.getBoolean(PATH + "faster-structure-gen-future-sequencing", false),
            readAsyncPathfinding(reader),
            readIntervals(reader));
    }

    private static AsyncPathfinding readAsyncPathfinding(final ConfigReader reader) {
        final String path = PATH + "async-pathfinding.";
        final boolean enabled = reader.getBoolean(path + "enabled", false);
        final int maxThreads = reader.getInt(path + "max-threads", 0);
        int keepalive = reader.getInt(path + "keepalive", 0);
        if (keepalive < 0) {
            reader.problem(path + "keepalive", Integer.toString(keepalive), "0 or more", "0");
            keepalive = 0;
        }
        final int queueSize = reader.getInt(path + "queue-size", 0);
        final String policy = reader.getString(path + "reject-policy", RejectPolicy.CALLER_RUNS.name());
        RejectPolicy rejectPolicy = RejectPolicy.CALLER_RUNS;
        try {
            rejectPolicy = RejectPolicy.valueOf(policy.toUpperCase(java.util.Locale.ROOT));
        } catch (final IllegalArgumentException unknown) {
            reader.problem(path + "reject-policy", policy, "FLUSH_ALL or CALLER_RUNS", RejectPolicy.CALLER_RUNS.name());
        }
        return new AsyncPathfinding(enabled, maxThreads, keepalive, queueSize, rejectPolicy);
    }

    private static Intervals readIntervals(final ConfigReader reader) {
        final Intervals vanilla = Intervals.VANILLA;
        final String intervals = PATH + "reduced-intervals.";
        final String loads = PATH + "max-projectile-chunk-loads.";
        return new Intervals(
            reader.getInt(intervals + "check-stuck-in-wall", vanilla.checkStuckInWall()),
            reader.getInt(intervals + "villager-item-repickup", vanilla.villagerItemRepickup()),
            reader.getInt(intervals + "update-entity-line-of-sight", vanilla.updateEntityLineOfSight()),
            reader.getInt(intervals + "increase-time-statistics", vanilla.increaseTimeStatistics()),
            reader.getInt(loads + "per-tick", vanilla.projectileChunkLoadsPerTick()),
            reader.getInt(loads + "per-projectile.max", vanilla.projectileChunkLoadsPerProjectile()),
            reader.getBoolean(loads + "per-projectile.reset-movement-after-reach-limit", vanilla.projectileResetMovementAtLimit()),
            reader.getBoolean(loads + "per-projectile.remove-from-world-after-reach-limit", vanilla.projectileRemoveAtLimit()),
            reader.getBoolean(PATH + "load-chunks-to-spawn-phantoms", vanilla.loadChunksToSpawnPhantoms()));
    }

    private static Dab readDab(final ConfigReader reader) {
        final String path = PATH + "dab.";
        final boolean enabled = reader.getBoolean(path + "enabled", false);
        final double startDistance = reader.getDouble(path + "start-distance", 12.0);
        int maxTickFreq = reader.getInt(path + "max-tick-freq", 20);
        if (maxTickFreq < 1) {
            reader.problem(path + "max-tick-freq", Integer.toString(maxTickFreq), "1 or more", "20");
            maxTickFreq = 20;
        }
        return new Dab(enabled, startDistance, maxTickFreq,
            reader.getDouble(path + "activation-dist-mod", 8.0),
            reader.getBoolean(path + "dont-enable-if-in-water", false),
            List.copyOf(reader.getStringList(path + "blacklisted-entities", List.of("villager", "axolotl", "hoglin", "zombified_piglin", "goat"))));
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
        switches.put("dab", this.dab.enabled());
        switches.put("optimize-entity-activation", this.optimizeEntityActivation);
        switches.put("faster-structure-gen-future-sequencing", this.fasterStructureGenFutureSequencing);
        switches.put("async-pathfinding", this.asyncPathfinding.enabled());
        return switches;
    }
}
