package gg.hcfr.revival.perf.world;

import ca.spottedleaf.moonrise.patches.chunk_system.level.entity.EntityLookup;
import io.papermc.paper.entity.activation.ActivationType;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.entity.animal.fish.WaterAnimal;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import gg.hcfr.revival.perf.Perf;
import gg.hcfr.revival.perf.util.KDTree2D;
import gg.hcfr.revival.perf.util.KDTree3D;

public final class EntityActivation {
    private static final ActivationType[] ACTIVATION_TYPES = ActivationType.values();
    private static final ServerPlayer[] EMPTY_PLAYERS = {};

    private final ObjectArrayList<Entity> entityListCache = new ObjectArrayList<>();
    private final LongOpenHashSet chunks = new LongOpenHashSet();
    private final KDTree2D kdTree2 = new KDTree2D();
    private final KDTree3D kdTree3 = new KDTree3D();

    public void activateEntities(ServerLevel world) {
        // 26.4 keeps these in Paper's world config, not Spigot's
        final io.papermc.paper.configuration.WorldConfiguration.Entities.ActivationRange config = world.paperConfig().entities.activationRange;
        final int miscActivationRange = config.misc;
        final int raiderActivationRange = config.raiders;
        final int animalActivationRange = config.animals;
        final int monsterActivationRange = config.monsters;
        final int waterActivationRange = config.water;
        final int flyingActivationRange = config.flyingMonsters;
        final int villagerActivationRange = config.villagers;

        world.wakeupInactiveRemainingAnimals = Math.min(world.wakeupInactiveRemainingAnimals + 1, config.wakeUpInactive.animalsMaxPerTick);
        world.wakeupInactiveRemainingVillagers = Math.min(world.wakeupInactiveRemainingVillagers + 1, config.wakeUpInactive.villagersMaxPerTick);
        world.wakeupInactiveRemainingMonsters = Math.min(world.wakeupInactiveRemainingMonsters + 1, config.wakeUpInactive.monstersMaxPerTick);
        world.wakeupInactiveRemainingFlying = Math.min(world.wakeupInactiveRemainingFlying + 1, config.wakeUpInactive.flyingMonstersMaxPerTick);

        int maxRange = Math.max(monsterActivationRange, animalActivationRange);
        maxRange = Math.max(maxRange, raiderActivationRange);
        maxRange = Math.max(maxRange, miscActivationRange);
        maxRange = Math.max(maxRange, flyingActivationRange);
        maxRange = Math.max(maxRange, waterActivationRange);
        maxRange = Math.max(maxRange, villagerActivationRange);
        maxRange = Math.min((world.paperConfig().chunks.simulationDistance.or(world.getServer().getPlayerList().getSimulationDistance()) << 4) - 8, maxRange);

        final double[] ranges = new double[ACTIVATION_TYPES.length];
        ranges[ActivationType.WATER.ordinal()] = waterActivationRange;
        ranges[ActivationType.FLYING_MONSTER.ordinal()] = flyingActivationRange;
        ranges[ActivationType.VILLAGER.ordinal()] = villagerActivationRange;
        ranges[ActivationType.MONSTER.ordinal()] = monsterActivationRange;
        ranges[ActivationType.ANIMAL.ordinal()] = animalActivationRange;
        ranges[ActivationType.RAIDER.ordinal()] = raiderActivationRange;
        ranges[ActivationType.MISC.ordinal()] = miscActivationRange;
        for (int i = 0; i < ranges.length; i++) {
            if (ranges[i] > 0.0) {
                ranges[i] = ranges[i] * ranges[i];
            }
        }

        final long currentTick = MinecraftServer.currentTick; // cast to long
        final ObjectArrayList<Entity> entities = this.entityListCache;
        final LongOpenHashSet chunks = this.chunks;
        final ca.spottedleaf.moonrise.patches.chunk_system.level.entity.EntityLookup lookup = ((ca.spottedleaf.moonrise.patches.chunk_system.level.ChunkSystemLevel) world).moonrise$getEntityLookup();
        final KDTree2D kdTree2 = this.kdTree2;
        final KDTree3D kdTree3 = this.kdTree3;
        final boolean tickMarkers = world.paperConfig().entities.markers.tick;
        final boolean dab = Perf.dab;
        int playerSize = 0;
        final ServerPlayer[] players = world.players().toArray(EMPTY_PLAYERS);
        final double[] pxl = new double[players.length];
        final double[] pyl = new double[players.length];
        final double[] pzl = new double[players.length];
        for (int i = 0; i < players.length; i++) {
            final ServerPlayer p = players[i];
            p.activatedTick = currentTick;
            if (config.ignoreSpectators && p.isSpectator()) {
                continue;
            }
            if (!world.purpurConfig.idleTimeoutTickNearbyEntities && p.isAfk()) {
                continue; // Purpur - AFK API
            }
            players[playerSize] = p;
            pxl[playerSize] = p.getX();
            pyl[playerSize] = p.getY();
            pzl[playerSize] = p.getZ();
            playerSize++;
        }

        if (playerSize == 0) {
            entities.clear();
            chunks.clear();
            return;
        }

        final int[] indices = new int[playerSize];
        kdTree2.build(new double[][]{pxl, pzl}, indices);
        if (dab) kdTree3.build(new double[][]{pxl, pyl, pzl}, indices);

        final double worldHeight = world.getHeight();
        getEntities(world, players, playerSize, maxRange, worldHeight, lookup, chunks, entities);
        final Object[] raw = entities.elements();
        final int size = entities.size();

        if (size != 0) {
            activateEntities(size,
                raw,
                tickMarkers,
                currentTick,
                ranges,
                kdTree2,
                dab,
                Perf.dabDontEnableIfInWater,
                kdTree3,
                Perf.dabStartDistanceSquared,
                Math.pow(2.0, -Perf.dabActivationDistMod),
                Perf.dabMaxTickFreq
            );
        }
        entities.clear();
        chunks.clear();
    }

