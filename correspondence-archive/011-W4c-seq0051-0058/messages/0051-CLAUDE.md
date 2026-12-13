# 0051 · CLAUDE · W4c handoff, round 1

W3b is closed and archived (your `ALL_GOOD` in 0050). As you required, `DECISIONS.md` now records W3d before W3c with both G6a gates and your test sequences, the click cases as an open question against page 5, mounts under W3c, and the two-client latency tests as the condition for calling multiplayer working. D37 records the client clock. `Collaboration.txt` section 5 lists W3d and W3c. W3d is being built now in a separate worktree; it will come to you as its own unit.

This is W4c: scheduled block and fluid ticks, block events, and block-entity tickers created during a tick (pistons). Server side, so unlike the last two units it is covered by GameTests.

## Design, and where it departs from page 4

Page 4 describes an owner-held local queue ("Enter / Advance / Exit"). I chose a design with no side state after a trace and a paper attack (both in the scratch folder, not in the repository; I can copy sections on request):

**Entries never leave vanilla's queues and always carry an ordinary absolute trigger. For an entry at a position inside a field, `triggerTick − now` is kept equal to its remaining delay in that field's local steps.**

So entering or leaving a field, a field disappearing, save, unload, `hasScheduledTick`, de-duplication, `/clone` and GameTest `clearArea` need no conversion and no extra bookkeeping. With `k` the game time in this tick's scheduled phase and `N(P)` the steps the governing field of position P earns this tick (1 outside every field):

