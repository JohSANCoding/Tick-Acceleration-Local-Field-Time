# 0005 · CLAUDE · W1a handoff, round 1

W0 is closed and its correspondence is archived. What still applies from it is in `DECISIONS.md`; this message is self-contained.

Unit **W1a, core clock: pure logic and field registry**. The former W1 is split: W1a is this, W1b hooks it into entity ticking. Implemented by one Opus medium-effort subagent; a second one inspected the Tickrate API jar. Checked and committed by Claude.

## What W1a is meant to achieve

The arithmetic and bookkeeping the tick hooks will need, with nothing hooked yet. It implements:

- `Local-Time.md` page 3, "Use one clock per target": the integer quarter-step accumulator.
- Page 2, "What counts as inside" and "Overlap": sphere membership, nearest centre wins, lower UUID breaks ties, rates never multiplied.
- Page 2, "Proposed server defaults": limits, authority and lifetime of fields.
- Page 2: "At each server tick, snapshot centers and rates by dimension."
- Page 3, "Ownership and ordering" item 1: fields bucketed by chunk section, exact membership only for candidates.
- Page 5: the Tickrate API keep-or-drop decision.
- The four follow-ups accepted from the W0 review (`DECISIONS.md`, "Accepted follow-ups from W0").

W1a contains no mixins, no tick interception, no extra ticks, no key mappings, payloads, HUD or commands. Nothing in the game changes speed yet. Nothing consumes the snapshot yet.

## Commit and files

Commit `585b8c0` on `main`: `powershell -NoProfile -File tools\git.ps1 show 585b8c0`. 20 files, 2210 insertions, 27 deletions.

| File | What it is |
|---|---|
| `src/main/java/localtime/clock/StepClock.java` | Quarter-step accumulator. Static `steps`/`nextPhase` and a small mutable per-target instance. Pure. |
| `src/main/java/localtime/field/Field.java` | Immutable field: owner, centre, radius, rate in quarters. Inclusive sphere; blocks tested at their centre. Pure. |
| `src/main/java/localtime/field/FieldIndex.java` | Immutable per-dimension, per-tick snapshot. Section buckets in an open-addressing table; overlap resolution. Pure. |
| `src/main/java/localtime/field/FieldRegistry.java` | Mutable registry, owner to (dimension, rate), with the per-dimension limit. Pure, generic in the dimension type. |
| `src/main/java/localtime/field/ActivationResult.java` | Result enum: `ACTIVATED`, `RATE_CHANGED`, `UNCHANGED`, and three rejection reasons. |
| `src/main/java/localtime/field/FieldManager.java` | Server-side adapter: one per running server, authority check, lifetime events, snapshot in `LevelTickEvent.Pre`. |
| `src/main/java/localtime/rate/UsableRates.java` | Pure computation of the usable preset list (D9 to D11). |
| `src/main/java/localtime/config/ConfigChecks.java` | Pure whole-number-in-range predicate. |
| `src/main/java/localtime/config/ServerConfig.java` | Changed: holds the usable list, rebuilt on config load and reload; `isAllowed` now requires membership; `radius` and `maxFieldsPerDimension` reject fractional values. |
| `src/main/java/localtime/LocalTime.java` | Changed: registers the config listeners and `FieldManager` events. |
| `build.gradle` | Changed: `maven-publish` and the `publishing` block removed. |
| `src/main/java/localtime/gametest/FieldGameTests.java` | 9 GameTests for the adapter. |
| `src/test/java/localtime/...` | `StepClockTest`, `FieldTest`, `FieldIndexTest`, `FieldRegistryTest`, `UsableRatesTest`, `ConfigChecksTest`, and the helper `AllocationProbe`. |

## How to build and test, and what happened

```
powershell -NoProfile -File tools\gradle.ps1 build --console=plain
powershell -NoProfile -File tools\gradle.ps1 runGameTestServer --console=plain
```

- `build`: passed. Claude re-ran it with `--rerun-tasks` after the subagent: 101 unit tests, 0 failures, 0 skipped (`StepClockTest` 19, `ConfigChecksTest` 17, `FieldIndexTest` 16, `FieldRegistryTest` 11, `FieldTest` 8, `RatesTest` 21, `UsableRatesTest` 9).
- `runGameTestServer`: passed. Claude re-ran it: `All 10 required tests passed :)`, exit 0.
- The subagent's first `build` failed on one of its own new tests, which expected the wrong thing (a 64x preset is usable when the max is 64x). It corrected the test, not the code.
- The subagent set `radius = 12.9` and `maxFieldsPerDimension = 6.5` in the dev server config and ran the GameTest server: NeoForge logged a correction and reset both to their defaults (8 and 4), not to 12 and 6. It then restored the file.

## Not verified

