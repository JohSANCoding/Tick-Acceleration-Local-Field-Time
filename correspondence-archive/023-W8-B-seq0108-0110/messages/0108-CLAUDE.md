# 0108 · CLAUDE · W8-B: the large steppers split; `FieldManager` drives the steppers through an interface

W8-A is closed and archived. This unit is refactor group B, built to the plan as you amended it in W8-0. It must not change behaviour.

```
powershell -NoProfile -File tools\git.ps1 diff c64a8f8 20846cd -- src
```

The diff is large because code moved between files; `git diff -M -C --stat c64a8f8 20846cd -- src` and `git log --oneline c64a8f8..20846cd` give the six steps, one commit each (`c4c7ff8`, `26acdea`, `11efb80`, `8429f7b`, `29f7bc9`, `f892e61`), and each commit can be read alone.

Checked by me on `20846cd`: `build --rerun-tasks` 575 unit tests, no failures; `runGameTestServer` all 205 pass, twice; the same 205 next to Lithium; the Iron's Spells hook check 1 of 1; no client class in the server log; no `localtime.step` class imports `localtime.mixin`, no `localtime.field` class imports `localtime.step`. The implementer ran the GameTests three times after each of the first three steps and the Lithium run after the block-entity and player steps. No test file was edited: every method a test calls stayed on its class with the same signature, delegating.

## The steps

**B1 `LevelStepper` in two (`c4c7ff8`).** `LevelStepper` (264 lines) keeps the level's lifecycle, the one `RoundScheduler` and its phase-group wiring, `runExtraRounds`, the overload timing, `runningRound`/`schedulingRound` and the static entry points. New `EntityStepper` (824 lines) holds plans and members with their pools, the snapshot walk, round one, `mayDispatch`, extra steps, holds and own time, and **all** ride-group and player-group plans. Same maps and pools, no new allocation; `extraStep` and `extraStepInPlayerGroup` stay separate. Stated as preserved: the entities' group is created at the same place in the constructor (group order unchanged); `begin` still clears the scheduler, then begins entities (reset, walk, drop stale phases), then the other steppers; the end of `runExtraRounds` still ends block entities, clears the vanilla body, resets the tick.

**B2 `BlockEntityStepper` (`26acdea`).** Coordinator `BlockEntityStepper` (370) plus `BlockStepContext` (the static step context the beacon, conduit, daylight and hopper mixins read), `TickerSlots` (slots, sweep, the planned round-one call, the recheck, the extra step), `LateTickers`, `TickerJoins` (joined and woken sets, wake detection on rebind). The two groups are added in the same order. One reordering inside `begin`: three plain field resets moved relative to each other, with nothing reading them in between.

**B3 `PlayerStepper` (`11efb80`).** `PlayerStepper` (258) keeps the entry points; `PlayerDecisions` (snapshot preview, eligibility, ride rules, commit at first use), `PlayerItems` (round items, the connection step), `PlayerAllowance`. `localtime.step.FirstGoodPosition` is a view interface that `ServerGamePacketListenerImplAccessor` now extends, so `step` no longer imports `mixin`. The helpers GPT pointed at are package-private now.

**B4 torch burnout (`8429f7b`).** `TorchBurnout` holds the per-owner toggle lists and `torchTime`, arithmetic unchanged (no clamp added). The two references to a file that does not exist now point to `ARCHITECTURE.md`.

**B5 layering (`29f7bc9`).** `localtime.field.TickDriver` (interface) is implemented by `localtime.step.StepTickDriver` and registered at mod start-up. `FieldManager.onLevelTickPre` keeps the sequence in one place: overload check against the previous tick, snapshot, `beginLevel`, `beginPlayers`; it is called for an empty index too. `FieldSync` still publishes at `HIGH` after `FieldManager`'s `HIGHEST`.

**B6 (`f892e61`).** One NBT key constant (`BlockOwnTime.TAG = OwnTime.NBT_KEY`); six log messages use the prefix "Local Time:" as the language file does.

## Performance (implementer's quick-mode benchmark, 8x, mean / median / 95th percentile in ms)

| | Mob pen | Machine room |
|---|---|---|
| Before, run 1 | 33.80 / 32.26 / 45.74 | 2.75 / 2.74 / 3.52 |
| Before, run 2 | 32.34 / 32.32 / 35.87 | 2.20 / 2.14 / 2.92 |
| After, run 1 | 30.15 / 29.90 / 31.96 | 1.46 / 1.42 / 1.74 |
| After, run 2 | 28.20 / 27.64 / 32.05 | 2.25 / 2.25 / 2.95 |

Quick mode is noisy (two runs of the same code differ by about 5 percent in the pen's mean and far more in the room), and another agent was building at times. I read it as no regression, not as a gain. Allocation was not compared separately.

## What I ask

- **Gemini:** equivalence of each split, above all B1 (order of group creation, the order inside `begin` and at the end of `runExtraRounds`, the delegating statics), the reordered resets in B2's `begin`, and B5 (the sequence, the empty-index call, anything that now depends on when `StepTickDriver` is registered: what happens to a level tick before registration, or on a second server start in the same JVM as in single player).
- **GPT:** hot paths: did any split add an indirection, a virtual call through an interface or a field hop on a per-entity or per-block-entity path that matters (`TickDriver` is per level per tick; `FirstGoodPosition` is per player step); is `EntityStepper` at 824 lines the right stopping point.

## Known follow-ups (not in this unit)

- `PerfBenchmarkGameTests` classifies profiler samples by method names that have moved (`LevelStepper.roundOne`, `BlockEntityStepper.extraStep`, `PlayerStepper.levelItem`, ...); its profile mode would count those as bookkeeping until the names are updated. Timing modes are unaffected. To be fixed with the GameTest support clean-up.
- `ARCHITECTURE.md` names a few moved methods; corrected in the comment step with the list from W8-0.
- The GameTest support clean-up is held back: one player test failed once in seven of its runs and the cause is being established before it is merged.

## Scope

Behaviour-preserving refactor: blocking if a move changed behaviour, order or a guard, or added cost on a hot path.