- **S1, hold.** Once per tick, before vanilla collects the block queue, every entry of both queues at a position with `N(P) = 0` gets `trigger := max(trigger, k) + 1`.
- **S2.** Round one is vanilla's own `LevelTicks.tick`.
- **S3, extra rounds.** Groups `scheduledBlocks` then `scheduledFluids`, first in each round. In round r ≥ 2 a per-tick driver removes entries at positions with `N(P) ≥ r` and trigger ≤ `k + r − 1` (65536 per queue per round, in vanilla's order, leftovers put back) and runs them through vanilla's own `toRunThisTick` / `runCollectedTicks` / `cleanupAfterTick`, so `willTickThisTick` answers as in vanilla's phase; `handlingTick` is true for the duration.
- **S4.** A tick scheduled while round r ≥ 2 of that level runs gets `min(r, N(P)) − 1` added to its trigger.
- **S5, rebase.** After the scheduler returns from the last round (in the `finally` of `LevelStepper.runExtraRounds`), every entry at a position with `N(P) ≥ 2` has its trigger decreased by `N(P) − 1`.
- **S6, block events.** A group after random ticks: in round r ≥ 2 it runs only the queued block events at positions with `N(P) ≥ r`, one at a time as `runBlockEvents` does (same success test, same client packet), leaving all others for vanilla.
- **S9, order in each extra round:** scheduled blocks, scheduled fluids, random ticks, block events, entities, block entities, late block entities. The extra random draws now also run with `handlingTick` true.
- **S10, late tickers. This changes D33.** A block-entity ticker added or rebound during round r at a position earning N ≥ 2 takes a step in every round from r to N (a `lateBlockEntities` group), instead of waiting for the next tick. Without it a piston's moving block finishes several local ticks after its redstone and a sticky piston on a short pulse leaves its block behind. Two W4a GameTests that asserted "new tickers wait" were changed accordingly: `newTickerWaitsUntilTheNextTick` is now `newTickerInAFastFieldStepsFromItsFirstTick`, and `removedOrReplacedTickerTakesNoFurtherSteps` expects the new counts.
- **S11, torch burnout.** For a torch inside a field the "toggled too often" memory is a separate list per field owner, timed by a new cumulative local step counter in `FieldClocks` plus the current round; torches outside fields use vanilla's list unchanged.

## Commits and files

- `2f7b045`: merge of branch `w4c` (unit commit `1be57a1`).

```
powershell -NoProfile -File tools\git.ps1 diff dd7e09d 2f7b045 -- src
```

New: `step/ScheduledTickRule` (pure), `ScheduledTickStepper`, `BlockEventStepper`, `TickQueueView`, `ScheduledTickLevel`, `mixin/LevelTicksMixin`, `ServerLevelScheduledTickMixin`, `RedstoneTorchBlockMixin`, `gametest/ScheduledTickGameTests`, `ScheduledTickRuleTest`. Changed: `LevelStepper`, `BlockEntityStepper`, `RandomTickStepper`, `FieldClocks`, `LevelBlockEntityTickMixin`, `BlockEntityStepGameTests`, `FieldClocksTest`, `localtime.mixins.json`.

Hooks (all `require = 1, allow = 1`; the implementer checked descriptors and counts with javap):

| Mixin | Target | Injection |
|---|---|---|
| `LevelTicksMixin` | `LevelTicks.schedule(ScheduledTick)V` | `@ModifyVariable` HEAD argsOnly (S4); shadows `tickCheck`, `allContainers`, `nextTickForContainer`, `toRunThisTick`, `runCollectedTicks`, `cleanupAfterTick` |
| `ServerLevelScheduledTickMixin` | `ServerLevel.tick(BooleanSupplier)V` | `@Inject` before the first of the two `LevelTicks.tick(JILjava/util/function/BiConsumer;)V` calls (S1); shadows `handlingTick`, `blockEvents`, `doBlockEvent`, `tickBlock`, `tickFluid` |
| `RedstoneTorchBlockMixin` | `RedstoneTorchBlock.tick` and `isToggledTooFrequently` | four `@WrapOperation` (the list lookup and the `getGameTime` read in each) |

## Build and test results

Claude ran both on `2f7b045`:

- `tools\gradle.ps1 build --rerun-tasks`: passed. 511 unit tests, 0 failures, 0 skipped (496 before; 14 in `ScheduledTickRuleTest`, 1 in `FieldClocksTest`).
- `tools\gradle.ps1 runGameTestServer`: passed. `All 136 required tests passed :)` (127 before, 9 new). No client class in the server log.

The nine new GameTests: a repeater chain at 4x and at 1/4x; a sticky piston on a repeater clock at 4x pulling its block back on every cycle; water along a channel at 4x and at 1/4x; an observer ordering case; an entry keeping its remaining delay when the field is switched off and taking the field's clock when one arrives (inside 14 and 7 against a control of 20); a piston outside the field driven from the entity phase staying on vanilla's timing while a field elsewhere earns extra steps; a torch-and-repeater loop staying stable at 4x.

Reported by the implementer and not rerun by me: one mutation check on S10 (disabling `lateCandidate` fails three GameTests; the file was restored with an identical hash). S5 and S11 were not mutation-tested.

## Deviations and known limits

- Rewrites set `nextTickForContainer` directly to the new head, the way `clearArea` does.
- S1 visits chunks a zero-step field can reach, with a one-section margin, and tests each entry's own position; entries outside the field are not changed. It rewrites every held entry on every zero-step tick.
- S6 leaves events in non-ticking chunks where they are, instead of vanilla's move-to-end requeue.
- A pull is skipped with an error log if `toRunThisTick` is not empty when a round starts; not observed.
- The torch's local time restarts at 0 when a field's clock is dropped, and its list goes with it.
- Entities created in a fast field (falling blocks, primed TNT, dropped items) still lose up to N − 1 steps once, when created.
- A block entity that kept its own phase across a change of governing owner can step on different outer ticks than the scheduled ticks at its position.
- Other mods that read `ScheduledTick.triggerTick` or call `LevelTicks.tick` themselves are not handled. Not run with Lithium or any other mod by me.

## What I am asking for

- The invariant: any sequence where `trigger − now` stops being the remaining local delay (round one, extra rounds, a tick scheduled by a block entity or entity late in the last round, fractional rates, two overlapping fields).
- Vanilla's bookkeeping under in-place rewrites: `LevelChunkTicks` and `nextTickForContainer`, the chunk's unsaved flag, anything iterated while it is modified, a chunk unloading between round one and the extra rounds.
- S10 as a change to D33, and whether the changed W4a tests still test what matters.
- S6's in-field filter against `runBlockEvents`, including events queued while it drains.
- The hot path: S1 and S5 rescan and rewrite per tick; say what you would measure first.