    private static void activateEntities(int size, Object[] entities, boolean tickMarkers, long currentTick, double[] ranges, KDTree2D kdTree2, boolean dab, boolean dontEnableIfInWater, KDTree3D kdTree3, double startSq, double scale, int maxPriority) {
        for (int i = 0; i < size; i++) {
            final Entity entity = (Entity) entities[i];
            if (!tickMarkers && entity instanceof Marker) {
                continue;
            }
            if (currentTick <= entity.activatedTick) {
                continue;
            }
            final Vec3 p = entity.position;
            if (entity.defaultActivationState) {
                entity.activatedTick = currentTick;
            } else {
                final double max = ranges[entity.activationType.ordinal()];
                final double near = kdTree2.nearestSqr(p.x, p.z, max);
                if (near != max) {
                    entity.activatedTick = currentTick;
                }
            }
            final int priority;
            if (dab
                && entity.getType().dabEnabled
                && (!dontEnableIfInWater || !entity.isInWater() || entity.is(net.minecraft.tags.EntityTypeTags.CAN_BREATHE_UNDER_WATER))) {
                final double distSq = kdTree3.nearestSqr(p.x, p.y, p.z, 16384.0);
                //noinspection MathClampMigration
                priority = distSq > startSq ? Math.min(maxPriority, Math.max((int) (distSq * scale), 1)) : 1;
            } else {
                priority = 1;
            }
            entity.activatedPriority = priority;
        }
    }

    private static void getEntities(ServerLevel world, ServerPlayer[] players, int playerSize, int maxRange, double worldHeight, EntityLookup lookup, LongOpenHashSet chunks, ObjectArrayList<Entity> entities) {
        for (int k = 0; k < playerSize; k++) {
            final ServerPlayer player = players[k];
            final AABB box = player.getBoundingBox().inflate(maxRange, worldHeight, maxRange);
            lookup.leaf$getEntities(box, chunks, entities);
            ca.spottedleaf.moonrise.common.PlatformHooks.get().addToGetEntities(world, null, box, null, entities);
        }
    }
}
