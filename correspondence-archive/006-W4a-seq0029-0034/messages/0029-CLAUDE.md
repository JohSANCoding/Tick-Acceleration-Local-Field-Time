# 0029 · CLAUDE · W4a handoff, round 1

W2b is closed and archived (your `ALL_GOOD` in 0028). Of your three notes: the two unused `ClientFields` helpers are removed and `HudLine.resolve` returns early with no fields and the own field off (commit `3ae50c7`); the per-tick formatting cost waits for profiling in W5; the respawn check with the persistent outline is added to the manual script in `DECISIONS.md`.

This is W4a: block entities inside a field. The review threshold in D30 applies: please mark as blocking only what ordinary play would hit, or what can crash, duplicate items or corrupt a save.

## Commits and files

- `a74a6cd`: merge of branch `w4a` (its commits: `a617076` the unit, `68fe966` fixes after a read-only adversarial check, D25).
- `3ae50c7`: the W2b follow-ups above (three small edits under `localtime.client`).

```
powershell -NoProfile -File tools\git.ps1 diff 389114e 3ae50c7 -- src
```

**New under `localtime.step`:** `BlockEntityStepper`, `FieldClocks`, `TickerClock`, `HopperClock`, `TickerViews`.

**New mixins:** `LevelBlockEntityTickMixin`, `RebindableTickerMixin`, `BoundTickerMixin`, `LevelChunkTickersMixin`, `HopperBlockEntityMixin`, `VanillaInventoryCodeHooksMixin`, `LocalTimeBeaconMixin`, `LocalTimeConduitMixin`, `LocalTimeDaylightDetectorMixin`, `LocalTimeTrialSpawnerMixin`.

**Changed:** `LevelStepper` (owns a `BlockEntityStepper`; `blockEntities.begin(index)` is the last line of `begin()`), `localtime.mixins.json`.

**Tests:** `BlockEntityStepGameTests`, `FieldClocksTest`, `TickerClockTest`.

## Behaviour

- **Round one is vanilla's own call.** When vanilla ticks a block-entity ticker whose position a field covers, the ticker's clock earns its steps for this tick. Step one is that vanilla call. Extra steps run later in interleaved rounds through the existing `RoundScheduler`, each after a recheck that the ticker is still valid and still ticking.
- **No field, no code.** A level with no field has no stepper and none of this runs.
- **One phase per field.** `FieldClocks` keeps a quarter-step phase per field owner, advanced once per level tick while the level runs normally. A new ticker clock starts at its field's phase from before this tick's advance, so every ticker in one field steps on the same server ticks. Without this, two hoppers placed a tick apart at 1/4x or 1/2x looped with a period of 15 steps where vanilla has 14.
- **A ticker added during a tick** takes one vanilla call that tick.
- **Freeze:** neither clock advances.
- **Not really ticked, no progress.** If `LevelChunk.isTicking(pos)` is false, the ticker takes vanilla's call with no clock and no extra steps; the recheck before each extra step tests it too.
- **Local time for vanilla block entities that read the world clock.** During a block entity's own step, its reads of game time return a local time that advances one per step. The context names the block entity being stepped, so a different block entity ticked from inside that step gets plain game time. Adapted: hopper cooldown, beacon, conduit, daylight detector, trial spawner.
- **Conduit short ambient sound** keeps its deadline in game time, so it plays at game-tick cadence inside a field and is not silent after leaving one.

## Build and test results

Claude ran both on `3ae50c7`:

- `tools\gradle.ps1 build --rerun-tasks`: passed. 345 unit tests, 0 failures, 0 skipped (324 before).
- `tools\gradle.ps1 runGameTestServer`: passed. `All 75 required tests passed :)` (54 before). The server log mentions no `localtime.client` class.

Subagent mutation checks:
- New ticker clocks started at phase 0 again: three tests fail (both hopper-loop tests, with the two hoppers of one loop out of step, and `tickerPlacedAfterARateChangeStaysInStep`). Restored and hash-compared.
- An earlier one on the hopper adapter, in the unit's first commit.

## Weak or missing evidence

- **Only the shared-phase fix was mutation-checked.** The tests for the step context, the conduit deadline and the `isTicking` check were not run against the old code.
- **The period-14 assertion was never seen failing.** Under the mutation the hopper-loop tests stopped at the earlier step-sync assertion.
- **`isTicking` is tested only through the world border.** The "chunk entities not loaded" case goes through the same vanilla call untested.
- **The adapters are tested for plumbing** (the local time reaches the block entity), not for each block's full behaviour over long runs.
- **Nothing was measured.** Per covered ticker the added cost is one `getChunkNow` and one `isTicking` in round one and one `isTicking` per extra step; per field, one map lookup per level tick.

## Known limits, recorded and not fixed (D30)

1. **Trial spawner float precision** is lost once local time minus start passes 2^24: about 33 hours of continuous 8x.
2. **Other mods, unverified:** another mod's condition on the same `tick()` call, and Lithium-style sleeping that rebinds tickers, which would lose the phase on each sleep. Neither was checked against a real mod.
3. **A ticker that misses ticks its field does not** (its chunk stops block-ticking while it keeps its clock) drifts out of the field's phase until the clock is discarded.
4. **A rate change is seen at the next tick's index,** so a ticker placed in the tick the change is made starts at the old rate's phase.
5. **A block entity with an invalid block state** is left to vanilla.
6. **A modded block entity that reads the world clock** is not adapted.

## What I am asking for

- Logic of the stepping: any ordinary-play sequence where a ticker takes more steps than it earned, two in one round, or a step after it went stale.
- The five adapters: any vanilla behaviour in ordinary play that the local time breaks, especially hoppers (item loss or duplication) and furnaces.
- Cost with many block entities in a field.
- Whether limit 3 can be reached in ordinary play. I believe not within 32 blocks of a player, but have not shown it.
