# RevivalPaper

RevivalPaper is HCF Revival's Minecraft server: a fork of [Purpur](https://github.com/PurpurMC/Purpur)
(Paper → Purpur) that plays **1.7.10 PvP on a modern 26.x server**.

A hit with a legacy weapon (every sword, by default) uses 1.7.10 damage, knockback, sprint, armor and hit
cadence. Everything else (axes, maces, spears, fists, mobs hitting players, movement validation and the
plugin API) stays vanilla 26.x. All of it is configured in one file, `revival.yml`.

| | |
|---|---|
| Minecraft | 26.4 |
| Java | 25 |
| Branch | `ver/26.4` |
| Upstream | Purpur `ver/26.4` at [`5b02f8e7`](https://github.com/PurpurMC/Purpur/commit/5b02f8e772932c6f9c37543ce15d8c9dc60f621d), on Paper [`d4dd350f`](https://github.com/PaperMC/Paper/commit/d4dd350f66a5873a8105dacbf086fcec0021d44c) |
| Downloads | [Releases](https://github.com/hcfrevival/RevivalPaper/releases) (`revivalpaper-26.4-<commit>.jar`). 26.2 jars are on [RevivalPaper-Legacy](https://github.com/hcfrevival/RevivalPaper-Legacy/releases) |
| Brand | `hcfrevival:revivalpaper` (`Bukkit.getName()` is `RevivalPaper`) |

> [!IMPORTANT]
> This repository replaced the Leaf-based fork, now
> [RevivalPaper-Legacy](https://github.com/hcfrevival/RevivalPaper-Legacy) (Minecraft 26.2), because Leaf has no
> 26.4 build. Legacy's combat and masking hooks are all here, with `revival.yml` and `/revival`, ender pearl
> momentum, and Leaf's performance work as switches under [`performance`](#performance). Moving a server from
> Legacy? Read [Upgrading from RevivalPaper-Legacy](#upgrading-from-revivalpaper-legacy) first: a world opened on
> 26.4 cannot be opened on 26.2 again.

> [!NOTE]
> Upstream is pinned to the commits in the table. We merge Purpur `ver/26.4` by hand, about once a week, and
> update the table in the same pull request. No job syncs it: Paper 26.4 is still experimental, so each bump is
> built and tested first.

## Contents

- [What RevivalPaper changes](#what-revivalpaper-changes)
- [Configuration](#configuration)
- [Commands and permissions](#commands-and-permissions)
- [Plugin API](#plugin-api)
- [Project setup](#project-setup)
- [Releases](#releases)
- [Upgrading from RevivalPaper-Legacy](#upgrading-from-revivalpaper-legacy)
- [Repository layout](#repository-layout)
- [Contributing](#contributing)
- [Credits and license](#credits-and-license)

## What RevivalPaper changes

Each mechanic is one patch numbered from `1000`, so our patches apply after all of Purpur's. The patches only
call into plain Java under `gg.hcfr.revival`, where the logic is unit tested.

| Mechanic | What a player sees | Patch |
|---|---|---|
| Config | `revival.yml` loads at startup next to `paper-global.yml` and `purpur.yml`; `/revival` is registered. | `1000-RevivalPaper-config` |
| Attack damage | 1.7.10 sword damage (wood/gold 5, stone/copper 6, iron 7, diamond 8, netherite 9, the player's base 1 included), 1.7 Sharpness (+1.25 per level), Strength and Weakness, 1.5× falling crits, no sweep. | `1001-Legacy-attack-damage` |
| Knockback engine | A legacy hit knocks like 1.7.10 from the world's knockback profile, base and extra knock in one event. | `1002-Knockback-engine` |
| Consistent knockback | SportBukkit's 1.7.10 velocity fix: the victim is knocked from their 1.7 server-side motion and gets exactly one velocity packet per hit, so knockback doesn't depend on packet order. In water and lava that motion follows 1.7.10's liquid rules, so hits lift swimmers instead of pushing them down. With levitation or slow falling it follows 26.x's rules for those effects, so hits lift those players too. | `1003-Consistent-knockback` |
| Sprint | The sprint knock arms once per sprint start, so w-tapping matters as it did in 1.7. Legacy hits never clear the attacker's sprint flag (modern clients would latch sprint off). | `1004-Sprint` |
| Damage immunity and defence | 1.7.10 armor (4% per point, no toughness) and Protection (rolled once per hit) inside CraftBukkit's damage modifiers. A sprint hit that overflows the victim's damage window still adds its extra knock to their server motion but sends no packet, as 1.7.10 did. | `1005-Damage-immunity-and-defence` |
| Hit registration | No attack cooldown bar while a legacy weapon is held (a transient attack-speed modifier); optional cap on attacks per tick. | `1006-Hit-registration` |
| Live profiles | Knockback profiles edited in game, per-world and per-player profiles, and the plugin events below. | `1007-Live-profiles` |
| Projectiles | 1.7 rod, bow, snowball and egg hits, and 26.x's ice ball: 0-damage hits land on players, knock comes from the shooter with Punch folded in, rods hit on impact, cast and fall like 1.7 and reel with the 1.7 pull. | `1008-Projectiles` |
| Sword blocking | Right click with a sword blocks like 1.7: a blocked hit takes (damage + 1) × 0.5 and full knockback. Clients see the sword as "edible" with the block animation, so the block starts instantly and block-hitting stays fluid; the server's own item is untouched. | `1009-Sword-blocking` |
| Damage windows | Melee, projectile, mob and other damage each get their own damage window, so a sword combo no longer swallows fire, poison, arrows or mob hits. | `1010-Damage-windows` |
| Player obfuscator | A sneaking or invisible player that another player could not see through blocks is not sent to that client at all, so ESP and x-ray cheats have nothing to draw. The tab list is untouched, and everyone else keeps vanilla tracking (nametags through walls included). Off by default. | `1011-Player-obfuscator` and paper `1002-Player-obfuscator` |
| Jump knockback | Optional, off by default: a hit on a player who is in the air because they jumped has its push multiplied by the profile's `jump-horizontal`, so jumping into a fight no longer carries the jumper out of combo range. Players who were knocked up, are falling or are standing get the same knock as before. | `1012-Jump-knockback` |
| Quiet equipment updates | With Paper's item obfuscation on (`anticheat.obfuscation.items.enable-item-obfuscation`), a player's equipment change that other players would receive as the exact bytes they already have (lost durability, a smaller stack) is no longer sent to them, so its timing doesn't give away what obfuscation hides. Real changes, including elytra durability that Paper's default keeps visible, are sent as before. On by default; no effect while item obfuscation is off. | `1013-Quiet-equipment-updates` |
| Perception gate | Optional, off by default: a totem pop, eating and drinking, a thrown or splashing potion and a potion pickup are shown only to players who could see the player (or the splash) at that moment: within 8 blocks, or turned toward it (inside a 120 degree view) with a line of sight by the same test as the player obfuscator. Everyone else who would hear it still hears the sound, from a nearby point that doesn't follow the player, so it can't be traced to them. Anyone who can see it gets exactly the packets they got before. | `1014-Perception-gate` |
| Gated entities | With the perception gate on, a thrown potion and a dropped potion are sent only to players who could see them (a thrown potion as soon as it would come into view), and a thrown potion names its thrower only to players who could see the thrower. Anyone who can see them gets them as before. | `1015-Gated-entities` |
| Frozen view | Optional, off by default, with the perception gate on: for a player who can't see another player, that player's potions, golden apples and totem losses in hand, its eating or drinking pose and its effect particles stop updating, and are brought up to date just before the player comes into view, or just after the viewer turns toward it. Anyone who can see the player gets exactly what they got before. | `1016-Frozen-view` |
| Ender pearl momentum | Optional, off by default: an ender pearl's owner keeps their velocity through the teleport, as before Minecraft 26.3, instead of stopping dead. The teleport packet tells the client, so no client mod is needed. | `1017-Ender-pearl-momentum` |
| Nameplates | A plugin chooses the text above each player's head for each viewer, in as many lines as it likes. The text rides the player on the client, so it never lags behind and costs no packets while nothing changes, and it is sent and removed together with the player. Nothing changes until a plugin sets a provider. | `1018-Nameplates` |
| Name mask | Optional, off by default, with a nameplate provider set: every other player reaches a client under one shared name, so a cheat cannot match a player to a name or a team. The tab list, tab completion and the nameplates keep real names; skins stay. | `1019-Name-mask` |

Paper-side hooks are in `purpur-server/paper-patches/features/1000-RevivalPaper-config.patch` (the
`--revival-settings` startup option, `/reload` support, branding that still passes Purpur brand checks) and
`1001-Consistent-knockback.patch`.

Every hit still goes through Paper's attack handling (reach, world border, invalid targets), and the usual
events fire with correct values: `PrePlayerAttackEntityEvent`, `EntityDamageByEntityEvent`,
`EntityKnockbackByEntityEvent`, `PlayerVelocityEvent`, `PlayerToggleSprintEvent`. Plugins and anticheats see
different numbers, not different traffic.

Purpur's own options are unchanged.

## Configuration

`revival.yml` sits in the server folder next to `paper-global.yml` and `purpur.yml`. A different
path can be passed with `--revival-settings <file>`. The server writes the file with every default on first
start, and writes any missing key back on later starts. A `config-version: 1` file from RevivalPaper-Legacy keeps
every value it has and is stamped `2`: it gains the new keys with their defaults, and if it names no
`knockback-profile` it gets `legacy-1.7`, which is what version 1 used.

- `/revival reload` (or `/reload`) applies changes. A file that fails to parse is refused and the previous
  settings stay live; a value with the wrong type falls back to its default and is reported in the console
  and in the command output. A file that can't be parsed at startup stops the server.
- `/revival reload` is refused while `/revival kb` edits are unsaved, because a reload drops them: keep them with
  `/revival kb save`, or drop them with `/revival reload force`. `/reload` can't ask; it drops them and says so in
  the console.
- Values under `world-settings.default` apply to every world. To change one world, add
  `world-settings.<world name>` with only the keys that differ.
- Defaults reproduce 1.7.10, except the knockback profile: a world that names none uses `hcfr`, the numbers
  HCF Revival's live server runs. Set `knockback-profile: legacy-1.7` for 1.7.10's.
- No item is legacy by default. Mark the stacks that should fight like 1.7 (for example an arena's kit items), or list
  items in `weapons` (`["#minecraft:swords"]` makes every sword legacy, as on HCF Revival). The mark lives in the
  item's `custom_data`, so kits saved by a plugin keep it. Staff can give a marked item with
  `/give @s diamond_sword[custom_data={revival_legacy:{}}]`; plugins call `RevivalCombat.markLegacy`.

### `world-settings.<world>.legacy-combat`

| Key | Default | What it does |
|---|---|---|
| `enabled` | `true` | `false` turns legacy combat off in that world: every hit, block and projectile is 26.x. |
| `weapon-marker` | `revival_legacy` | A stack whose `custom_data` holds this key is a legacy weapon, whatever its item: `{revival_legacy:{}}`, or `{revival_legacy:{damage:10f}}` for its own total damage. `""` turns markers off. |
| `weapons` | `[]` | Items (`minecraft:stick`) and item tags (`#minecraft:swords`) that are always legacy, marked or not. HCF Revival lists `#minecraft:swords`. A listed item is decided without reading its components, so it costs nothing extra and uses its `weapon-damage` entry even when marked. |
| `weapon-damage` | wood 5, gold 5, stone 6, copper 6, iron 7, diamond 8, netherite 9 | Total 1.7 damage per weapon, the player's base 1 included. A listed weapon, or a marked one without its own `damage`, needs an entry here to be legacy. |
| `strength-multiplier-per-level` | `1.3` | Strength multiplies damage by `1 + this × level`. |
| `weakness-per-level` | `0.5` | Weakness subtracts `this × level` before Strength. |
| `sharpness-per-level` | `1.25` | Extra damage per Sharpness level. |
| `critical-multiplier` | `1.5` | Damage multiplier for a falling hit. |
| `sweep-attack` | `false` | Whether a legacy hit may sweep. |
| `attack-sounds` | `false` | Whether a legacy hit plays 26.x's strong, weak, knockback and no-damage attack sounds. The crit sound always plays. |
| `knockback-profile` | `hcfr` | The knockback profile this world uses (see below). |
| `legacy-armor` | `true` | 4% reduction per armor point, ignoring toughness. |
| `legacy-enchant-protection` | `true` | 1.7.10 Protection instead of 26.x's. |
| `randomize-protection` | `true` | Roll each hit's Protection between half and all of it, as 1.7.10 did. |
| `hide-cooldown-indicator` | `true` | No cooldown bar while a legacy weapon is held. |
| `max-attacks-per-tick` | `0` | Legacy attacks a player may land per tick; `0` is unlimited, as in 1.7.10. |
| `ender-pearl.keep-momentum` | `false` | An ender pearl's owner keeps their velocity through the teleport, as before Minecraft 26.3. Off is 26.4: the teleport resets it. Applies to every pearl that lands in the world, whatever its owner holds. |

### `world-settings.<world>.legacy-combat.projectiles`

| Key | Default | What it does |
|---|---|---|
| `enabled` | `true` | Every projectile toggle at once. |
| `knockback-profile` | `inherit` | Profile for projectile knock; `inherit` uses the shooter's melee profile. |
| `knockback-origin` | `shooter` | Knock away from the `shooter` (1.7.10) or along the `projectile`'s flight (26.x). |
| `shooters` / `victims` | `all` | `players` limits legacy projectiles to ones players shot / hits on players. |
| `zero-damage-hits` | `true` | 0-damage hits (rod, snowball, egg) land on players: knock, flash and open the damage window. For a legacy projectile this key alone decides. 26.x's own rule, that a snowball knocks a player, only applies to a snowball that is not legacy. |
| `arrow.enabled`, `arrow.launchers` | `true`, `["minecraft:bow"]` | Which launchers fire legacy arrows. |
| `arrow.punch-per-level`, `arrow.punch-vertical` | `0.6`, `0.1` | Horizontal push per Punch level and upward push from Punch. |
| `snowball.enabled`, `egg.enabled` | `true` | |
| `ice-ball.enabled` | `true` | 26.x's ice ball knocks like a legacy snowball and keeps its damage. |
| `fishing-rod.enabled` | `true` | |
| `fishing-rod.hit-on-impact` | `true` | The hook deals a 0-damage hit to what it lands on. |
| `fishing-rod.hook-only-if-hit` | `true` | The hook only attaches when that hit landed. |
| `fishing-rod.reel-pull-players` | `shadow` | `shadow` changes only the hooked player's 1.7 server motion (no visible pull); `vanilla` is 26.x's pull. |
| `fishing-rod.reel-pull-other` | `legacy` | 1.7.10 (`legacy`) or 26.x (`vanilla`) pull on hooked mobs. |
| `fishing-rod.reel-durability` | `3` | Rod durability used by reeling in a hooked entity. |
| `fishing-rod.cast-speed`, `fishing-rod.gravity` | `1.5`, `0.04` | 1.7 cast speed and bobber gravity. |
| `ender-pearl.enabled`, `ender-pearl.speed` | `true`, `1.5` | A player's ender pearl leaves like 1.7.10's: along the look at `speed`, with 1.7's spread and without the thrower's own movement, which 26.x adds. |
| `splash-potion.enabled`, `splash-potion.speed`, `splash-potion.pitch-offset` | `true`, `0.5`, `-20` | The same for a thrown potion (splash or lingering), aimed `pitch-offset` degrees (negative is up) above the look, as 1.7.10's. |

### `world-settings.<world>.legacy-combat.damage-windows`

26.x gives an entity one damage window: for its first half, damage no bigger than the last hit is dropped, so a
sword combo swallows fire, poison, drowning, arrows and mob hits. With this on, each kind of damage gets its own
window under the same rule: **melee** (player melee hits, plus `melee-projectiles`), **projectile** (arrows,
tridents, fireballs and other projectiles), **mob** (a mob's own hit) and **other** (fire, lava, poison, wither,
drowning, fall, explosions, thorns, splash harming and everything else; these share one window, as in 26.x).
Melee keeps the entity's real window, so the no-damage-ticks API and plugins that edit it work as before.

| Key | Default | What it does |
|---|---|---|
| `enabled` | `false` | Split the damage window into the four channels above. `false` keeps 26.x's single window. |
| `melee-projectiles` | `["minecraft:fishing_bobber", "minecraft:snowball", "minecraft:egg"]` | Projectiles, by entity id, that share the melee window, so 1.7 rod and snowball combos stay as they are. |
| `projectile-ticks`, `mob-ticks`, `other-ticks` | `-1` | Each channel's window length in ticks; `-1` uses the entity's own (its maximum no-damage ticks). |
| `environment-velocity` | `legacy` | When fire, poison, fall and other damage with no attacker sends a player the velocity packet every fresh hit sends (their server-side motion, which doesn't hold the knock they are flying on). `legacy`: only when 1.7.10's single window would have let the hit through, which is when no other channel's window is in its first half, so a tick during a combo never replaces a knock. It also waits while that motion can still hold the unsent push of an overflow hit (a stronger hit inside the window), so a tick never knocks. `always`: every time it lands, as 26.x does. `never`: that damage never touches a player's motion. |

### `sword-blocking`

| Key | Default | What it does |
|---|---|---|
| `enabled` | `true` | Right click blocks with a legacy weapon. |
| `client-decoration` | `true` | Send clients the "edible" sword so they show and predict the block. |
| `damage-offset`, `damage-factor` | `1.0`, `0.5` | A blocked hit takes `(damage + offset) × factor`. |
| `ignore-armor-bypassing-damage` | `true` | Blocking doesn't reduce damage that bypasses armor. |
| `use-speed-multiplier` | `0.2` | Movement speed while blocking (0 to 1). |
| `rearm-sprint-on-block` | `true` | Blocking re-arms the sprint knock, as releasing W would. |

### `player-obfuscator`

Server-side culling against ESP and x-ray. Every tick, each sneaking or invisible player casts cheap voxel rays from its
hitbox to every nearby viewer's eye (and third-person camera). A viewer with no line of sight for `hide-delay-ticks`
stops receiving that player's entity until a line clears, which reveals them at once; the tab list never changes.
Both players are extrapolated by `lead-ticks` of movement so a player rounding a corner is already on screen. Pairs are
re-tested every 2 ticks within 16 blocks, 3 within 32, 4 within 64 and 8 beyond, and every 8 ticks while the
line is clear. Only the viewers the tracker itself could pair are tested: those whose view distance covers the
player's chunk, within Paper's `entities.tracking-range.player` (capped by view distance, measured flat like the
tracker). That range defaults to 128 blocks, and the tracker and the obfuscator both do more work the larger it is:
on a server that expects crowds, set `entities.tracking-range.player: 64` in `config/paper-world-defaults.yml`. Non-sneaking visible
players are never culled, because vanilla shows their nametag through walls, and
neither are glowing players, riders, mounts or spectators; an invisible player stays sent to teammates whose team can
see friendly invisibles, as vanilla draws them. Viewers in creative or spectator mode and players with
`revival.obfuscator.bypass` (op by default) see everyone. Only full opaque cubes block sight, so glass,
leaves, slabs, stairs, doors and water are see-through; a sliver visible through a gap narrower than the nine sample
points can be missed until the eye itself gains line of sight.

| Key | Default | What it does |
|---|---|---|
| `enabled` | `false` | Turn the obfuscator on. |
| `hide-delay-ticks` | `10` | Consecutive occluded ticks before a player is withheld; a brief occlusion never despawns them. |
| `lead-ticks` | `6` | Ticks of movement both players are extrapolated by before testing. Keep it at 4 or more, the near re-test interval. |
| `camera-distance` | `4.0` | How far the third-person camera is assumed to reach behind and in front of a viewer, clipped once per tick for viewers someone is hiding from; `0` tests the eye only. |
| `block-checks-per-tick` | `8000` | Block lookups each sneaking or invisible player may spend per tick (about 0.1 ms); viewers past it are sent the player until a test can run, so nobody stays hidden on an old answer. `0` is no limit. |

### `equipment`

| Key | Default | What it does |
|---|---|---|
| `skip-identical-obfuscated-updates` | `true` | With Paper's item obfuscation on, leave out a player's equipment update when it would reach other players as the same bytes they already have. The change is still applied on the server and seen by the player themselves. |

### `perception-gate`

One-off events about a player reach every client nearby, through any number of blocks: the totem pop, eating and
drinking sounds and burps, a potion's throw sound and splash, and the pickup animation. With the gate on, a viewer gets
them exactly as before when it is the player, is in creative or spectator mode or has `revival.obfuscator.bypass`,
is within `near-radius`, or could see the player (for a splash, the particle cloud): it is turned toward it, within
`view-angle`, and has a line of sight by the player obfuscator's test (eyes, predicted eye and third-person camera,
using `player-obfuscator.lead-ticks` and `camera-distance`; the obfuscator itself doesn't need to be on). Otherwise:

- the totem pop and the splash particles aren't sent; the totem sound plays from a blurred point, and a splash is heard
  as just the glass breaking, from a blurred point too;
- every eating and drinking sound and burp (not only some foods, which would give the food away) plays from a blurred
  point;
- the pickup animation isn't shown; the item just disappears, as it would for a pickup out of view.

A blurred sound is the same sound, volume and pitch, from a point up to `sound-blur-radius` blocks away on each axis,
and up to 3 blocks up or down. The point stays put while the player stays in the same small area, changes every 10
seconds, and differs between listeners. A listener for whom that point is out of earshot hears nothing.

**Turned toward.** `view-angle` is the width of the view in degrees, half to each side of where the viewer faces. A
viewer is turned toward something when part of it is inside that angle around the viewer's yaw, whatever its pitch
(looking down to throw a potion doesn't turn a player away from the fight), or around its look direction (looking up a
cliff counts). So in the open, too, a client is only told what its player is turned toward: a viewer with its back to
a totem pop 10 blocks away gets the blurred sound and nothing else.

- It is judged from the eye, with the rotation the client reports. F5's front view and freelook mods count as not
  looking: the server can't tell which way a camera points.
- Nothing is predicted. A player who turns gets the next event, and is brought up to date on potions, dropped items
  and frozen view at their next check. A pop or splash that happened while it was turned away is not sent afterwards.
- The default `120` covers a 16:9 screen up to about FOV 80 (88 when looking level). On a wider FOV, or sprinting with
  Speed II, the outer few degrees of the screen are outside it; raise it if that matters more to you than what a
  client can read from the side.
- `0` turns the rule off and leaves only the line of sight.
- A client can still report a rotation it isn't drawing. That turns the player's head for everyone watching and its
  own aim with it, but the rule can't detect it.

Answers are cached per pair for the tick, so one event costs at most one test per viewer, and a viewer turned away
costs no line-of-sight test at all. `/revival status` shows the load; in an open fight, expect about two thirds of the
viewer decisions to be the hidden version.

| Key | Default | What it does |
|---|---|---|
| `enabled` | `false` | Turn the gate on. Off, every event is sent exactly as before. |
| `near-radius` | `8.0` | Viewers this close always get the real event, without a test. |
| `view-angle` | `120.0` | Past `near-radius`, a viewer gets the real event only for what it is turned toward: inside this many degrees in all, half to each side of where it faces (above). `0` is no facing rule; at most `360`. |
| `block-checks-per-tick` | `24000` | Block lookups the gate may spend per tick (per world thread). Past it there is no line-of-sight check, and viewers turned toward the player get the real event, so nobody misses one for lack of budget. `0` is no limit. |
| `totem-pop` | `true` | Gate the totem-of-undying pop. |
| `consume-sounds` | `true` | Gate every eating and drinking sound and burp. |
| `thrown-potions` | `true` | Gate the throw sound and splash of splash and lingering potions. |
| `unseen-sounds` | `blurred` | `blurred`: listeners who can't see the player hear a blurred sound. `none`: they hear nothing. |
| `sound-blur-radius` | `6.0` | How far a blurred sound can be from the player on each horizontal axis; at least `2.0`. |
| `unseen-splash` | `sound` | `sound`: listeners who can't see a splash hear only the glass break, from a blurred point. `none`: nothing. |
| `max-event-distance` | `32.0` | The totem pop and splash particles go no farther than this (clients draw no particles past 32 blocks). `0` is no cap. |
| `dropped-items.enabled` | `true` | Gate the pickup animation of the items below. |
| `dropped-items.items` | `[minecraft:potion, minecraft:splash_potion, minecraft:lingering_potion]` | Items whose pickup is shown only to players who can see the picker, and which `entities.dropped-items` gates. |
| `entities.thrown-potions` | `true` | Send a thrown splash or lingering potion only to players who could see it (below). |
| `entities.hide-unseen-thrower` | `true` | A thrown potion's spawn names its thrower only to players who could see the thrower. |
| `entities.dropped-items` | `true` | Send a dropped item from `dropped-items.items` only to players who could see it (below). |
| `entities.block-checks-per-tick` | `8000` | Block lookups the entity checks below may spend per tick, out of `block-checks-per-tick`, so the events above always keep the rest. `0` is no separate cap. |
| `frozen-view.enabled` | `false` | Freeze what a player who can't see another player is sent about it (below). Off, every value is sent exactly as before. |
| `frozen-view.hand-items` | `[minecraft:splash_potion, minecraft:lingering_potion, minecraft:golden_apple, minecraft:enchanted_golden_apple]` | A hand slot change to or from one of these is withheld. |
| `frozen-view.hand-items-on-removal` | `[minecraft:totem_of_undying]` | A hand slot change away from one of these is withheld; equipping one is sent. |
| `frozen-view.effect-particles` | `true` | Withhold effect particle changes too, and the shake of a fully frozen player (the Freezing effect, powder snow). |
| `frozen-view.max-distance` | `48.0` | Players farther away are treated as not seeing, without a check, and aren't checked again until they come closer. `0` is no limit. |
| `frozen-view.block-checks-per-tick` | `8000` | Block lookups frozen view's checks may spend per tick, out of `block-checks-per-tick`. `0` is no separate cap. |

With the gate on, the entities themselves are gated too, so a client isn't sent a potion it has no way to see:

- **Thrown potions.** A thrown splash or lingering potion is sent, as soon as it is thrown, to the thrower, to players
  who see everyone or are within `near-radius` of it, and to players who could see the thrower throw it. Everyone else
  gets it once they are turned toward it with a line of sight to it, checked every 2 ticks and a little ahead of time:
  the potion is judged by where it will be `player-obfuscator.lead-ticks` from now, so it appears before it clears a
  wall. Once sent, it stays sent. Players who couldn't see the thrower get the potion without its thrower; the server,
  events and plugins still see the real thrower.
- **Dropped items.** An item from `dropped-items.items`, dropped by hand or on death, is sent to the player who dropped
  it, to players who see everyone or are within `near-radius`, and to players turned toward it with a line of sight to
  it, out to the normal item tracking range. Players who aren't are checked every 4 ticks within 16 blocks and every 10
  beyond. A player it was sent to is checked every 10 ticks, and the item is taken away only after two failed checks in
  a row, so it takes about half a second fully out of sight or turned away; it is sent again at the first check that
  passes, the line of sight judged from where the player will be a few ticks ahead. Other items are untouched.

Thrown potions are checked before dropped items each tick. An item lying still is checked as its whole block, and
the answer is shared by everything in that block, so a pile of potions from a death costs one check per player, not one
per potion. These checks stop at `entities.block-checks-per-tick` and share `block-checks-per-tick`; out of budget, an
entity not yet sent is sent to a player turned toward it without a line-of-sight check, and one already sent stays and
is checked again on the next tick.
`/revival status` shows their tests and how often their cap ran out; raise the cap if it runs out often.

**Frozen view.** A client also keeps being told what a player it can't see is holding, whether it is eating or
drinking, and which effects it has. With `frozen-view.enabled` on (and the gate on), for a viewer that can't see the
player by the same test, three things stop updating:

- the main and off hand, when the old or new item is in `hand-items`, or the old one is in `hand-items-on-removal`
  (equipping a totem is sent, losing it on a pop isn't). Once a hand is held back for a viewer, every later change to
  it is too, until the viewer is brought up to date or the hand is back to what the viewer already has (the same
  stack, or one that reaches other players as the same bytes under Paper's item obfuscation). Armour and other items
  are untouched, and a hand change that involves no listed item costs no check;
- the using-item pose, for every item. The hand's item, which 26.x sends again whenever use starts, goes out only if
  the hand changed, as that hand change;
- the effect particles and the shake of a fully frozen player, with `effect-particles` on. Other players are sent the
  frozen ticks when the shake starts or stops, which is all their clients draw from them.

The viewer keeps what it was last sent. A change is checked against a viewer only when it could freeze something for it;
a viewer already frozen isn't checked on each change. It is checked again every 2 ticks within 16 blocks, every 4 within
32 and every 10 beyond (twice as long when only particles are held back), and at once after either player teleports; on
the first check that passes (the line of sight judged a few ticks ahead, as for potions), or once it is within
`near-radius` or sees everyone, it is sent the real values as ordinary packets. A viewer who starts tracking a player it
can't see gets no listed hand items, no using pose, no particles and no shake, and is brought up to date the same way; one who can
see the player gets the real values at once. The player's own client is never affected. A hand swap (F) is sent as two
hand changes and follows the same rules. Checks stop at `frozen-view.block-checks-per-tick` and share
`block-checks-per-tick`; out of budget, a check counts as seeing for a viewer turned toward the player, so it is sent
the real values and nobody stays held back on an old answer. `/revival status` shows the frozen pairs, the checks and
how often the cap ran out; raise the cap if it runs out often. With the facing rule on, every viewer with its back to a
player can be frozen for it, so thousands of frozen pairs in a large fight is normal.

### `nameplates`

Server-side nameplates, for the plugin that sets a provider (see [Plugin API](#plugin-api)). A plate is one text
display per line, so each line has a background as wide as its own text. The displays exist only in packets and ride
the player on each client that is shown the plate. The entity tracker owns them: they are added in the bundle that
spawns the player for a viewer, removed by the packet that removes the player, and named in every passenger packet
for that player, so they cannot be left behind, go missing or be dismounted. The provider is asked when a viewer
starts seeing a player and after a refresh, and only what changed is sent: a new text on one line is one value in one
packet. A sneaking player's plate is dimmed and stops showing through walls, as a vanilla name tag does.
With no provider set, none of this runs.

What a plate says and how it is drawn (shadow, see-through, background, opacity, scale, view range, brightness) is the
plugin's choice per viewer. These keys are what the server fixes for every plate, and are applied by `/revival reload`:

| Key | Default | What it does |
|---|---|---|
| `height` | `0.275` | How far above the top of the player's hitbox the first line's lower edge sits, in blocks. `0.275` is where a vanilla name tag is. |
| `line-gap` | `0.05` | The space between one line and the line above it, in blocks, for a plate at scale 1. `0` stacks the backgrounds edge to edge. |
| `line-width` | `1000` | The width in pixels past which the client would wrap a line. Wide enough that it never does. |
| `sneak-opacity` | `32` | Text opacity (4 to 255) of a sneaking player's plate; `32` matches a vanilla sneaking name tag. A style that is already fainter stays as it is. |
| `sneak-view-range` | `0.5` | What a sneaking player's plate multiplies its view range by; `0.5` is vanilla's 32 blocks. |

Not the same as vanilla: a plate that shows through walls is drawn at full brightness there (vanilla dims it), and a
plate stays on screen with the HUD hidden (F1).

#### `nameplates.mask-names`

With `enabled: true` and a provider set, every other real player is sent to each client under `name` instead of their
own name, with their skin. Changing `enabled` or `name` with `/revival reload` re-sends every player to every client,
a few clients a tick, so a full server takes up to five seconds to switch and never a long tick. Nothing on the client then says which entity is which player, which is what name-tag,
team and target-list cheats read. What keeps real names:

- **Above heads**: the provider's plates. A fork-sent scoreboard team hides the vanilla name tag of anyone under the
  mask name, so a masked player with no plate shows nothing.
- **The tab list**: every masked entry carries a display name, the player's own list name if a plugin set one and
  otherwise their real name with the prefix, colour and suffix of their team on the viewer's own scoreboard. Team
  changes are sent on, once a tick.
- **Tab completion**: entity, profile and score holder arguments (`/tp`, `/msg`, selectors) ask the server instead of
  the client's player list, and chat-box name completion is given the real names.

The client decides two things from a player's name, so the server decides them instead:

- **Invisible teammates.** With `reveal-invisible-allies` on, an invisible player is sent under their own name to
  viewers whose scoreboard has both in one team that sees friendly invisibles, so those clients draw them translucent
  as vanilla does. They are masked again when the effect ends or either leaves the team.
- **Anonymous plates.** A plate with `anonymous` set sends its player to that viewer under the mask name with the
  default skin, whether or not `enabled` is on, and the real entry comes back when the pair leaves view.

A client cannot rename a list entry it holds, so each of those changes re-sends that one player to that one viewer,
list entry, entity and plate in one bundle. The player's walk animation restarts on that client and nothing else
shows. `swap-cooldown-ticks` keeps an effect that flickers from doing it every tick.

| Key | Default | What it does |
|---|---|---|
| `enabled` | `false` | Send other players under the mask name. Idle without a nameplate provider, so a server with no plugin for it never loses names. Applied by `/revival reload`, which re-sends every player to every client once. |
| `name` | `§kHCFR` | The shared profile name, at most 16 characters. The default is drawn as scrambled characters wherever a client shows it. |
| `reveal-invisible-allies` | `true` | Send an invisible player under their own name to viewers whose team sees them as a friendly invisible. |
| `swap-cooldown-ticks` | `10` | Ticks one viewer's copy of a player keeps its identity before it may be re-sent under another. |

What the mask does not hide: UUIDs, the tab list itself, and names inside skin data. Under the mask, team-coloured
glow outlines on other players are lost (the client colours them by name), the social and spectator menus show the
mask name, chat-box completion also offers the mask name, and the client no longer suggests the entity it is looking
at for an entity argument. Entries sent off the main thread, which the server never does, go out unmasked.

`/revival status nameplates` shows whether a provider is set, the plates shown, and the pairs sent under another identity.

### `performance`

Optimisations ported from [Leaf](https://github.com/Winds-Studio/Leaf), under Leaf's key names. **Every switch is off
by default** and every interval is at vanilla's value, which leaves Purpur's behaviour. The section is read once, at startup: `/revival reload` leaves it alone
and says so when the file no longer matches what is running, and `/revival status performance` shows what is running.

| Key | Default | What it does |
|---|---|---|
| `async-mob-spawning.enabled` | `false` | Count mobs for the spawn caps on a second thread; the spawns themselves stay on the main thread. Only worlds with Paper's `per-player-mob-spawns` on use it, and startup warns about any that don't. |
| `optimize-mob-spawning` | `false` | Find the chunks to spawn in, and the player nearest a spawn position, from one index built per tick. |
| `optimize-mob-despawn` | `false` | Find the player nearest each mob from one index built per tick, instead of a scan over the players for every mob. |
| `throttle-mob-spawning.enabled` | `false` | Skip most spawn attempts in a chunk where they keep failing. |
| `throttle-mob-spawning.<category>.min-failed` | `8` | Failed attempts in a row before a chunk is throttled for that category: `monster`, `creature`, `ambient`, `axolotls`, `underground_water_creature`, `water_creature` or `water_ambient`. `-1` never throttles it. |
| `throttle-mob-spawning.<category>.spawn-chance` | `25.0` | Percentage of attempts a throttled chunk still makes. |
| `optimize-random-tick` | `false` | Pick the blocks to random tick across all ticking chunks at once, weighted by how many tickable blocks each chunk has, instead of visiting every chunk section. The same number of random ticks on average, in a different order. |
| `optimize-player-movement` | `false` | Skip the server's own edge back-off when it applies a move (the client has already done it for its own player), and skip area map updates while a player stays in the same chunk. |
| `optimize-block-entities` | `false` | Keep each chunk's ticking block entities in a faster map. `World#getTileEntityCount()` then returns the block entities that tick (furnaces, hoppers) rather than all of them (chests, signs), without walking the chunks. |
| `dab.enabled` | `false` | Dynamic activation of brain (from Pufferfish): allays, axolotls, frogs, tadpoles, goats, hoglins, piglins, wardens and villagers run their brain less often the further they are from the nearest player. |
| `dab.start-distance` | `12.0` | Blocks from the nearest player beyond which a brain is slowed. |
| `dab.max-tick-freq` | `20` | The most ticks between two brain ticks. |
| `dab.activation-dist-mod` | `8.0` | A brain runs every `distance² / 2^value` ticks: every 3 ticks at 30 blocks with `8`. Lower slows distant mobs more. |
| `dab.dont-enable-if-in-water` | `false` | Leave mobs in water alone unless they breathe under it, so they don't drown between two brain ticks. |
| `dab.blacklisted-entities` | `villager`, `axolotl`, `hoglin`, `zombified_piglin`, `goat` | Entity types that keep thinking every tick. Startup warns about a name it doesn't know. |
| `optimize-entity-activation` | `false` | Decide which entities are active from one index of the players built per tick, instead of a box search around every player. The range becomes a circle around the nearest player rather than a square, so entities in the corners of the old square go inactive. |
| `faster-structure-gen-future-sequencing` | `false` | When a world works out where its ring structures (strongholds) go, collect the finished positions on a pool thread instead of the thread that found the last one. Leaf has it on by default and notes that it may change the order in which the steps that follow run. |
| `async-pathfinding.enabled` | `false` | Find mob paths on worker threads. A mob asks for a path and starts walking a tick or more later, once it is ready; the main thread no longer pays for the search. Plugins that ask for a path through the API still get a finished one. |
| `async-pathfinding.max-threads` | `0` | Worker threads. `0` uses a quarter of the processors, and at least one. |
| `async-pathfinding.keepalive` | `0` | Seconds an idle worker thread lives. `0` keeps them. Production ran `60`. |
| `async-pathfinding.queue-size` | `0` | Paths that may wait for a worker. `0` allows 256 per thread. |
| `async-pathfinding.reject-policy` | `CALLER_RUNS` | When the queue is full: `CALLER_RUNS` finds the new path on the main thread, `FLUSH_ALL` finds every waiting path there first. The console warns at most every 30 seconds while this happens. |
| `reduced-intervals.check-stuck-in-wall` | `1` | Ticks between an entity's suffocation checks. Gale's default, which production ran on Leaf, is `10`. |
| `reduced-intervals.villager-item-repickup` | `-1` | Ticks before a villager can pick an item back up that it threw to another villager. `-1` keeps vanilla's 10. Gale: `100`. |
| `reduced-intervals.update-entity-line-of-sight` | `1` | Ticks a mob keeps a line-of-sight answer before it looks again. Gale: `4`. |
| `reduced-intervals.increase-time-statistics` | `1` | Ticks between updates of a player's time statistics (play time, time since death, sneak time), which then grow by that many at once. Gale: `1`. |
| `max-projectile-chunk-loads.per-tick` | `-1` | Chunks that all projectiles together may load in one tick. `-1` is no limit. Gale: `10`. |
| `max-projectile-chunk-loads.per-projectile.max` | `-1` | Chunks one projectile may load in its life. At its limit it stops moving into unloaded chunks. `-1` is no limit. Gale: `10`. |
| `max-projectile-chunk-loads.per-projectile.reset-movement-after-reach-limit` | `false` | Stop a projectile's sideways movement when it reaches its limit, so it drops. |
| `max-projectile-chunk-loads.per-projectile.remove-from-world-after-reach-limit` | `false` | Remove a projectile when it reaches its limit. |
| `load-chunks-to-spawn-phantoms` | `true` | Load the chunk a phantom would spawn in, as vanilla does. Gale: `false`, which skips the spawn instead. |

Some of the ported code has no switch, as on Leaf. Most of it is faster lookups that give the same result as
Purpur's; the few that change a detail (when lightning strikes, when villagers check for a golem, a move by zero
blocks being skipped, a joining player holding a chunk ticket until their chunks load, game events more than 32
blocks outside the world's height limits being dropped, grass not spreading into a chunk that isn't loaded) are
flagged in the list.
[`docs/revival/leaf-ports.md`](docs/revival/leaf-ports.md) lists every Leaf patch, which ones are ported and why the
rest are not.

The largest group, 85 patches, is on the path every player takes each tick: packet and chunk encoding, movement and
collisions, block and chunk lookups, inventories, effects, attributes and advancements. Seven more are in
the entity tracker, which decides what each player is told about the entities near them; they run on the main
thread, as the tracker does on Purpur. Another 79 are in mobs and the world: villager and mob brains, sensors and
goals, tempting, job sites, game events, block entities, fluids, heightmaps, recipes, and item and experience orb
merging. The nine interval and limit keys in the table come with that group, from Gale. Two small ones in how a mob
follows its path came with async pathfinding and are on with or without it.

Four fixes come with them, also without a switch:

- A bow or crossbow shot that a plugin cancels keeps its arrow.
- A health change no longer resends the player's attributes, which stopped the client sprinting.
- Paper's `entities.spawning.despawn-time` counts the ticks an entity was loaded but not ticked, so an ender pearl
  parked in a chunk that doesn't tick still times out.
- Tab ping updates go to each player in its own tick of every 600, instead of to everyone in the same tick.

And four things outside `revival.yml`:

- Paper's world config gains `entities.spawning.spawning-throttle` (a Paper pull request Leaf carries), off by
  default. Chunks remember their failed spawn attempts for it, in an extra tag older servers ignore.
- `-Drevival.enable-fma=true` on the command line uses fused multiply-add for the nearest-player distance math.
- `-Drevival.disable-vanilla-profiler=true` turns off Minecraft's own profiler, which does a little work in every
  section of a tick even when nobody is profiling. `/debug` and `/perf` then say so; spark is not affected.
- `-Drevival.disable-vanilla-debug-feature=true` turns off the debug overlays a 26.x client can subscribe to.

### Knockback profiles

A world picks a profile with `legacy-combat.knockback-profile`. These presets are built in:

`legacy-1.7`, `legacy-1.8`, `kohi`, `minehq`, `badlion`, `mmc`, `lunar`, `velt`, `hcfr` (default), `hcfr-projectile`

`legacy-1.7` is 1.7.10. `hcfr` is what HCF Revival's live server runs: `lunar` with `friction-vertical` 10,
`motion-model` `none` and `jump-horizontal` 0.6.

Profiles under `knockback-profiles.<name>` in `revival.yml` override a preset of the same name key by key; any
other name starts from `legacy-1.7`. Only profiles that differ from their preset are written to the file, so
preset fixes keep reaching servers that never edited them.

| Key | What it does |
|---|---|
| `friction`, `friction-vertical` | The victim's motion is divided by these before the knock. |
| `horizontal`, `vertical` | Base push away from the attacker and upward. |
| `vertical-cap` | Upward motion after the base knock is capped here. |
| `extra-horizontal`, `extra-vertical` | Extra push per level (Knockback enchant, plus sprint). |
| `attacker-slowdown` | The attacker's horizontal motion is multiplied by this on an extra-knock hit. |
| `velocity-clamp` | Each axis is clamped to ± this, the most a 1.7 velocity packet could carry. |
| `resistance-mode` | `none`, `roll` (1.7: skip the knock on a roll) or `scale` (26.x). |
| `motion-model` | `sportbukkit` (every hit lands the same), `vanilla-1.7` (combo hits compound, as in 1.7.10) or `none` (26.x motion). |
| `ground-prediction-distance`, `ground-prediction-ping-offset` | Treat a nearly landed victim as landed when their ping says they already are; `0` turns it off. |
| `sprint-armed-level` | Sprint part of the extra-knock level on the first hit after a sprint start. |
| `sprint-held-level` | Sprint part on later hits while sprint is held; `0` in 1.7.10, which needed a w-tap. |
| `sprint-arm-requires-ground` | A sprint start only arms the next hit when the attacker was on the ground. |
| `jump-horizontal` | Multiplies the push on a player who is in the air because they jumped; `1` changes nothing, as in 1.7.10. A knock that lands mid-jump skips the ground friction a standing or just-landed victim gets, so it carries about 1.8 times as far and out of combo range; about `0.6` evens that out. Knocked, falling and standing victims are untouched. |

The presets other than `legacy-1.7`, `legacy-1.8` and `hcfr*` come from archived server configs as curated by
[Mental](https://github.com/owengregson/Mental) (MIT); their authenticity can't be verified.

`knockback-autosave` (default `false`) saves every `/revival kb` edit to `revival.yml` straight away. With it
off, edits are live but are lost on restart until you run `/revival kb save`.

## Commands and permissions

Everything is under `/revival`, op-only by default.

| Command | Permission | What it does |
|---|---|---|
| `/revival reload [force]` | `revival.command.reload` | Re-read `revival.yml`. Refused while `/revival kb` edits are unsaved, unless `force`, which drops them. |
| `/revival version` | `revival.command.version` | Show the build and `revival.yml` config version. |
| `/revival status [server \| combat \| obfuscator \| gate \| nameplates \| performance]` | `revival.command.version` | Everything RevivalPaper is running with, and what it has been doing. See below. |
| `/revival kb list` | `revival.command.knockback` | List profiles, whether presets were edited, and which worlds use them. |
| `/revival kb show <profile>` | | Every value of a profile. |
| `/revival kb set <profile> <key> <value>` | | Change one value, live. |
| `/revival kb create <name> [from]` | | New profile, copied from `from` (default `legacy-1.7`). |
| `/revival kb delete <profile>` | | Delete a custom profile. |
| `/revival kb reset <preset>` | | Undo edits to a built-in preset. |
| `/revival kb use <profile> [world <world> \| player <player>]` | | Assign a profile to the default, a world, or one player (`none` clears a player's). |
| `/revival kb save` | | Write the live profiles to `revival.yml`. |
| `/revival kb debug` | | Toggle a chat line for every legacy knock you deal or take. |

`revival.command` grants all three.

`/revival status` shows every section; name one to see only that:

- `server`: the build, uptime (every "since start" count covers it), when `revival.yml` was loaded or reloaded, how
  many values fell back to defaults, whether the last reload was refused, and whether `/revival kb` edits are unsaved.
- `combat`: the default `legacy-combat` section (legacy weapons, weapon damage with the 1.7.10 value next to any that
  differ, the knockback profile and whether it is an edited preset, damage, defence, damage windows, projectiles),
  sword blocking, how many online players have their own knockback profile, and what each world section changes.
- `obfuscator`: the player obfuscator's settings, its tests and block lookups in each player's latest tick, who it
  withholds now and how often its budget ran out; quiet equipment updates and how many updates it left out.
- `gate`: the perception gate's settings, the events it handled and how many viewers got the hidden version, its
  tests and block lookups last tick and how often its budget ran out; the same for gated entities and frozen view.
- `nameplates`: whether a plugin has set a nameplate provider, how many plates are shown across the pairs in view,
  whether the name mask is on, and how many pairs are sent under their own name or with no name.
- `performance`: which switches under `performance` this server started with, any interval that isn't at vanilla's
  value, and whether `revival.yml` now asks for something else (a restart applies it).

Collecting it is cheap: the counters are plain increments on paths that already run (per gated event, per viewer
decision, per same-item equipment comparison, once per sneaking or invisible player per tick), and the page itself is
built only when the command runs, from those counters and the live settings. It runs no line-of-sight test. `revival.obfuscator.bypass` (op by default) lets a player see everyone the player
obfuscator would withhold, and every event the perception gate would withhold.

## Plugin API

The API ships in `purpur-api` under `gg.hcfr.revival.api`. Check for the fork with
`ServerBuildInfo.buildInfo().brandId()` (`hcfrevival:revivalpaper`) before calling it.

- `RevivalCombat.legacyCombat(World)`: whether legacy combat is on in a world.
- `RevivalCombat.markLegacy(ItemStack, Float)`: marks a stack, in place, as a legacy weapon, with its own damage or
  `null` for its `weapon-damage` entry. The mark is part of the item, so a saved kit keeps it.
- `RevivalCombat.knockbackProfiles()`: every profile name.
- `RevivalCombat.getKnockbackProfile(Player)` / `setKnockbackProfile(Player, String)`: per-player profiles, for
  example per arena ladder. `null` clears it.
- `RevivalKnockbackEvent`: after a legacy hit knocked its victim, with the motion they were given. Paper's
  `EntityKnockbackEvent` fires first and can still change or cancel the knock.
- `SprintArmEvent` / `SprintConsumeEvent`: a sprint start armed the next sprint knock / a hit used it up.
- `RevivalNameplates`: the text above each player's head, per viewer. See [`nameplates`](#nameplates).

```java
RevivalNameplates.provider((viewer, target) -> Nameplate.of(
    Component.text(target.getName(), NamedTextColor.RED),    // the first line sits where a vanilla name tag sits
    Component.text("[Wardens]", NamedTextColor.GRAY)));       // each further line is its own tag above it
RevivalNameplates.refresh(target);                            // when something the provider reads has changed
```

  - The provider is asked on the main thread when a viewer starts seeing a player and after `refresh(target)`,
    `refreshViewer(viewer)` or `refreshAll()`. A refresh is a flag: call it as often as you like, the provider runs
    once on the next tick, only for pairs in view. Keep it cheap, it runs for every such pair.
  - `Nameplate.of(lines...)` looks like a vanilla name tag. `.style(NameplateStyle.VANILLA.seeThrough(false)...)`
    changes `shadow`, `seeThrough`, `backgroundArgb`, `textOpacity`, `scale`, `viewRange` and `brightness`; a scaled
    plate keeps its first line at head height. `.anonymous(true)` hides the player's name and skin from that viewer.
  - A plate with no lines shows nothing: return one for a player the viewer should not see a name for, such as an
    invisible enemy. `null` is the same with nothing hidden. `provider(null)` turns nameplates off.
  - Hide the vanilla name tag yourself with a scoreboard team (`NAME_TAG_VISIBILITY` `NEVER`), or both are drawn. A
    player sent under the mask name already has it hidden.
  - An anticheat that exempts a target with any passenger must not count a text display: every player carries one
    for each line.

The API isn't in a Maven repository. Each [release](#releases) carries it as
`revivalpaper-api-26.4-<short commit>.jar`, the jar `./gradlew :purpur-api:jar` builds. Add that jar to your
plugin's compile classpath next to Paper's API, or compile against Paper's API alone and reach the fork through
reflection.

## Project setup

You need **JDK 25**, **Git** (with `user.name` and `user.email` set; patching makes commits), **Python 3** for
the test scripts, and network access to PaperMC's Maven and Mojang (the build downloads the vanilla server).

```bash
git clone https://github.com/hcfrevival/RevivalPaper.git
cd RevivalPaper
git checkout ver/26.4

./gradlew applyAllPatches                 # applies Paper, Purpur and our patches
python3 scripts/revival/check-markers.py  # every RevivalPaper hook survived patching
./gradlew :purpur-server:runRevivalTests  # unit tests for gg.hcfr.revival
./gradlew createPaperclipJar              # purpur-server/build/libs/purpur-paperclip-26.4*.jar
```

Run the jar like any Paper server: `java -jar purpur-paperclip-26.4*.jar --nogui`.

Optional checks:

```bash
# Live-server tests: two fake players fight on a throwaway server
./gradlew :purpur-server:revivalLiveTestPlugin && python3 scripts/revival/live-tests.py

# Performance smoke test: a player among mobs at night, with the performance switches off and then on
python3 scripts/revival/live-tests.py --suite perf

# Core contract tests: hcfrevival/core's own harnesses run on this jar (needs a built core checkout)
./gradlew :purpur-api:jar
python3 scripts/revival/core-contract.py --core <path to core>
```

After `applyAllPatches`, the patched sources are git repositories you can open in an IDE:
`purpur-server/src/minecraft/java` (Minecraft), `paper-server` and `paper-api`. To change a hook, edit there, commit
in that repository, then export that commit as a `1000+` patch.
[`AGENTS.md`](AGENTS.md) has the full workflow.

[`docs/revival/grimac-checklist.md`](docs/revival/grimac-checklist.md) lists the anticheat checks that need a
real client before a server moves to a new build.

### CI

[`.github/workflows/revival-ci.yml`](.github/workflows/revival-ci.yml) runs on every pull request and push to
`ver/26.4`: apply patches, marker check, unit tests, Paperclip jar, a boot check (the server starts, writes
`revival.yml` and answers `/revival`; then again with every performance switch on), the performance smoke test and
the combat live-server tests. The core contract tests run only when the `CORE_READ_TOKEN` secret is set, and report
without blocking. It uploads `revivalpaper-26.4.jar` and the plugin API, `revivalpaper-api-26.4.jar`, as artifacts.
CI is the build of record.

## Releases

Each [release](https://github.com/hcfrevival/RevivalPaper/releases) is a GitHub pre-release tagged
`26.4-<short commit>`. It holds `revivalpaper-26.4-<short commit>.jar` and the plugin API,
`revivalpaper-api-26.4-<short commit>.jar`, both from a green CI run on `ver/26.4`, with their sha256 in the notes.
Servers pin a release by URL and sha256, so a new build reaches them only when that pin is bumped.

## Upgrading from RevivalPaper-Legacy

For a server moving from a `26.2-*` jar ([RevivalPaper-Legacy](https://github.com/hcfrevival/RevivalPaper-Legacy),
on Leaf) to a `26.4-*` jar from this repository.

> [!WARNING]
> **Back up your worlds before the first boot.** A world opened on 26.4 cannot be opened on 26.2 again.

### What carries over

- **`revival.yml`, as it is.** The first boot stamps it `config-version: 3`, keeps every value and adds the new
  keys with their defaults: [`performance`](#performance), `ender-pearl.keep-momentum`,
  `projectiles.ice-ball.enabled`, `enabled` and `weapon-marker`. No key was renamed or removed. A file that never
  wrote `weapons` gets the old default, `["#minecraft:swords"]`, and a world whose `weapons: []` turned legacy combat
  off gets `enabled: false`. A unit test loads a file that Legacy
  `26.2-bc64ee3` wrote and checks this.
- **Knockback profiles saved with `/revival kb save`.** The file holds all 17 values of a saved profile, so the
  numbers are the same. A world that named no profile keeps `legacy-1.7`: the upgrade writes it in.
- Every mechanic in [the table above](#what-revivalpaper-changes), `/revival` and its permissions, and the brand
  (`hcfrevival:revivalpaper`).

### What changes

- **The `hcfr` preset has new numbers:** what the live server runs, in place of core's old `mechanics.yml` values.
  A world that says `knockback-profile: hcfr` gets them, unless the file has its own `knockback-profiles.hcfr`.
  To keep Legacy's `hcfr`, add this:

  ```yaml
  knockback-profiles:
    hcfr:
      friction: 2.0
      friction-vertical: 2.0
      horizontal: 0.32
      vertical: 0.38
      vertical-cap: 0.36
      extra-horizontal: 0.5
      motion-model: sportbukkit
      sprint-armed-level: 1.3
      sprint-held-level: 0.8
      sprint-arm-requires-ground: true
      jump-horizontal: 1.0
  ```

- A `knockback-profile` that names a profile which doesn't exist now falls back to `hcfr` instead of `legacy-1.7`.
  The console and `/revival reload` report it, as before.
- **The base is Purpur, not Leaf.** `config/leaf-global.yml` and Gale's `config/gale-*.yml` are no longer read, and
  `-DLeaf.*` JVM flags do nothing.
- **Leaf's performance settings are under [`performance`](#performance) in `revival.yml`**, with Leaf's key names.
  Every switch is off until you turn it on, including the ones Leaf has on by default (`optimize-player-movement`,
  `optimize-block-entities`, `faster-structure-gen-future-sequencing`), and Gale's intervals are at vanilla's
  values (production ran `check-stuck-in-wall: 10`). Three Leaf JVM flags have a `-Drevival.*` form, listed there.
- **Region files must be Anvil (`.mca`).** Purpur can't read Leaf's other region formats, so a server that changed
  `misc.region-format` on Leaf has to convert its worlds back before the move.
- **Plugins:** the API package is `gg.hcfr.revival.api` (Legacy: `gg.hcfrevival.revival.api`), so a plugin that
  imports it needs the new import and a rebuild against the [API jar](#plugin-api). The server answers as
  Paper- and Purpur-compatible, and no longer as Leaf-compatible.

### What didn't come over from Leaf

[`docs/revival/leaf-ports.md`](docs/revival/leaf-ports.md) lists every Leaf patch with its group, or the reason it
was skipped.

- **Leaf's performance patches are ported**, except the ones the list gives a reason for: code that 26.4 rewrote
  or already fixed, features production had switched off (the async entity tracker, parallel world ticking), and
  patches that need a JVM feature we don't run (SIMD, virtual threads).
- **The rest of Leaf is not here:** its gameplay and admin features (secure seed, smooth teleports, spawner
  settings, the region format option, the 5-second TPS average and others), its bug fixes that aren't about
  performance, its logging options and its commands.

## Repository layout

| Path | What's there |
|---|---|
| `purpur-server/src/main/java/gg/hcfr/revival/` | Combat logic, `revival.yml`, `/revival` |
| `purpur-server/src/test/java/gg/hcfr/revival/` | Unit tests (`@RevivalTest`) |
| `purpur-server/src/revivalLiveTest/` | Live-server test plugin |
| `purpur-server/minecraft-patches/features/1000-*` | Hooks into Minecraft |
| `purpur-server/paper-patches/features/1000-*` | Hooks into Paper and CraftBukkit |
| `*/features/1100-*` and up | Patches ported from Leaf, numbered 1100 + Leaf's number |
| `purpur-server/src/main/java/gg/hcfr/revival/perf/` | The ported patches' helper classes and the `performance` switches |
| `purpur-api/src/main/java/gg/hcfr/revival/api/` | Plugin API and events |
| `gradle/revival.gradle.kts` | Test tasks and jar branding |
| `scripts/revival/` | Marker list and check, patch export and Leaf port tool, live-test and core contract runners |
| `docs/revival/` | GrimAC checklist, Leaf port manifest |

Everything else (patches `0001`–`0999`, the per-file patches, `org.purpurmc`, ...) is upstream Purpur.

## Contributing

Read [`AGENTS.md`](AGENTS.md) first. In short:

- Branch from `ver/26.4`, one PR per mechanic or fix. Never push to `ver/26.4` directly; the maintainer
  reviews and merges.
- Logic goes in `gg.hcfr.revival`; a patch adds the smallest call into it.
- Mark every hunk with `// Revival start/end - <mechanic>` or `// Revival - <mechanic>` and list it in
  `scripts/revival/markers.txt`.
- Every new constant gets a `revival.yml` key, and every formula gets a golden-value test against 1.7.10.
- Leave upstream files alone unless there's no other way, and say why in the PR.
- Patches ported from Leaf (`1100` and up) are the exception to the two rules about hunks: they stay as their
  authors wrote them.

To update Purpur, merge its `ver/26.4` branch by hand (about weekly; nothing syncs it automatically), fix any
`1000+` patch that no longer applies, run the marker check and tests, and update the pinned commits at the top
of this file. Keep our `README.md` when Purpur's changes.

## Credits and license

RevivalPaper is built on [Purpur](https://github.com/PurpurMC/Purpur) and [Paper](https://github.com/PaperMC/Paper).
The 1.7.10 velocity model follows SportBukkit. The performance work is ported from
[Leaf](https://github.com/Winds-Studio/Leaf), which carries patches from [Gale](https://github.com/Dreeam-qwq/Gale),
[Pufferfish](https://github.com/pufferfish-gg/Pufferfish), VMP and Paper pull requests; each ported patch keeps its
author and license header. Licensing follows upstream; see [`LICENSE`](LICENSE).
