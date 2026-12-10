# Leaf ports

Every patch in [Leaf](https://github.com/Winds-Studio/Leaf) `ver/26.3` at `dde98e918a` (2026-11-27), and what
RevivalPaper did with it (issue #2). `scripts/revival/patches.py leaf-port <group>` reads this file.

- **Our patch number is Leaf's number plus 1100**, in the matching `features` folder. Leaf's order is kept.
- Group `-` means not ported; the note says why.
- Ported hunks are Leaf's own, with its comments, author and license header. Two things are renamed: Leaf's
  helper packages (`org.dreeam.leaf.{world,util,async}` to `gg.hcfr.revival.perf.*`) and its settings, which are
  statics on `gg.hcfr.revival.perf.Perf` read from the `performance` section of `revival.yml`.
- A **switch** defaults to off and a **setting** to the vanilla value. Everything else is always on, as on Leaf.
- The notes say where a hunk differs from Leaf's: Minecraft 26.4 changed the code under it, the patch widens a
  member Leaf opened with an access transformer, or it leaves out lines that belong to a patch we skip.

| Group | Pull request |
|---|---|
| `1a` | Mob spawning |
| `1b` | Random ticks, player movement, block entities |
| `1c` | Mob AI |
| `fix` | Fixes Leaf applied with no switch |
| `player` | Always-on optimisations on the player path |
| `tracker` | Always-on optimisations in the entity tracker (main thread only) |
| `world` | Always-on optimisations for mobs and the world, and Gale's reduced intervals |
| `gen` | Startup and world generation |
| `1d` | Async pathfinding |

One fix production ran is not in this list. Leaf 26.2 reset the combat tracker when an entity was removed (MC-298464);
Leaf 26.3 dropped the patch because Minecraft now does it, and 26.4's `LivingEntity.remove` does. The performance
smoke test checks that a mob in combat leaves it when it changes world.

## Minecraft patches

| Leaf | Patch | Group | Notes |
|---|---|---|---|
| 0001 | Purpur-Server-Minecraft-Changes | - | Purpur's own patch |
| 0002 | Rebrand | - | Leaf branding, config or commands |
| 0003 | Gale-configuration | - | Leaf branding, config or commands |
| 0004 | Leaf-config | - | Leaf branding, config or commands |
| 0005 | Leaf-Commands | - | Leaf branding, config or commands |
| 0006 | Configurable-vanilla-profiler | player | JVM flag: `-Drevival.disable-vanilla-profiler=true` (Leaf: `-DLeaf.disable-vanilla-profiler`). The message `/debug` and `/perf` print then points at our README |
| 0007 | Faster-floating-point-positive-modulo | player |  |
| 0008 | Simpler-ShapelessRecipe-comparison-for-vanilla | world |  |
| 0009 | Reduce-projectile-chunk-loading | world | Setting: `max-projectile-chunk-loads` |
| 0010 | Predict-Halloween | world |  |
| 0011 | Move-random-tick-random | 1b |  |
| 0012 | Optimize-random-calls-in-chunk-ticking | 1b | No switch: each chunk draws its next lightning strike time instead of rolling every tick (same average rate). 26.4: the thunder chance comes from Paper's world config, not Spigot's |
| 0013 | Check-targeting-range-before-getting-visibility | world |  |
| 0014 | Make-EntityCollisionContext-a-live-representation | player |  |
| 0015 | Remove-lambda-from-ticking-guard | player |  |
| 0016 | SIMD-support | - | Needs a JVM feature we don't run (SIMD, virtual threads, io_uring) |
| 0017 | Make-book-writing-configurable | - | Gameplay or admin feature, not performance |
| 0018 | Reduce-in-wall-checks | world | Setting: `reduced-intervals.check-stuck-in-wall` |
| 0019 | Make-chat-order-verification-configurable | - | Gameplay or admin feature, not performance |
| 0020 | Make-ender-dragon-respawn-attempt-after-placing-end- | - | Gameplay or admin feature, not performance |
| 0021 | Make-saving-fireworks-configurable | - | Gameplay or admin feature, not performance |
| 0022 | Reduce-villager-item-re-pickup | world | Setting: `reduced-intervals.villager-item-repickup` |
| 0023 | Variable-entity-wake-up-duration | - | Gameplay change (entity wake-up times), not performance |
| 0024 | Do-not-process-chat-commands-before-player-has-joine | - | Bug fix, not performance |
| 0025 | Do-not-log-invalid-statistics | - | Logging option |
| 0026 | Do-not-log-empty-message-warnings | - | Logging option |
| 0027 | Do-not-log-ignored-advancements | - | Logging option |
| 0028 | Do-not-log-setBlock-in-far-chunks | - | Logging option |
| 0029 | Do-not-log-unrecognized-recipes | - | Logging option |
| 0030 | Do-not-log-expired-message-warnings | - | Logging option |
| 0031 | Do-not-log-Not-Secure-marker | - | Logging option |
| 0032 | Do-not-log-disconnections-with-null-id | - | Logging option |
| 0033 | Do-not-log-run-as-root-warning | - | Logging option |
| 0034 | Do-not-log-offline-mode-warning | - | Logging option |
| 0035 | Do-not-log-invalid-flatten-text-component-parse | - | Logging option |
| 0036 | Fix-outdated-server-showing-in-ping-before-server-fu | - | Bug fix, not performance |
| 0037 | Fix-MC-238526 | - | Bug fix, not performance |
| 0038 | Fix-MC-121706 | - | Bug fix, not performance |
| 0039 | Make-logging-login-locations-configurable | - | Logging option |
| 0040 | Reduce-array-allocations | player | Leaves Purpur's own `PurpurCommand` alone |
| 0041 | Optimize-sun-burn-tick | world |  |
| 0042 | Reduce-lambda-and-Optional-allocation-in-EntityBased | world |  |
| 0043 | Replace-throttle-tracker-map-with-optimized-collecti | player |  |
| 0044 | Cache-ShapePairKey-hash | world |  |
| 0045 | Replace-division-by-multiplication-in-CubePointRange | player |  |
| 0046 | Replace-parts-by-size-in-CubePointRange | player |  |
| 0047 | Check-frozen-ticks-before-landing-block | - | Not ported: 26.4 rewrote the frost slowdown and no longer looks at the block under the entity, so there is nothing to reorder |
| 0048 | Update-boss-bar-within-tick | player | 26.4: the health fraction is clamped with `Math.clamp` |
| 0049 | Cache-world-generator-sea-level | gen |  |
| 0050 | Skip-secondary-POI-sensor-if-absent | world |  |
| 0051 | Skip-entity-move-if-movement-is-zero | player | Changes behaviour: an entity asked to move by zero is not moved |
| 0052 | Store-mob-counts-in-an-array | 1a |  |
| 0053 | Use-linked-map-for-entity-trackers | tracker |  |
| 0054 | Optimize-sheep-offspring-color | - | Sheep breeding only |
| 0055 | Hide-flames-on-entities-with-fire-resistance | - | Gameplay or admin feature, not performance |
| 0056 | Skip-cloning-advancement-criteria | player |  |
| 0057 | Reduce-block-destruction-packet-allocations | player |  |
| 0058 | Spread-out-sending-all-player-info | fix | Tab ping updates go out a few players per tick. Widens `PlayerList.SEND_PLAYER_INFO_INTERVAL` |
| 0059 | Skip-PlayerCommandSendEvent-if-there-are-no-listener | - | Not ported: Purpur 26.4 already skips the event when nothing listens |
| 0060 | Send-multiple-keep-alive-packets | - | Gameplay or admin feature, not performance |
| 0061 | Make-slow-login-timeout-configurable | - | Gameplay or admin feature, not performance |
| 0062 | Don-t-load-chunks-to-spawn-phantoms | world | Setting: `load-chunks-to-spawn-phantoms` |
| 0063 | Broadcast-crit-animations-as-the-entity-being-critte | - | Gameplay or admin feature, not performance |
| 0064 | Prevent-entities-random-strolling-into-non-ticking-c | - | Gameplay or admin feature, not performance |
| 0065 | Global-EULA-file | - | Gameplay or admin feature, not performance |
| 0066 | 5-second-TPS-average | - | Gameplay or admin feature, not performance |
| 0067 | Measure-last-tick-time | - | Gameplay or admin feature, not performance |
| 0068 | Increase-time-statistics-in-intervals | world | Setting: `reduced-intervals.increase-time-statistics`. Read from `Perf` in the player's tick; Gale's static on `ServerPlayer` is left out |
| 0069 | For-collision-check-has-physics-before-same-vehicle | player |  |
| 0070 | Skip-negligible-planar-movement-multiplication | player | 26.4: applied to the flattened tail of `Entity.move` |
| 0071 | Optimize-matching-item-checks | player |  |
| 0072 | Pre-compute-VarLong-sizes | player |  |
| 0073 | Optimize-VarInt-write-and-VarLong-write | player |  |
| 0074 | Reduce-RandomSource-instances | world |  |
| 0075 | Initialize-line-of-sight-cache-with-low-capacity | world |  |
| 0076 | Reduce-line-of-sight-updates-and-cache-lookups | world | Setting: `reduced-intervals.update-entity-line-of-sight` |
| 0077 | Pufferfish-Optimize-mob-spawning | 1a | Switch: `async-mob-spawning`. 26.4: the async biome lookup is rewritten for per-block biomes (`BiomeResolver`) |
| 0078 | Pufferfish-Dynamic-Activation-of-Brain | 1c | Switch: `dab`. No switch: a villager checks whether to call a golem on its own timer (about every 50 brain ticks) instead of all villagers at once every 100 ticks |
| 0079 | Fix-Pufferfish-and-Purpur-patches | - | Purpur bug fixes (mending, enchanting table lapis), not performance |
| 0080 | Purpur-Configurable-server-mod-name | - | Gameplay or admin feature, not performance |
| 0081 | Configurable-server-GUI-name | - | Gameplay or admin feature, not performance |
| 0082 | Configurable-vanilla-username-check | - | Gameplay or admin feature, not performance |
| 0083 | Remove-Spigot-check-for-broken-BungeeCord-configurat | - | Gameplay or admin feature, not performance |
| 0084 | Remove-UseItemOnPacket-Too-Far-check | - | Gameplay or admin feature, not performance |
| 0085 | Remove-change-non-editable-sign-warning | - | Gameplay or admin feature, not performance |
| 0086 | KeYi-Add-an-option-for-spigot-item-merging-mechanism | - | Gameplay or admin feature, not performance |
| 0087 | Carpet-Fixes-Optimized-getBiome-method | world | 26.4 rewrote `BiomeManager` for per-block biomes; Leaf's method body is put into 26.4's `getBiome`, and `BiomeLookupTest` compares it with vanilla's |
| 0088 | Carpet-Fixes-Use-optimized-RecipeManager | world |  |
| 0089 | Akarin-Save-Json-list-asynchronously | - | Not ported: saves the ban, op and whitelist files on another thread with no switch, which can lose the last change at shutdown; it runs on a ban or op change, not per tick |
| 0090 | Slice-Smooth-Teleports | - | Gameplay or admin feature, not performance |
| 0091 | Parchment-Make-FixLight-use-action-bar | - | Gameplay or admin feature, not performance |
| 0092 | Petal-Async-Pathfinding | 1d | Switch: `async-pathfinding`. 26.4: `PathType.STICKY` (was `STICKY_HONEY`). 26.4 reworked the stuck checks in `PathNavigation`: `resetTimeout()` in place of `resetStuckTimeout()`, and `moveTo` keeps 26.4's rule of restarting the stuck check only when the path changed. `PoiTypeIds.HOME`, and `PathFinder` without Guava's `Lists`. `SwimNodeEvaluator.allowBreaching` is made public here, as `leaf.at` has it. Leaf's keys `max-threads`, `keepalive`, `queue-size` and `reject-policy` keep their names and Leaf's sizing; `reject-policy` defaults to `CALLER_RUNS`, which is what Leaf's processor-dependent default comes to once the feature is on, and a value that is neither policy falls back to that instead of to `FLUSH_ALL` |
| 0093 | Petal-reduce-work-done-by-game-event-system | world | Changes behaviour: a listener more than 32 blocks above or below the world's height limits (an allay flown that high) hears nothing, and adding or removing a listener in a chunk section while that section is handing out an event throws instead of waiting for it to finish (a plugin that removes a sculk sensor from inside `BlockReceiveGameEvent` would hit this) |
| 0094 | Reduce-canSee-work | tracker |  |
| 0095 | Fix-sprint-glitch | fix | Combat: a health update no longer resends attributes, which reset the client's sprint |
| 0096 | Configurable-movement-speed-of-more-entities | - | Gameplay or admin feature, not performance |
| 0097 | Faster-sequencing-of-futures-for-chunk-structure-gen | gen | Switch: `faster-structure-gen-future-sequencing`. On by default on Leaf; off here like every switch, since it moves work to a pool thread |
| 0098 | Luminol-Configurable-region-format-framework | - | Gameplay or admin feature, not performance |
| 0099 | Plazma-Add-some-missing-Pufferfish-configurations | - | Gameplay or admin feature, not performance |
| 0100 | Plazma-Add-missing-purpur-configuration-options | - | Gameplay or admin feature, not performance |
| 0101 | SparklyPaper-Skip-distanceToSqr-call-in-ServerEntity | tracker |  |
| 0102 | SparklyPaper-Skip-MapItem-update-if-the-map-does-not | player | A Leaf switch that defaults to on; always on here |
| 0103 | SparklyPaper-Optimize-canSee-checks | tracker |  |
| 0104 | Polpot-Make-egg-and-snowball-can-knockback-player | - | Gameplay or admin feature, not performance |
| 0105 | Remove-useless-creating-stats-json-bases-on-player-n | player |  |
| 0106 | Improve-Purpur-AFK-system | - | Gameplay or admin feature, not performance |
| 0107 | Virtual-thread-support-for-chat-executor | - | Needs a JVM feature we don't run (SIMD, virtual threads, io_uring) |
| 0108 | Virtual-thread-support-for-download-pool | - | Needs a JVM feature we don't run (SIMD, virtual threads, io_uring) |
| 0109 | Mirai-Configurable-chat-message-signatures | - | Gameplay or admin feature, not performance |
| 0110 | Matter-Secure-Seed | - | Gameplay or admin feature, not performance |
| 0111 | Matter-Secure-Seed-command | - | Gameplay or admin feature, not performance |
| 0112 | Faster-random-generator | - | Leaf feature that was off in production |
| 0113 | Don-t-save-primed-tnt-entity | - | Gameplay or admin feature, not performance |
| 0114 | Don-t-save-falling-block-entity | - | Gameplay or admin feature, not performance |
| 0115 | Configurable-connection-message | - | Gameplay or admin feature, not performance |
| 0116 | Configurable-unknown-command-message | - | Gameplay or admin feature, not performance |
| 0117 | Remove-stream-in-BlockBehaviour-cache-blockstate | gen | `Cache.largeCollisionShape` loses `final` here, as `leaf.at` has it |
| 0118 | Remove-stream-in-entity-visible-effects-filter | player |  |
| 0119 | Remove-stream-and-double-iteration-in-enough-deep-sl | player |  |
| 0120 | Remove-stream-in-trial-spawner-ticking | world |  |
| 0121 | Remove-stream-in-BehaviorUtils | world |  |
| 0122 | Remove-stream-in-YieldJobSite | world |  |
| 0123 | Remove-stream-in-PlayerSensor | world |  |
| 0124 | Remove-stream-in-GolemSensor | world |  |
| 0125 | Remove-stream-in-GateBehavior | world |  |
| 0126 | Remove-stream-in-matchingSlot | player | 26.4: `EquipmentSlotGroup` builds its codec from the enum itself, so only the cached array is added |
| 0127 | Remove-stream-in-villagers | world |  |
| 0128 | Remove-stream-on-updateConnectedPlayersWithinRange | world |  |
| 0129 | Remove-stream-on-PlayerDetector | world |  |
| 0130 | Remove-stream-in-MobSensor | world |  |
| 0131 | Remove-stream-in-TemptingSensor | world |  |
| 0132 | Remove-stream-in-CraftWorld-spawnParticle | player |  |
| 0133 | Replace-Entity-active-effects-map-with-optimized-col | - | Not ported: Leaf's own patch leaves the change commented out; it adds only comments |
| 0134 | Replace-criterion-map-with-optimized-collection | player |  |
| 0135 | Replace-brain-with-optimized-collection | world |  |
| 0136 | Use-caffeine-cache-for-kickPermission-instead-of-usi | - | Needs Caffeine, which Purpur doesn't ship |
| 0137 | Fix-MC-65198 | - | Bug fix, not performance |
| 0138 | Fix-MC-200418 | - | Bug fix, not performance |
| 0139 | Fix-MC-223153 | - | Bug fix, not performance |
| 0140 | Fix-MC-270656 | - | Bug fix, not performance |
| 0141 | Fix-MC-299642 | - | Bug fix, not performance |
| 0142 | Fix-MC-152094 | - | Bug fix, not performance |
| 0143 | Configurable-player-knockback-zombie | - | Gameplay or admin feature, not performance |
| 0144 | Paper-PR-Prevent-zombie-reinforcements-loading-chunk | - | Bug fix, not performance |
| 0145 | Paper-PR-Fix-some-beacon-event-issues | - | Bug fix, not performance |
| 0146 | Dont-send-useless-entity-packets | - | Leaf feature that was off in production |
| 0147 | optimize-attribute | player | Combat-adjacent: attribute modifiers are stored in arrays. The helper's activity table belongs to a patch of the `world` group and is left out until then |
| 0148 | Nitori-Async-playerdata-saving | - | Leaf feature that was off in production |
| 0149 | Optimize-nearby-alive-players-for-spawning | 1a |  |
| 0150 | Cache-blockstate-cache-array | player | 26.4: `largeCollisionShape` stays final |
| 0151 | Optimize-Entity-distanceToSqr | player | JVM flag: `-Drevival.enable-fma=true` |
| 0152 | EMC-Don-t-use-snapshots-for-TileEntity-getOwner | - | Leaf feature that was off in production; it also changes what `getState()` returns to plugins |
| 0153 | Cache-tile-entity-position | world |  |
| 0154 | C2ME-Reduce-Allocations | - | Not ported: its one hunk reuses the BitSet that ore placement allocated; 26.4 rewrote ore placement without it |
| 0155 | Lithium-fast-util | player |  |
| 0156 | Lithium-cached-iterate-outwards | world |  |
| 0157 | Use-faster-and-thread-safe-ban-list-date-format-pars | player | `BanListEntry.DATE_FORMAT` is gone, as on Leaf; `BanDateTest` reads dates in vanilla's format |
| 0158 | Cache-chunk-key | player |  |
| 0159 | Configurable-tripwire-dupe | - | Gameplay or admin feature, not performance |
| 0160 | Paper-PR-Fix-MC-117075-Block-Entities-Unload-Lag-Spi | world |  |
| 0161 | Sepals-Rearrange-the-attackable-conditions | world |  |
| 0162 | SparklyPaper-Skip-dirty-stats-copy-when-requesting-p | - | Not ported: Minecraft 26.4 already sends the dirty stats without copying them |
| 0163 | SparklyPaper-Reset-dirty-flag-when-loading-maps-from | world |  |
| 0164 | Optimize-checking-nearby-players-for-spawning | 1a |  |
| 0165 | Optimize-baby-villager-sensor | world | `NearestVisibleLivingEntities.nearbyEntities` and `lineOfSightTest` are made public here, as `leaf.at` has them |
| 0166 | Only-player-pushable | - | Gameplay or admin feature, not performance |
| 0167 | Remove-iterators-from-Inventory | player |  |
| 0168 | optimize-mob-despawn | 1a | Switch: `optimize-mob-despawn`. `Entity.position` and `LivingEntity.noActionTime` are made public here (Leaf: `leaf.at`) |
| 0169 | Slightly-optimise-getNearestPlayer | 1a |  |
| 0170 | Bulk-writes-to-writeLongArray-during-chunk-loading | player |  |
| 0171 | Improve-sorting-in-SortedArraySet | world |  |
| 0172 | Rewrite-ClientboundLightUpdatePacketData | player |  |
| 0173 | Spawner-Configurations | - | Gameplay or admin feature, not performance |
| 0174 | SparklyPaper-Parallel-world-ticking | - | Parallel world ticking, pinned off in production |
| 0175 | SparklyPaper-Track-each-world-MSPT | - | Leaf feature that was off in production |
| 0176 | Paper-PR-Fix-cancelled-Projectile-Events-still-consu | fix | A cancelled bow or crossbow shot keeps its arrow. Widens `CrossbowItem.getShotPitch` |
| 0177 | Optimize-SetLookAndInteract-and-NearestVisibleLiving | world |  |
| 0178 | rewrite-InsideBrownianWalk | world |  |
| 0179 | Use-BFS-on-getSlopeDistance | world | 26.4: `canPassThrough` no longer takes the fluid |
| 0180 | Paper-PR-Throttle-failed-spawn-attempts | 1a | Paper's `spawning-throttle` world setting, off unless set. 0208 and 0210 build on it. 26.4: the plugin-compatibility constructor of `SerializableChunkData` takes the new record components; Leaf's Secure Seed lines are left out |
| 0181 | Improve-BlockEntity-ticking-isRemoved-check | world |  |
| 0182 | Raytrace-AntiXray-SDK-integration | - | Gameplay or admin feature, not performance |
| 0183 | Optimize-ContextMap.create | world |  |
| 0184 | Use-direct-iteration-on-Sensing.tick | world |  |
| 0185 | Optimise-non-flush-packet-sending | - | Leaf feature that was off in production |
| 0186 | Null-handling-on-MultifaceSpreader | - | Bug fix, not performance |
| 0187 | Optimize-ThreadedTicketLevelPropagator | player |  |
| 0188 | Optimise-MobEffectUtil-getDigSpeedAmplification | player |  |
| 0189 | Optimise-chunkUnloads | world |  |
| 0190 | Optimize-BlockEntityType-isValid | world |  |
| 0191 | Paper-PR-Add-ticket-on-player-join-to-avoid-chunk-lo | player | Changes behaviour: a joining player holds a chunk ticket until loaded |
| 0192 | Sakura-Optimise-check-inside-blocks-and-traverse-blo | player | 26.4: `Math.clamp` where `Mth.clamp` was |
| 0193 | Sakura-copy-EntityList-implementation-to-BasicEntity | world |  |
| 0194 | Protocol-Core | - | Gameplay or admin feature, not performance |
| 0195 | Async-switch-connection-state | - | Leaf feature that was off in production |
| 0196 | Optimize-BlockEntities-tickersInLevel | 1b | Switch: `optimize-block-entities`. 26.4: the map it replaces is `new HashMap<>()` |
| 0197 | Pluto-Check-if-the-cactus-can-even-survive-being-pla | - | Leaf feature that was off in production |
| 0198 | Only-tick-items-at-hand | - | Leaf feature that was off in production |
| 0199 | Optimise-player-movement-checks | 1b | Switch: `optimize-player-movement`. Skips the server-side sneak edge check. The Gale lines around its one changed line belong to 0014 and arrive with the `player` group |
| 0200 | Add-configurable-death-item-drop-knockback-settings | - | Gameplay or admin feature, not performance |
| 0201 | Optimize-getScaledTrackingDistance | tracker |  |
| 0202 | Optimize-SynchedEntityData-packDirty | tracker |  |
| 0203 | Cache-block-state-tags | player | `FlowingFluid.canHoldAnyFluid` is made public here (Leaf: `leaf.at`) |
| 0204 | optimize-getEntityStatus | world |  |
| 0205 | Rail-Optimization-optimized-PoweredRailBlock-logic | - | Leaf feature that was off in production |
| 0206 | optimise-ChunkGenerator-getMobsAt | 1a | 26.4: a missing structure start is `null`, there is no `isValid()` |
| 0207 | cache-biome-for-mob-spawning-and-advancements | - | Leaf feature that was off in production; 0208 falls back to the normal biome lookup |
| 0208 | optimize-mob-spawning | 1a | Switch: `optimize-mob-spawning`. 26.4: `null` structure starts as in 0206; the cache-biome branch is left out with 0207 |
| 0209 | optimize-structure-map | world |  |
| 0210 | throttle-mob-spawning | 1a | Switch: `throttle-mob-spawning` |
| 0211 | Add-BlockExplosionHitEvent | - | Gameplay or admin feature, not performance |
| 0212 | Old-Blast-Protection-explosion-knockback | - | Gameplay or admin feature, not performance |
| 0213 | Use-UUID-for-cure-reputation | - | Gameplay or admin feature, not performance |
| 0214 | Fix-crash-during-parsing-unknown-command-message | - | Bug fix, not performance |
| 0215 | optimize-random-tick | 1b | Switch: `optimize-random-tick`. Its helper leaves out two Leaf settings we don't port: `ice-and-snow-chance` (vanilla's 48 is used) and `reuse-random-ticking-blockpos` |
| 0216 | cache-biome-zoom-seed | - | Not ported: 26.4 no longer hashes the seed in the three places the patch cached it (the spawn packet and the world generation region dropped it) |
| 0217 | Replace-EntitySelectorOptions-map-with-optimized-col | gen |  |
| 0218 | optimize-no-action-time | - | Leaf feature that was off in production |
| 0219 | optimize-waypoint | - | Leaf feature that was off in production |
| 0220 | Paw-optimization | player | 26.4 rewrote FrostedIceBlock, TreeFeature.updateLeaves and the desert pyramid sand list, which already do what its hunks there did; those three are left as 26.4 has them. Removes Paper's detailed watchdog bookkeeping around entity and connection ticks, as on Leaf. `Direction.VALUES` is made public here (Leaf: `leaf.at`) |
| 0221 | Skip-inactive-entity-for-execute | - | Leaf feature that was off in production |
| 0222 | Optimise-getEntities | player |  |
| 0223 | Re-route-SetClosestHomeAsWalkTarget-s-poi-finding-to | world | 26.4: `PoiTypeIds.HOME`. The async pathfinding lines around it come with 1d |
| 0224 | optimize-checkInsideBlocks-calls | player | 26.4: keeps the `BooleanSupplier` form of `onInsideBlock` and the fluid interaction object |
| 0225 | Do-not-create-fire-if-explosion-was-cancelled | - | Bug fix, not performance |
| 0226 | Skip-BlockPhysicsEvent-if-no-listeners | world |  |
| 0227 | Lithium-equipment-tracking | player | Masking-adjacent: equipment change detection. `ArmorStand.noTickEquipmentDirty` is made public here (Leaf: `leaf.at`) |
| 0228 | Add-io_uring-support | - | Needs a JVM feature we don't run (SIMD, virtual threads, io_uring) |
| 0229 | Paper-PR-Optimise-temptation-lookups | world |  |
| 0230 | Paper-PR-Optimise-temptation-lookups-changes | world |  |
| 0231 | Paper-PR-Fix-cancelled-rooted-dirt-drops-being-duped | - | Bug fix, not performance |
| 0232 | Lithium-combined-heightmap-update | world |  |
| 0233 | Skip-PreCreatureSpawnEvent-if-no-listeners | world |  |
| 0234 | optimize-goal-selector | world |  |
| 0235 | thread-unsafe-chunk-map | 1a | The mob spawning helper reads this chunk map, so it lands with 1a. `ServerChunkCache.mainThread` is made public here (Leaf: `leaf.at`); the parallel-world-ticking hunks are left out |
| 0236 | optimize-SimpleBitStorage-object-layout | player |  |
| 0237 | optimize-get-chunk | player |  |
| 0238 | remove-shouldTickBlocksAt-check | world |  |
| 0239 | optimize-PalettedContainer-get | player |  |
| 0240 | optimize-LevelChunk-getBlockStateFinal | player |  |
| 0241 | Pluto-don-t-load-chunks-to-spread-grass | world | Changes behaviour: grass and mycelium don't spread into a chunk that isn't loaded |
| 0242 | optimize-fluid-state-access | player |  |
| 0243 | optimize-applyMovementEmissionAndPlaySound | player |  |
| 0244 | optimize-isStateClimbable | player |  |
| 0245 | optimize-getOnPos | player |  |
| 0246 | optimize-collision-shape | player |  |
| 0247 | cache-collision-list | player |  |
| 0248 | fast-bit-radix-sort | world |  |
| 0249 | optimize-tickEffects | player |  |
| 0250 | Pluto-Expose-Direction-Plane-s-faces | world | 26.4 rewrote the desert sound check without the loop, so that hunk is left out |
| 0251 | Pluto-reduce-allocation | world |  |
| 0252 | Only-update-frozen-ticks-if-changed | player | 26.4: around the rewritten freeze condition |
| 0253 | Prevent-executing-commands-if-server-stopped | - | Bug fix, not performance |
| 0254 | optimize-canHoldAnyFluid | world | 26.4: `canHoldFluid` takes the `FluidState` |
| 0255 | Multithreaded-Tracker | - | Leaf's async entity tracker, pinned off in production: knockback packets must stay on the main thread |
| 0256 | optimize-collidedAlongVector | player | 26.4: Leaf's overloads call the `BooleanSupplier` form of `onInsideBlock` |
| 0257 | Rewrite-entity-despawn-time | fix | Paper's `despawn-time` counts ticks an entity was loaded but not ticked. Leaf 26.3 put the whole patch behind its experimental `proactive-weak-loading-despawn` (off by default); on Leaf 26.2, which production ran, only the sweep of weak-loaded entities was optional. Ported as 26.2 had it: the counting is always on and the sweep is left out |
| 0258 | Cache-world-border | player |  |
| 0259 | Optimize-PatchedDataComponentMap-equals | player |  |
| 0260 | optimize-movement-vector-normalization | - | Not ported: 26.4 removed the fall-distance ray cast in Entity.move that it sped up |
| 0261 | Reduce-optimiseRandomTick-new-BlockPos-instance-crea | - | Leaf feature that was off in production |
| 0262 | configurable-goal-update-interval | - | Gameplay or admin feature, not performance |
| 0263 | Prevent-entities-from-moving-into-weak-loaded-chunks | - | Leaf feature that was off in production |
| 0264 | Don-t-load-POI-for-competitor-scan | world | Changes behaviour: the scan skips a job site whose POI data isn't loaded |
| 0265 | optimize-PathNavigation-followThePath | 1d | 26.4: the node is advanced with `advancePath()`, which also restarts the stuck check |
| 0266 | reduce-enchantment-allocations | player |  |
| 0267 | Reduce-AbstractContainerMenu-allocations | player |  |
| 0268 | Optimize-map-lookups-with-isEmpty-check | player |  |
| 0269 | Filter-ClientboundSetEntityMotionPacket | - | Leaf feature that was off in production |
| 0270 | Disable-Useless-Particles | - | Leaf feature that was off in production |
| 0271 | Optimize-pushable-selector | player |  |
| 0272 | Optimize-respawn-anchor-explosion | world |  |
| 0273 | Skip-VehicleEntityCollisionEvent-if-no-listeners | world |  |
| 0274 | Cache-identifier-toString-and-hash | player |  |
| 0275 | Fix-MC-301114-Combat-Tracker-memory-leak | - | Leaf feature that was off in production (combat tracker entry cap) |
| 0276 | Improve-Purpur-JS-expression-evaluation | - | Gameplay or admin feature, not performance |
| 0277 | configurable-ice-and-snow-tick-chance | - | Gameplay or admin feature, not performance |
| 0278 | fix-skeleton-horse-trap-NPE | - | Bug fix, not performance |
| 0279 | Skip-item-merge-checks-for-full-stacks | world |  |
| 0280 | disable-world-data-saving | - | Gameplay or admin feature, not performance |
| 0281 | Replace-entity-equipment-items-to-array | player | Masking-adjacent: equipment stored in an array |
| 0282 | Leaves-Lithium-Sleeping-Block-Entity | - | Leaf feature that was off in production |
| 0283 | fixup-Leaves-Lithium-Sleeping-Block-Entity | - | Leaf feature that was off in production |
| 0284 | Leaves-Vanilla-hopper | - | Gameplay or admin feature, not performance |
| 0285 | Reduce-debug-subscribers-overhead | player | JVM flag: `-Drevival.disable-vanilla-debug-feature=true` (Leaf: `-DLeaf.disable-vanilla-debug-feature`). Changes behaviour with the flag off too: debug subscriptions are refreshed every 20 ticks, not every tick |
| 0286 | Pre-authenticate-event | - | Gameplay or admin feature, not performance |
| 0287 | Optimize-getLeashHolder | world |  |
| 0288 | reduce-computeSpeed-Vec3-allocations | player |  |
| 0289 | Cache-XP-orb-merge-parameters | world |  |
| 0290 | Short-circuit-isOnFire-checks | player |  |
| 0291 | optimize-ClientboundCommandsPacket-enumerateNodes | player |  |
| 0292 | Replace-entity-tracker-by-fluid-map | - | Not ported: 26.4 rewrote EntityFluidInteraction around a list of trackers; the map keyed by fluid tag that it replaced is gone |
| 0293 | Short-circuit-InventoryChangeTrigger-without-listene | player |  |
| 0294 | optimize-PathNavigation-shouldRecomputePath | 1d |  |
| 0295 | Optimize-PoiAccess-visited-section-tracking | world |  |
| 0296 | optimize-entity-activation | 1c | Switch: `optimize-entity-activation`. 26.4: activation ranges and the spectator option come from Paper's world config, not Spigot's, in the patch and in its helper. The wake-up variance and parallel-world-ticking lines around its hunks belong to patches we don't port |
| 0297 | Leaves-Fork-cache-item-max-stack-size | player |  |
| 0298 | Replace-ServerClockManager-map-with-optimized-collec | world |  |
| 0299 | Avoid-registry-access-lookup-on-every-random-tick | 1b |  |
| 0300 | Skip-firing-GenericGameEvent-if-no-listeners | world |  |
| 0301 | Limit-pushable-entity-queries | player | Combat-adjacent: entity pushing and cramming, same rules, the search stops once it has enough entities. Without the branch for Leaf's only-player-pushable option and the parallel-world-ticking thread check, which are not ported. 26.4: `Math.clamp` where `Mth.clamp` was |
| 0302 | Lithium-Cache-retracting-piston-collision-shapes | world |  |
| 0303 | Lithium-optimize-non-POI-block-searches | world |  |
| 0304 | Configurable-locator-bar-max-distance | - | Gameplay or admin feature, not performance |
| 0305 | reduce-PalettedContainer-lookup-in-collisions | player |  |
| 0306 | Move-ClientboundCommandsPacket-creation-off-the-main | - | Not ported: 26.4 rebuilt command sending around SuggestionBox, and the patch moves work to another thread with no switch; it runs once per join, not per tick |
| 0307 | Lithium-Reduce-Brain-memories-lookup | world |  |
| 0308 | Optimize-SpreadingSnowyBlock-light-retrieval | world |  |
| 0309 | Use-legacy-tracker-ticking | - | Leaf feature that was off in production |
| 0310 | Optimize-chunk-packet-construction | player |  |
| 0311 | GUI-theme | - | Leaf branding, config or commands |
| 0312 | propagate-block-destruction-cancellation | - | Gameplay or admin feature, not performance |
| 0313 | Fix-MC-157589 | - | Bug fix, not performance |
| 0314 | allow-non-ascii-character-in-unquoted-string-of-comm | - | Gameplay or admin feature, not performance |

## Paper-server patches

| Leaf | Patch | Group | Notes |
|---|---|---|---|
| 0001 | Purpur-Server-Paper-Changes | - | Purpur's own patch |
| 0002 | Rebrand | - | Leaf branding, config or commands |
| 0003 | Gale-metrics | - | Leaf branding, config or commands |
| 0004 | Gale-semantic-version | - | Leaf branding, config or commands |
| 0005 | Gale-configuration | - | Leaf branding, config or commands |
| 0006 | Set-Gale-permissions-root | - | Leaf branding, config or commands |
| 0007 | Leaf-Commands | - | Leaf branding, config or commands |
| 0008 | Leaf-JUnit-test-suite | - | Tests and tooling |
| 0009 | Simpler-ShapelessRecipe-comparison-for-vanilla | world |  |
| 0010 | Print-stack-trace-for-plugins-not-shutting-down-task | - | Tests and tooling |
| 0011 | SIMD-support | - | Needs a JVM feature we don't run (SIMD, virtual threads, io_uring) |
| 0012 | Make-book-writing-configurable | - | Gameplay or admin feature, not performance |
| 0013 | Do-not-log-legacy-Material-initialization | - | Logging option |
| 0014 | Do-not-log-Not-Secure-marker | - | Logging option |
| 0015 | Reduce-array-allocations | player |  |
| 0016 | CraftBukkit-UUID-to-world-map | world |  |
| 0017 | Specific-interval-TPS-API | - | Gameplay or admin feature, not performance |
| 0018 | 5-second-TPS-average | - | Gameplay or admin feature, not performance |
| 0019 | Including-5s-in-getTPS | - | Gameplay or admin feature, not performance |
| 0020 | Last-tick-time-API | - | Gameplay or admin feature, not performance |
| 0021 | Show-last-tick-time-in-tps-command | - | Gameplay or admin feature, not performance |
| 0022 | Pre-compute-VarLong-sizes | player | Its test (`VarIntLongTest`) carries our test tag in place of Leaf's and runs with `runRevivalTests` |
| 0023 | Optimize-VarInt-write-and-VarLong-write | player |  |
| 0024 | Virtual-thread-support | - | Needs a JVM feature we don't run (SIMD, virtual threads, io_uring) |
| 0025 | Virtual-thread-support-for-chat-executor | - | Needs a JVM feature we don't run (SIMD, virtual threads, io_uring) |
| 0026 | Virtual-thread-support-for-bukkit-async-scheduler | - | Needs a JVM feature we don't run (SIMD, virtual threads, io_uring) |
| 0027 | Virtual-thread-support-for-folia-async-scheduler | - | Needs a JVM feature we don't run (SIMD, virtual threads, io_uring) |
| 0028 | Remove-Timings | - | Removes the Timings API |
| 0029 | Slice-Smooth-Teleports | - | Gameplay or admin feature, not performance |
| 0030 | Skip-event-if-no-listeners | player |  |
| 0031 | SparklyPaper-Optimize-canSee-checks | tracker |  |
| 0032 | Don-t-throw-exception-on-missing-ResourceKey-value | - | Bug fix, not performance |
| 0033 | Mirai-Configurable-chat-message-signatures | - | Gameplay or admin feature, not performance |
| 0034 | Matter-Secure-Seed | - | Gameplay or admin feature, not performance |
| 0035 | Faster-random-generator | - | Leaf feature that was off in production |
| 0036 | Configurable-unknown-command-message | - | Gameplay or admin feature, not performance |
| 0037 | Replace-world-map-with-optimized-collection | world |  |
| 0038 | Cache-CraftEntityType-minecraftToBukkit-convert | world | A Leaf switch that defaults to on; always on here |
| 0039 | Multithreaded-Tracker | - | Leaf feature that was off in production |
| 0040 | EMC-Don-t-use-snapshots-for-acquiring-blockstate | - | Leaf feature that was off in production; it also changes what `getState()` returns to plugins |
| 0041 | Faster-CraftServer-getworlds-list-creation | player |  |
| 0042 | Cache-chunk-key | player |  |
| 0043 | PlayerInventoryOverflowEvent | - | Gameplay or admin feature, not performance |
| 0044 | Paper-PR-Fix-MC-117075-Block-Entities-Unload-Lag-Spi | world | Its `BlockEntityTickersListTest` runs in our test suite, tagged `@RevivalTest` in place of Leaf's `@LeafTest` |
| 0045 | SparklyPaper-Parallel-world-ticking | - | Leaf feature that was off in production |
| 0046 | Fish-Parallel-World-Ticking-API | - | Leaf feature that was off in production |
| 0047 | Paper-PR-Throttle-failed-spawn-attempts | 1a |  |
| 0048 | Async-playerdata-saving | - | Leaf feature that was off in production |
| 0049 | Optimise-player-movement-checks | 1b |  |
| 0050 | optimise-ReferenceList | player |  |
| 0051 | cache-getBiome | - | Not ported: goes with Minecraft patch 0207 (cache biome), which is not ported |
| 0052 | Dump-pwt-thread | - | Leaf feature that was off in production |
| 0053 | Paw-optimization | player |  |
| 0054 | optimize-despawn | 1a | Applied onto 26.4's rewritten `WorldConfiguration.Spawning` |
| 0055 | optimize-mob-spawning | 1a | 26.4 has no server-wide spawn limits, so only `CraftWorld`'s map becomes an array |
| 0056 | Remove-stream-in-CraftWorld-spawnParticle | player |  |
| 0057 | Configurable-vanilla-username-check | - | Gameplay or admin feature, not performance |
| 0058 | Fix-paper-tests | - | Tests and tooling |
| 0059 | Better-spark-integration | - | Tests and tooling |
| 0060 | Leaf-Test-Async-Executor | - | Tests and tooling |
| 0061 | Use-optimized-collections-in-CB-classes | player |  |
| 0062 | Create-tag-instance-for-pdc-view-only-when-necessary | player |  |
| 0063 | Optimize-block-entities-count | 1b | With the switch on, `World#getTileEntityCount()` counts ticking block entities only |
| 0064 | Forge-like-startup-world-migration | - | Gameplay or admin feature, not performance |
| 0065 | cache-biome-zoom-seed | - | Not ported: goes with Minecraft patch 0216, which 26.4 leaves nothing to do for |
| 0066 | Fix-Pufferfish-and-Purpur-patches | - | Bug fix, not performance |
| 0067 | GUI-theme | - | Leaf branding, config or commands |
| 0068 | propagate-block-destruction-cancellation | - | Gameplay or admin feature, not performance |
| 0069 | Petal-Async-Pathfinding | 1d |  |

## API patches

| Leaf | Patch | Group | Notes |
|---|---|---|---|
| 0001 | Purpur-API-Changes | - | Purpur's own patch |
| 0002 | Rebrand | - | Leaf branding, config or commands |
| 0003 | Gale-configuration | - | Leaf branding, config or commands |
| 0004 | SIMD-support | - | Needs a JVM feature we don't run (SIMD, virtual threads, io_uring) |
| 0005 | Do-not-log-plugin-library-loads | - | Logging option |
| 0006 | Player-canSee-by-entity-UUID | - | API only Leaf's own tracker code used |
| 0007 | Specific-interval-TPS-API | - | Gameplay or admin feature, not performance |
| 0008 | 5-second-TPS-average | - | Gameplay or admin feature, not performance |
| 0009 | Last-tick-time-API | - | Gameplay or admin feature, not performance |
| 0010 | Pufferfish-Sentry | - | Gameplay or admin feature, not performance |
| 0011 | Remove-Timings | - | Removes the Timings API |
| 0012 | Slice-Smooth-Teleports | - | Gameplay or admin feature, not performance |
| 0013 | Better-warning-message-for-discouraging-Maven-Centra | - | Logging option |
| 0014 | Configurable-LibraryLoader-maven-repos | - | Gameplay or admin feature, not performance |
| 0015 | PlayerInventoryOverflowEvent | - | Gameplay or admin feature, not performance |
| 0016 | Raytrace-AntiXray-SDK-integration | - | Gameplay or admin feature, not performance |
| 0017 | Fish-Parallel-World-Ticking-API | - | Leaf feature that was off in production |
| 0018 | Disable-yaml-duplicate-keys-warning-by-default | - | Logging option |
| 0019 | Cache-namespacedKey-toString-and-hash | player |  |
| 0020 | Fix-paper-tests | - | Tests and tooling |
| 0021 | Replace-data-maps-with-optimized-collection | player |  |
| 0022 | Avoid-regex-in-Material-matchMaterial | gen |  |
