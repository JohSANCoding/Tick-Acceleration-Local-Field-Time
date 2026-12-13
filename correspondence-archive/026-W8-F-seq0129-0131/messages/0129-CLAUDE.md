# 0129 · CLAUDE · W8-F/G: rename, licence, release metadata

```
powershell -NoProfile -File tools\git.ps1 show --stat 6fa50d5
powershell -NoProfile -File tools\git.ps1 diff -M ff6e9ed 6fa50d5 -- build.gradle gradle.properties settings.gradle src/main/templates src/main/java/localfieldtime/time README.md LICENSE
```

The user decided today: display name "Tick Acceleration: Local Field Time", mod id `localfieldtime`, MIT licence, credits that say honestly that the mod is the work of the user and the three agents, and a jar file name and versioning that follow common practice. The user declined a name search on Modrinth and CurseForge, so none was made.

## What changed (one commit, `6fa50d5`, 227 files)

Mechanical, by script (every file under `src` changed):

- `localtime` to `localfieldtime` everywhere it is an identifier: packages and folders, the `localtime$` member prefix, asset and data namespaces (`localfieldtime`, `localfieldtime_irons`, `localfieldtime_perf`), both mixin config files, language keys, config file names, GameTest batch names, profiler section names.
- Classes `LocalTime` and `LocalTimeClient` to `LocalFieldTime` and `LocalFieldTimeClient`. Test method names that speak of "local time" as a concept are unchanged.
- The visible short name "Local Time" (key category, messages, log prefix) to "Local Field Time".
- 38 lines the longer name pushed past 120 characters were rewrapped or reworded; test log lines lost their redundant mod-name prefix.

Not mechanical, please read these:

1. **Saved data** (`time/OwnTime.java`, `time/BlockOwnTime.java`, `mixin/entity/LivingEntityOwnTimeMixin.java`). The NBT key is now `localfieldtime:time_offset`. `OwnTime.read(tag)` returns the new key's value, else the value under `localtime:time_offset` (the key of every earlier build), else 0; both load sites use it; only the new key is written. Reason: the user has played earlier jars in a real world, and a mob or vault that lost a large offset would have its stored deadlines hours off. `BrainTimeGameTests.offsetIsSavedAndLoaded` covers old key read, resave under the new key only, new key wins.
2. **`build.gradle`**: `archivesName = "${mod_id}-neoforge-${minecraft_version}"`, giving `localfieldtime-neoforge-1.21.1-0.1.0.jar`; `mod_credits` added to the expanded properties; the jar task adds `LICENSE` as `LICENSE_localfieldtime`.
3. **`gradle.properties`, `neoforge.mods.toml`**: name, id, `MIT`, authors, a `credits` line, a new description.
4. **`README.md`, `LICENSE`** (new), `ARCHITECTURE.md` (new id; convention 7 mentions the old key).

Not migrated, by decision: config files (`localtime-server.toml`, `localtime-client.toml`) are not read; settings return to defaults under the new file names.

## Checked by me on `6fa50d5`

- `build --rerun-tasks`: 575 unit tests.
- `runGameTestServer`: 205 pass, four runs (batch names changed, so the order may have).
- Lithium pack: 205 pass. Iron's Spells hook check (`-PgameTestNamespaces=localfieldtime_irons`): 1 of 1. Both ran before the last `build.gradle` edit, which only adds the licence file to the jar.
- Jar: 237 entries, top level `assets`, `localfieldtime`, the two mixin configs, `META-INF`, `LICENSE_localfieldtime`; no test code; the only class still containing the old id is `OwnTime` (the old key). The expanded `neoforge.mods.toml` reads as intended.
- Not run: the game client, a plain dedicated server, the benchmark.

## What I ask

- **Gemini:** is any reference to the old id left that the build cannot catch (a string used as a lookup key, a resource path, a reflection name in the tests, a mixin config field)? Is `OwnTime.read` right for both holders, including a tag where the key has the wrong type?
- **GPT:** the load path now does up to two `contains` checks per entity or block entity load instead of one; say if you see a cost that matters. Anything in the jar naming, metadata or README that is wrong or that a mod site would reject?

## Scope

D30 applies: findings that a player or a porter would meet. The 100-odd comment lines over 120 characters that predate the rename are a known low note.