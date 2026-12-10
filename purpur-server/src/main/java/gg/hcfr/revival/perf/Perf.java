package gg.hcfr.revival.perf;

import gg.hcfr.revival.config.PerformanceSettings;
import gg.hcfr.revival.config.RevivalSettings;
import java.util.Arrays;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.MobCategory;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jspecify.annotations.Nullable;

/**
 * The {@code performance} section of revival.yml as plain statics, which is what the code ported from Leaf reads on its
 * hot paths. They are set once, at startup, before any world loads: several of them size or pick data structures that
 * live as long as a world does, so {@code /revival reload} does not touch them.
 */
public final class Perf {

    private static final Logger LOGGER = LogManager.getLogger("RevivalPaper");
    private static @Nullable PerformanceSettings applied;

    public static boolean asyncMobSpawning;
    public static boolean optimizeMobSpawning;
    public static boolean optimizeMobDespawn;
    public static boolean throttleMobSpawning;
    public static boolean optimizeRandomTick;
    public static boolean optimizePlayerMovement;
    public static boolean optimizeBlockEntities;
    public static boolean dab;
    public static double dabStartDistanceSquared;
    public static int dabMaxTickFreq = 20;
    public static double dabActivationDistMod = 8.0;
    public static boolean dabDontEnableIfInWater;
    public static boolean optimizeEntityActivation;
    public static boolean fasterStructureGenFutureSequencing;
    public static boolean asyncPathfinding;
    public static int asyncPathfindingMaxThreads;
    public static int asyncPathfindingKeepalive;
    public static int asyncPathfindingQueueSize;
    public static PerformanceSettings.RejectPolicy asyncPathfindingRejectPolicy = PerformanceSettings.RejectPolicy.CALLER_RUNS;
    // Gale's intervals and limits. These start at vanilla's values, which is what code that runs before apply needs
    public static int checkStuckInWallInterval = 1;
    public static int villagerItemRepickup = -1;
    public static int updateEntityLineOfSightInterval = 1;
    public static int increaseTimeStatisticsInterval = 1;
    public static int projectileChunkLoadsPerTick = -1;
    public static int projectileChunkLoadsPerProjectile = -1;
    public static boolean projectileResetMovementAtLimit;
    public static boolean projectileRemoveAtLimit;
    public static boolean loadChunksToSpawnPhantoms = true;
    /** By {@link MobCategory} ordinal: failed attempts in a row before a chunk is throttled, -1 for never. */
    public static long[] throttleMinFailed = new long[MobCategory.values().length];
    /** By {@link MobCategory} ordinal: the share of attempts a throttled chunk still makes, as a fraction of {@link Integer#MAX_VALUE}. */
    public static int[] throttleSpawnChance = new int[MobCategory.values().length];

    private Perf() {
    }

    public static void apply(final PerformanceSettings settings) {
        applied = settings;
        asyncMobSpawning = settings.asyncMobSpawning();
        optimizeMobSpawning = settings.optimizeMobSpawning();
        optimizeMobDespawn = settings.optimizeMobDespawn();
        throttleMobSpawning = settings.throttleMobSpawning();
        optimizeRandomTick = settings.optimizeRandomTick();
        optimizePlayerMovement = settings.optimizePlayerMovement();
        optimizeBlockEntities = settings.optimizeBlockEntities();
        dab = settings.dab().enabled();
        dabStartDistanceSquared = settings.dab().startDistance() * settings.dab().startDistance();
        dabMaxTickFreq = settings.dab().maxTickFreq();
        dabActivationDistMod = settings.dab().activationDistMod();
        dabDontEnableIfInWater = settings.dab().dontEnableIfInWater();
        optimizeEntityActivation = settings.optimizeEntityActivation();
        fasterStructureGenFutureSequencing = settings.fasterStructureGenFutureSequencing();
        final int processors = Runtime.getRuntime().availableProcessors();
        asyncPathfinding = settings.asyncPathfinding().enabled();
        asyncPathfindingMaxThreads = settings.asyncPathfinding().threads(processors);
        asyncPathfindingKeepalive = settings.asyncPathfinding().keepalive();
        asyncPathfindingQueueSize = settings.asyncPathfinding().queue(processors);
        asyncPathfindingRejectPolicy = settings.asyncPathfinding().rejectPolicy();
        if (asyncPathfinding) {
            gg.hcfr.revival.perf.async.path.AsyncPathProcessor.init(); // creates the pool; its threads start with the first path
        }
        final PerformanceSettings.Intervals intervals = settings.intervals();
        checkStuckInWallInterval = intervals.checkStuckInWall();
        villagerItemRepickup = intervals.villagerItemRepickup();
        updateEntityLineOfSightInterval = intervals.updateEntityLineOfSight();
        increaseTimeStatisticsInterval = Math.max(1, intervals.increaseTimeStatistics()); // a player's tick divides by it
        projectileChunkLoadsPerTick = intervals.projectileChunkLoadsPerTick();
        projectileChunkLoadsPerProjectile = intervals.projectileChunkLoadsPerProjectile();
        projectileResetMovementAtLimit = intervals.projectileResetMovementAtLimit();
        projectileRemoveAtLimit = intervals.projectileRemoveAtLimit();
        loadChunksToSpawnPhantoms = intervals.loadChunksToSpawnPhantoms();
        Arrays.fill(throttleMinFailed, -1L);
        settings.spawnThrottles().forEach((category, throttle) -> {
            throttleMinFailed[category.ordinal()] = throttle.minFailed();
            throttleSpawnChance[category.ordinal()] = (int) Math.round(throttle.spawnChance() / 100.0 * Integer.MAX_VALUE);
        });
    }

    /** The settings the server is running with, which differ from revival.yml when the file changed since startup. */
    public static PerformanceSettings applied() {
        final PerformanceSettings live = applied;
        return live != null ? live : RevivalSettings.DEFAULTS.performance();
    }

    /** Called once every world has loaded: says which switches are on, and which of them a world's own settings defeat. */
    public static void serverStarted(final MinecraftServer server) {
        // The registry isn't there when apply runs in a unit test, and no entity ticks before this
        for (final net.minecraft.world.entity.EntityType<?> type : net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE) {
            type.dabEnabled = true;
        }
        for (final String name : applied().dab().blacklistedEntities()) {
            final net.minecraft.resources.Identifier id = net.minecraft.resources.Identifier.tryParse(name.toLowerCase(java.util.Locale.ROOT));
            final java.util.Optional<net.minecraft.world.entity.EntityType<?>> type = id == null ? java.util.Optional.empty() : net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getOptional(id);
            if (type.isPresent()) {
                type.get().dabEnabled = false;
            } else {
                LOGGER.warn("performance.dab.blacklisted-entities names an unknown entity type '{}'; it is skipped", name);
            }
        }
        final String on = String.join(", ", applied().switches().entrySet().stream().filter(java.util.Map.Entry::getValue).map(java.util.Map.Entry::getKey).toList());
        LOGGER.info("Performance switches on: {}", on.isEmpty() ? "none" : on);
        if (asyncPathfinding) {
            LOGGER.info("Async pathfinding uses up to {} threads and a queue of {}", asyncPathfindingMaxThreads, asyncPathfindingQueueSize);
        }
        for (final ServerLevel level : server.getAllLevels()) {
            if (asyncMobSpawning && !level.paperConfig().entities.spawning.perPlayerMobSpawns) {
                LOGGER.warn("performance.async-mob-spawning is on, but world '{}' has per-player-mob-spawns off in Paper's config, so its mobs are still counted on the main thread",
                    level.getWorld().getName());
            }
        }
    }
}