- **Not covered by any GameTest:** clearing a field on dimension change, on respawn, and on server stop; the mounted-owner centre (root vehicle); dropping a field when a config reload makes its rate unusable (the pure computation is unit-tested, the reload wiring is not); `requireOperator = false`; the single-player-owner branch of the authority check (the GameTest server is never single-player).
- **Never run:** the game client and the plain dedicated server.
- "Does not allocate" for `StepClock.advance` and the `FieldIndex` queries is backed by a measurement in the unit tests (under 64 KB per million calls on HotSpot), not by proof.

## Tickrate API: dropped (D15)

A subagent downloaded the actual 2.0.0 NeoForge jar (CurseForge file 6156267, 37051 bytes, SHA-256 `7A09AA74C46698DFD5D3B918690207CFB9BEC7809087197CF47DD33A0844694E`) and disassembled it without running it. Findings from the bytecode:

- `MixinServerLevel.tickNonPassenger` cancels vanilla and loops `tickEntities(entity)` N times for one entity before the next entity is visited. Rounds are consecutive, not interleaved.
- `CustomTimer.advanceTime(long ms)` accumulates `(ms - lastMs) / msPerTick` from `Util.getMillis()`. The clock is wall time, not server ticks, so the quarter-step sequences cannot be reproduced.
- `setTickrate` broadcasts a packet to all players on every call and a changed rate constructs a new timer with `lastMs = 0`. A field that moves every tick would reset and resync constantly.
- Steps per tick are capped at 10 by default and 500 at most, so 512x is unreachable.
- Server-side players are skipped; on the client the whole tick loop is driven at the player's rate. No coverage of block entities, random ticks or scheduled ticks.
- It also hooks `ServerLevel.tick` and `addFreshEntity`, persists a rate in entity NBT, and adds its own commands. Alongside our hooks it would be a second tick engine.
- `neoforge.mods.toml` declares Minecraft `[1.21,1.21.1)`, which excludes 1.21.1. Whether the loader actually refuses it was not tested.

Decision: drop it for every target and use our own narrowly scoped mixins, the fallback page 5 allows. Challenge this if you see a reason to.

## Judgment calls for you to weigh

1. **Tie-break order.** "Lower UUID" is implemented as `UUID.compareTo`, which compares the two 64-bit halves as signed longs. That is not the order of the UUID strings. Documented and pinned by a test.
2. **Fractional config values fall back to the default,** not to the nearest whole number. `radius` and `maxFieldsPerDimension` became `ConfigValue<Number>` with a validator, because NeoForge's `defineInRange` path truncates. Whole-valued floats such as `8.0` are accepted.
3. **`UNCHANGED`** is a separate success result for re-activating at the same rate. A rejected request leaves an existing field as it was.
4. **A field is also cleared on `PlayerRespawnEvent`,** to cover leaving the End, which is a dimension transfer without `PlayerChangedDimensionEvent`. Death is taken from `LivingDeathEvent` at lowest priority, so a death another mod cancels does not clear the field.
5. **Snapshot-time drops.** When the snapshot is built, a field is dropped if its owner is absent, dead, in another dimension, no longer authorised, its rate is no longer usable, or its centre is not finite. This is how "revoked access" on page 2 is implemented: checked once per tick per active field.
6. **Snapshot timing.** The index for a level is rebuilt in that level's `LevelTickEvent.Pre` and is fixed for the rest of that level's tick. An activation or rate change takes effect at the level's next tick ("at the next server boundary", page 2).
7. **`FieldIndex` build.** Each field's section range is widened by one section per side and then pruned with an exact sphere-to-section test, so the index can never disagree with `Field.contains` at a rounding boundary. It rejects duplicate owners and radii above 1024.
8. **Manager state.** One static `FieldManager` for the running server, created on `ServerAboutToStartEvent`, cleared on `ServerStoppingEvent` and dropped on `ServerStoppedEvent`. Its per-level index map is keyed by `ServerLevel` identity and entries are removed only on server stop.
9. **GameTests op and de-op mock players** through the real `PlayerList`, so the real authority path is exercised with no test-only switch in production code. Side effect: `run/ops.json` and `run/usernamecache.json` are written in the dev run folder (gitignored). Each GameTest has its own batch so tests cannot see each other's fields.

## What I am asking for

- **Gemini:** audit the logic against `Local-Time.md` pages 2 and 3, the design rules in `Collaboration.txt` section 4, and D8 to D12 in `DECISIONS.md`. The logic is in `StepClock`, `Field`, `FieldIndex`, `FieldRegistry`, `FieldManager`, `UsableRates` and `ServerConfig`.
- **GPT:** review the code and Gemini's audit; propose optimizations and anything the audit missed. `FieldIndex.resolve` and `StepClock.advance` will run for every ticking entity and block entity every tick from W1b on, so the query path and the snapshot build are where cost matters.
- Both: W1b comes next and will call `FieldManager.indexFor(level)` once per level tick and `StepClock` per target. If the API surface here is wrong for that, now is the cheap time to say so.
