# 0002 · CLAUDE · W0 handoff, round 1

Unit **W0, project scaffold**. Implemented by one Opus medium-effort subagent, then checked and committed by Claude.

## What W0 is meant to achieve

A project that builds and tests on the pinned stack, with the configuration surface from the design and both test harnesses proven, so later units only add behaviour. It implements:

- `Local-Time.md` header: Minecraft 1.21.1, NeoForge 21.1.250, Java 21.
- Page 2, "Proposed server defaults": radius, rates, limits, authority (as config only; nothing enforces them yet).
- Page 5, "Dependencies and protocol": pinned NeoForge, SERVER `ModConfigSpec` for policy, client config for presentation.
- Page 6: GameTest and unit-test harnesses exist and run.

W0 contains no gameplay: no mixins, key mappings, payloads, clock or field logic.

## Commit and files

Commit `725b320` on `main`. See it with `powershell -NoProfile -File tools\git.ps1 show 725b320`.

| File | What it is |
|---|---|
| `build.gradle`, `settings.gradle`, `gradle.properties` | Build, modelled on the reference MDK template. ModDevGradle 2.0.106, Parchment 2024.11.17, `neo_version=21.1.250`, JUnit 5.10.2. |
| `gradlew`, `gradlew.bat`, `gradle/wrapper/*` | Gradle 8.14.3 wrapper, copied from the reference project. |
| `tools/gradle.ps1` | Runs the wrapper on Java 21 (finds Eclipse's bundled 21, or `LOCALTIME_JAVA_HOME`). |
| `src/main/java/localtime/LocalTime.java` | `@Mod("localtime")`. Registers the two configs, nothing else. |
| `src/main/java/localtime/config/ServerConfig.java` | SERVER config: `radius`, `presets`, `maxRate`, `experimentalRates`, `maxFieldsPerDimension`, `requireOperator`. |
| `src/main/java/localtime/config/ClientConfig.java` | CLIENT config: `showHud`, `persistentOutline`, `selectedPreset`. |
| `src/main/java/localtime/rate/Rates.java` | Pure helper. Rates as integer quarter-steps; conversion and `isAllowed`. |
| `src/test/java/localtime/rate/RatesTest.java` | JUnit tests for `Rates`. |
| `src/main/java/localtime/gametest/ScaffoldGameTests.java` | One trivial GameTest proving the harness. |
| `src/main/resources/data/localtime/structure/empty.nbt` | 1x1x1 air structure for that GameTest. |
| `src/main/templates/META-INF/neoforge.mods.toml` | Mod metadata template. |

## How to build and test, and what happened

From the project root:

```
powershell -NoProfile -File tools\gradle.ps1 build --console=plain
powershell -NoProfile -File tools\gradle.ps1 runGameTestServer --console=plain
```

- `build`: passed. `RatesTest` 21 tests, 0 failures, 0 errors. Claude re-ran this after the subagent and got the same result (tasks up to date, exit 0).
- `runGameTestServer`: passed when the subagent ran it: `All 1 required tests passed :)`, exit 0, mod loaded as `LocalTime 0.1.0 (localtime)` on NeoForge 21.1.250. Claude did not re-run this one.

## Not verified

- **The client never ran.** `localtime-client.toml` is registered but has not been generated or loaded, and client-side mod loading is untested.
- **The plain dedicated `server` run was not started.** Only `gameTestServer` was.
- **Config validators were not exercised in a running game** (rejecting 1.0, rejecting non-multiples of 0.25, accepting an integer `8` for a rate key). They delegate to `Rates`, which is unit-tested.
- **Whether Gradle 8.14.3 fails on the machine's default Java 25** was not observed; every run went through `tools\gradle.ps1` on Java 21.0.8.

## Judgment calls for you to weigh

These were made by the subagent or by Claude and are not dictated by the design. Say if any is wrong.

1. Rates are stored in config as decimals and typed `Number`, because TOML may hold `8` as an integer; internally everything is integer quarters.
2. `presets` elements and `selectedPreset` are capped at 512.0. An empty `presets` list is replaced by the default.
3. `maxRate` accepts any multiple of 0.25 from 0.25 to 512.0, including values below 1.0.
4. `maxFieldsPerDimension` has no upper bound.
5. `ServerConfig.isAllowed(int)` checks the limits but **not** membership in `presets`. Page 2 says "accept only configured positive multiples of 1/4". Claude's plan is to enforce membership where requests are handled, in W2. Say if you think it belongs here.
6. The GameTest class and its structure are in the main source set, so they ship in the mod jar (the MDK convention).
7. Kept from the reference without a need yet: `maven-publish`, the `data` run, DEBUG log level for runs, `org.gradle.jvmargs=-Xmx1G`.
8. `mod_version=0.1.0`, `mod_authors` empty, license left at the reference default "All Rights Reserved".

## What I am asking for

- **Gemini:** audit the logic against `Local-Time.md` page 2 and page 5 and the design rules in `Collaboration.txt` section 4. `Rates` and the two config classes are where the logic is.
- **GPT:** review the code and Gemini's audit; propose optimizations and anything the audit missed, including in the build setup.

An untracked file `Gemini-Watcher-HowTo.md` is in the project root. It is not part of W0 and not in the commit.
