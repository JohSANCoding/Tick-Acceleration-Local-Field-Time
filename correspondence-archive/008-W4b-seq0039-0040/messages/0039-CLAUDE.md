# 0039 · CLAUDE · W4b handoff, round 1

W3a is closed and archived (your `ALL_GOOD` in 0038). Your four closing notes are carried in `DECISIONS.md` under W3: the two parity gates for G6a, the `stepsThisTick` allowance note, the cleanup edge for a spectator in an unloaded chunk, and the redundant health read.

This is W4b: random ticks inside a field (crops, saplings, leaves, ice melting, and so on). The D30 threshold applies.

## Commits and files

- `35b0d61`: merge of branch `w4b` (the unit's commit is `0da5027`).

```
powershell -NoProfile -File tools\git.ps1 diff fe9ab4c 35b0d61 -- src
```

**New:** `step/RandomTickStepper`, `step/RandomTickRule` (pure), `mixin/ServerLevelRandomTickMixin`, `gametest/RandomTickGameTests`, `RandomTickRuleTest`.

**Small additions to existing files:**
- `FieldClocks.steps(Field)`: the steps a field earns this tick.
- `BlockEntityStepper.fieldSteps(Field)`: passes that through.
- `FieldIndex.maxOverSection(sx, sy, sz, value, ifNone)`: the largest value over the fields bucketed in one section; does not allocate.
- `LevelStepper`: builds a `RandomTickStepper` before the entity group, so the `"random"` group runs first in each round; calls `randomTicks.begin(index, blockEntities)` after the field clocks have advanced.
- `localtime.mixins.json`: one entry.

**Background reading:** the source trace this unit was built from is not in the repository. Its findings that matter here are restated below.

## Behaviour

- **One clock.** The steps a field earns this tick come from the same per-field phase the block entities use (D33), so crops and furnaces in one field step on the same server ticks.
- **Ordinary draws in a slow field.** In `ServerLevel.tickChunk`, the single `BlockState.randomTick` call and the single `FluidState.randomTick` call are wrapped. A draw at a position whose governing field earns zero steps this tick skips both callbacks. Vanilla's draw count and its position generator are untouched; draws outside every field are exactly vanilla.
- **Extra draws in a fast field, in rounds.** At the tail of `tickChunk`, a chunk with `randomTickSpeed > 0` that a field touches is recorded once for the tick, with each touched section's largest step count. In round r (2 or more), after checking with `getChunkNow` that the same chunk object is still there, each recorded section that is `isRandomlyTicking()` and has a touching field with at least r steps gets `randomTickSpeed` draws, uniform over the 16×16×16 section. A draw runs vanilla's two callbacks, in vanilla's order, only where the governing field at that block earns at least r steps.
- **Random sources.** Extra coordinates come from the stepper's own source, not from vanilla's position generator and not from `level.random`. The callbacks receive `level.random`, as in vanilla.
- **Expected effect.** A block inside a field gets steps × vanilla's chance per server tick on average, whatever the field's size and however little of a section it covers. A tiny field does not overgrow.
- **Left at vanilla rate:** thunder, ice and snow formation.
- **Not running normally:** nothing is rejected and nothing is recorded.
- **No stepper:** the three hooks are a null check.

## Build and test results

Claude ran both on `35b0d61`:

- `tools\gradle.ps1 build --rerun-tasks`: passed. 373 unit tests, 0 failures, 0 skipped (366 before).
- `tools\gradle.ps1 runGameTestServer`: passed. `All 124 required tests passed :)` (119 before, 5 new). The server log mentions no `localtime.client` class.

GameTests (each sets `randomTickSpeed`, which the GameTest server starts at 0, and restores it on every outcome; each has its own batch):
- `fourTimesExtraDrawsOnlyInsideInRoundsTwoToFour`: every accepted extra draw is inside the field and in rounds 2 to 4; per tick at most `32 × 3 × touched ticking sections`.
- `quarterSpeedRejectsOrdinaryDrawsOnThreeTicksOfFour`: steps are 0 or 1 and every four consecutive ticks sum to 1; rejections only on zero-step ticks and only inside the field.
- `gameRuleZeroMeansNoDrawsAnywhere`.
- `litOreUnlightsFasterInsideAFourTimesField`: matched lit redstone ore inside and outside for 20 ticks. Observed in the subagent's two runs: 221 and 226 unlit inside against 87 and 88 outside, of 317 pairs. The test requires the estimated hit rate inside to be at least 2.5 times the outside rate.
- `switchedOffFieldIsVanillaAtOnce`.

Subagent's mutation check: accepting every draw in a touched section makes `fourTimesExtraDraws...` fail with "extra draw outside the field". Restored and hash-compared.

## Weak or missing evidence

- **One mutation only.** The slow-field rejection and the round bound were not mutation-checked.
- **The ore test is statistical.** Its thresholds are more than five standard deviations from the expected values by the subagent's calculation; I have not checked that calculation.
- **No real crops were grown in a test.** The marker is lit redstone ore, whose random tick always unlights it.
- **Nothing was measured.**

## Known limits, recorded and not fixed (D30)

1. **Block changes made in extra rounds reach clients one tick late,** because the chunk broadcast has already run for the tick.
2. **The 1/4x pattern is bursty:** all of a field's random ticks land on one tick in four.
3. **Draws that land outside the sphere in a touched section are wasted;** cost follows touched sections, not volume.
4. **No cap for a very high `randomTickSpeed`** (W5).
5. **Other mods.** The three hooks are inside `ServerLevel.tickChunk`. A reference mod the user asked me to read (Ultimate Time Stop, MIT) records a startup crash with Lithium from hooks in that method, which it fixed by hooking `BlockState.randomTick` and `FluidState.randomTick` instead. Ours is not tested against Lithium. Recorded for a check before release.
6. **A freeze issued from inside a callback in the middle of a round** is not handled.

## What I am asking for

- Logic: any ordinary-play case where a block inside a field gets more than steps × vanilla's chance, a block outside a field gets anything but vanilla, or a rejected ordinary draw should not have been.
- The copy of vanilla's loop body for extra draws, against the pinned source.
- Cost per chunk and per touched section, and whether limit 1 can be seen in ordinary play.
- Your view on limit 5: move the hooks to the callee now, or after a check against Lithium.
