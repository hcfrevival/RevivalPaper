# AGENTS.md

Guidance for anyone, human or agent, changing RevivalPaper.

## What this is

RevivalPaper is HCF Revival's server fork of [Purpur](https://github.com/PurpurMC/Purpur)
(Paper → Purpur), on Minecraft 26.4, Java 25. It replaced the Leaf-based fork, now
[RevivalPaper-Legacy](https://github.com/hcfrevival/RevivalPaper-Legacy) (Minecraft 26.2). The port is
tracked in issues #1 to #5: the combat and masking hooks (#3), ender pearl momentum (#4) and the Leaf ports (#2) are
in, and #5 is the test pass and first release. Releases are cut by hand from a green CI run (README, "Releases").

Its job is 1.7.10 PvP on a modern server:

- 1.7.10 attack math, knockback, sprint, damage immunity and hit cadence, applied **per hit**
  when the attacker holds a legacy weapon: a stack marked in its `custom_data`, or an item listed in `weapons`
  (HCF Revival lists every sword);
- SportBukkit's 1.7.10 velocity fixes, so knockback doesn't depend on packet order;
- knockback profiles editable in game;
- everything else, including axes, maces, spears, fists and modern validation, stays 26.x.

Every value lives in `revival.yml`, next to `paper-global.yml` and `purpur.yml`.

## Where code goes

| What | Where |
|---|---|
| Combat logic, config, commands | `purpur-server/src/main/java/gg/hcfr/revival/**` (plain source, not a patch) |
| Tests | `purpur-server/src/test/java/gg/hcfr/revival/**` |
| Hooks into Minecraft code | `purpur-server/minecraft-patches/features/1000-*.patch` and up |
| Hooks into Paper/CraftBukkit code | `purpur-server/paper-patches/features/1000-*.patch` and up |
| Patches ported from Leaf | the same `features/` folders, `1100-*.patch` and up; helpers in `gg.hcfr.revival.perf` |
| Plugin API (`RevivalCombat`, events) | `purpur-api/src/main/java/gg/hcfr/revival/api/**` (plain source, like Purpur's `org.purpurmc.purpur.event`) |
| Changes to existing Bukkit API classes | `purpur-api/paper-patches/features/1000-*.patch` and up |
| Build additions (test task, jar branding) | `gradle/revival.gradle.kts` |
| Hook list for the CI guard | `scripts/revival/markers.txt` |
| Docs | `docs/revival/` |

Purpur's own patches (`0001`–`0999` and the per-file patches under `sources/` and `files/`),
`purpur-server/build.gradle.kts.patch`, `purpur-api/build.gradle.kts.patch` and Purpur's sources
(`org.purpurmc`) are upstream. Don't edit them unless there is no other way, and if you do, say why in the PR.

## Rules for hooks

1. **Logic lives outside patches.** A patch adds the smallest call into `gg.hcfr.revival`
   and nothing else. Formulas, state machines and config parsing go in plain source, where they can be
   unit tested without a server and survive a Minecraft update untouched.
2. **One mechanic per patch, numbered from 1000.** Our patches apply after all of Purpur's, so Purpur
   updates never have to rebase around them. 1000 to 1016 keep their Legacy numbers, 1017 is ender pearl
   momentum, and 1100 and up are features ported from Leaf.
3. **Mark every hunk.** Multi-line hunks sit between `// Revival start - <mechanic>` and
   `// Revival end - <mechanic>`; a single changed line ends with `// Revival - <mechanic>`.
   Use fully qualified class names in hunks instead of adding imports.
4. **List every hook in `scripts/revival/markers.txt`** in the same PR. CI applies the patches and runs
   `scripts/revival/check-markers.py`, which fails when a listed hook is missing (for example a hunk
   dropped while resolving a conflict) or when a Revival marker exists that isn't listed.
5. **Keep modern validation and the Bukkit event contract.** Attacks still go through Paper's attack
   handling (reach, world border, invalid-target checks), and the usual events still fire with correct
   values: `PrePlayerAttackEntityEvent`, `EntityDamageByEntityEvent`, `EntityKnockbackByEntityEvent`,
   `PlayerVelocityEvent`, `PlayerToggleSprintEvent`. Anticheats and plugins should only see different
   numbers, not different traffic.
6. **Opt in per hit.** A legacy rule applies only when the hit qualifies (legacy weapon, projectile
   toggle). Every other code path keeps vanilla 26.x behaviour.

## Leaf ports (1100 and up)

Leaf's performance patches are ported, not rewritten. `docs/revival/leaf-ports.md` lists every Leaf 26.3 patch with
its group, or the reason it is skipped.

- **Number = 1100 + Leaf's 26.3 number**, in Leaf's order, so each patch meets the code its author wrote it against.
- **Hunks stay as their authors wrote them**: their `// Leaf - ...` and `// Gale - ...` comments, the `From:` author
  and the license header. Rules 1 and 3 above don't apply to them, and they get no `// Revival` markers. Change a
  hunk only where 26.4 differs from 26.3, and keep the author's comment on the line.
- Two rewrites, done by the tool: Leaf's helper packages `org.dreeam.leaf.{world,util,async}` become
  `gg.hcfr.revival.perf.*` (copied as plain source; vendored third-party helpers keep their own packages), and a
  Leaf config reference becomes a static on `gg.hcfr.revival.perf.Perf`.
- **Access.** Where Leaf widened a member with an access transformer (`leaf.at`), widen it in the patch that needs
  it, with `// Leaf - <patch> - public, as leaf.at has it`. Leave `build-data/purpur.at` alone: it is Purpur's and
  generated.
- **Switches** live under `performance` in `revival.yml` with Leaf's key names, default off, and are read once at
  startup into `Perf` (a reload leaves them alone and says so). A PR that adds one adds it to
  `PerformanceSettings.switches()`, the README table and `scripts/revival/revival-perf-on.yml`; the performance smoke
  test fails when the last is missed. A Leaf patch with no switch on Leaf has none here. A Leaf JVM flag becomes a
  `-Drevival.*` flag in `perf.util.LeafConstants`, and goes in the README, in `PERF_ON_FLAGS` in `live-tests.py` and in
  the CI boot check, so the runs with every switch on set it too.
- **Settings.** A Gale interval or limit is a value, not a switch: it defaults to what vanilla does, lives in
  `PerformanceSettings.Intervals`, and goes in the README table and in `revival-perf-on.yml` with Gale's value.
- **Threads.** A ported feature may use another thread only as Leaf does and only behind its switch (async mob
  spawning counts mobs off the main thread, async pathfinding finds paths on a pool). Everything under "Performance, threading, compatibility" still holds
  for our own code.
- `scripts/revival/markers.txt` has one generated line per ported patch, so a port dropped by a rebase fails CI.
- **A hook of ours inside a method a port adds** goes in that port's patch, because ours apply first and the method
  isn't there yet. It is the one kind of `// Revival` line a port carries, and it is listed in `markers.txt` like any
  hook. Today there is one: `couldPossiblyBeHurt` in `1118`, for damage windows.

`scripts/revival/patches.py` does the work:

```bash
python3 scripts/revival/patches.py leaf-import <side> <bare clone of Leaf's applied repo>  # once per applyAllPatches
python3 scripts/revival/patches.py leaf-port <group>      # cherry-picks the group in number order; stops on conflicts
python3 scripts/revival/patches.py leaf-helpers <leaf checkout>   # copies the helper classes the ports reference
python3 scripts/revival/patches.py export                 # every commit of ours -> its numbered patch file
python3 scripts/revival/patches.py leaf-markers           # regenerates the Leaf block of markers.txt
```

`leaf-import` needs Leaf's own applied sources (`./gradlew applyAllPatches` in a Leaf checkout), because the blob
ids in Leaf's patch files are stale and `git am -3` can't use them.

## revival.yml

- `gg.hcfr.revival.config.RevivalConfig` loads it; `ConfigReader` reads typed values and records
  defaults so missing keys are written back.
- Settings are an immutable `RevivalSettings` snapshot. A reload builds a new snapshot and swaps it in
  only if the whole file loaded, so a broken file never half-applies. Read `Revival.settings()` once per
  action rather than caching it across ticks.
- A wrong-typed value falls back to its default and is reported in the console and by
  `/revival reload`. An unparseable file stops startup, and on reload keeps the previous settings.
- `/revival reload` is refused while `/revival kb` edits are unsaved; `/revival reload force` drops them.
- Defaults reproduce 1.7.10, except the knockback profile: a world that names none uses the `hcfr` preset,
  HCF Revival's live numbers (`legacy-1.7` is 1.7.10's). Every new constant gets a key; nothing is hard-coded.
- Per-world values resolve `world-settings.<world>.<key>`, then `world-settings.default.<key>`.
- Bump `RevivalConfig.CURRENT_VERSION` and add a migration in `RevivalConfig.read` when a key is
  renamed or its meaning changes.

## Building and testing

```bash
./gradlew applyAllPatches                  # applies Paper, Purpur and our patches
python3 scripts/revival/check-markers.py   # every hook survived patching
./gradlew :purpur-server:runRevivalTests   # every @RevivalTest under gg.hcfr.revival
./gradlew createPaperclipJar               # purpur-server/build/libs/purpur-paperclip-26.4*.jar
./gradlew :purpur-server:revivalLiveTestPlugin && python3 scripts/revival/live-tests.py   # live-server tests
python3 scripts/revival/live-tests.py --suite perf   # performance smoke test, switches off and then on
python3 scripts/revival/core-contract.py --core <built core checkout>                     # core's harnesses on the fork
```

- Live-server tests live in `purpur-server/src/revivalLiveTest/java` as a plugin. Two fake players on recording
  connections fight through the real packet handlers. Add a scenario there for every behaviour that only shows
  on a running server (packets, events, ticks).
- `--suite perf` is the performance smoke test: one fake player among mobs at night, run with the stock
  `revival.yml` and again with `scripts/revival/revival-perf-on.yml`. None of the ported code runs on an empty
  server, so add a check there for every ported feature a boot can't reach.
- `docs/revival/grimac-checklist.md` lists the anticheat checks that need a real client before a cutover.

- Tag tests with `@gg.hcfr.revival.RevivalTest`. Math and config tests are plain JUnit; tests that
  need registries add Paper's test extensions.
- Give every formula a golden-value test against numbers derived from 1.7.10, with the source line in a
  comment.
- `.github/workflows/revival-ci.yml` runs the first four steps, a boot check (stock, then every performance switch
  on), the performance smoke test and the combat live-server tests on every PR and on pushes to `ver/26.4`, and
  uploads the server jar and the API jar. The core contract step runs only when the `CORE_READ_TOKEN` secret is set,
  and reports without blocking. CI is the build of record: if you can't build locally, say so in the PR rather than
  claiming it compiles.

## Changing a hook

The applied sources are git repositories: `purpur-server/src/minecraft/java` (Minecraft),
`paper-server` and `paper-api`. After `applyAllPatches`:

1. Edit the applied source.
2. Commit it in that repository, as a new commit for a new mechanic, or amend the existing
   `RevivalPaper ...` commit (`git rebase -i` when it is not the last one).
3. Export our commits into the matching `features/` folder with their `1000+` numbers, and commit the patch
   files in this repository. A new patch gets its number once, by hand:

   ```bash
   git format-patch --zero-commit --full-index --no-signature --no-stat -N --start-number 1000 -o <features dir> -1 <commit>
   ```

   After that, `python3 scripts/revival/patches.py export` rewrites every patch file of ours from its commit
   (matched by subject), which is what you want after a rebase touched several.

   Don't use `rebuild*FeaturePatches` for this. It renumbers our patches to follow Purpur's (`0022-...`) and
   rewrites Purpur's own patch files.
4. Run `applyAllPatches` again. It rebuilds the applied sources from the patch files, which proves the export.

Hand-written patches are fine when you can't apply locally. Copy context lines exactly from the state
Purpur's patches leave behind, then let CI prove they apply.

## Updating Purpur or Minecraft

1. Merge Purpur's `ver/26.4` (remote `upstream`) into ours, by hand, about once a week. No job does this:
   Paper 26.4 is still experimental. Update the pinned commits at the top of `README.md` in the same PR, and
   keep our `README.md` when Purpur's changes.
2. Run `applyAllPatches`. If a `1000+` patch fails, fix the hook against the new code. Keep the hook
   minimal, and move logic into `gg.hcfr.revival` instead of growing the patch.
3. Run the marker guard and `runRevivalTests`. A new Minecraft sword without a damage entry, or a dropped
   hook, fails here instead of on a live server.

## Working on this repo

- Branch from `ver/26.4` (for example `revival/phase-2-knockback`), one PR per phase or fix. Never
  push to `ver/26.4` directly.
- This repository is a GitHub fork of PurpurMC/Purpur, so `gh` targets Purpur by default. Open PRs with
  `gh pr create --repo hcfrevival/RevivalPaper --base ver/26.4`.
- The maintainer reviews and merges. Don't merge your own PR.
- Keep diffs minimal: no reformatting or drive-by cleanup in upstream files.
- Commit messages and PR descriptions say what changed for a player or server owner, then how.

## Performance, threading, compatibility

- Combat hooks run on the hot path for every hit and every movement packet. Avoid allocation, boxing,
  streams and capturing lambdas there, and keep early exits for non-legacy hits first.
- Don't move work to another thread or weaken a thread check. Per-player combat state is owned by the
  entity's tick thread.
- Preserve vanilla and Paper behaviour, plugin compatibility and persistent formats for everything that
  isn't a legacy hit.
