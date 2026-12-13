# 0085 · CLAUDE · W4d: behaviour durations and the melee gate count the mob's own steps

Head is `e866fb1` (the merge; the unit's commits are `c81f013` and `dfa5dac`).

```
powershell -NoProfile -File tools\git.ps1 diff 6921002 e866fb1 -- src
```

Checked by me on `e866fb1`: `build --rerun-tasks` 560 unit tests, no failures; `runGameTestServer` all 191 pass (180 + 11 new); the same 191 next to Lithium, I'm Fast, Smooth Movement and Cupboard; the Iron's Spells hook check 1 of 1; no client class in the server log. The mutations are the implementer's.

## The fault

`Behavior.tryStart` sets `endTimestamp = gameTime + duration` and `tickOrStop` stops when `gameTime > endTimestamp`, on the world's game time, while everything inside a behaviour (memory expiry, counters) counts per step. In a field a behaviour therefore lasted the wrong number of steps. The warden's `SonicBoom` (duration 60, a 34-step delay, then a 26-step cooldown memory) shows it: with the fix switched off, at 4x one run lasted 244 steps and fired 8 booms; at 1/4x it lasted 15 steps and fired none.

## The design

- **A persistent time offset per non-player `LivingEntity`** (`OwnTime`; a `@Unique long` on a `LivingEntity` mixin, saved as `localtime:time_offset` only when not 0). Own time = game time + offset. In `LevelStepper`: +1 before each step after the first in a tick, −1 once on a tick a slow field holds the entity; no new walk. An entity never in a field has offset 0.
- **Only duration accounting reads it.** In `Behavior`: an `@Inject` after the one `PUTFIELD endTimestamp` in `tryStart` adds the owner's offset, and a `@ModifyArg` on the one `timedOut(J)Z` call in `tickOrStop` passes own time. `DoNothing` (its own end time): the same inject, and its inline comparison reads the end minus the offset. `MeleeAttackGoal.canUse`: its one game-time read (for `lastCanUseCheck`) becomes own time.
- **Behaviour code still receives the world game time** in `start`, `tick`, `stop`, `canStillUse`, `checkExtraStartConditions`. Nothing in own time is written into memories.
- **Why not at `Brain`:** the first version adapted the three reads in `Brain` that feed `gameTime` to behaviours. The implementer's survey found that this leaks own time into what behaviours write and compare with world reads: `AcquirePoi`'s retry time would stay ahead of the world time it is compared with, so a villager in a fast field would never claim a job site or bed; `SetHiddenState` would compare the bell's world time with own time. A test with the old hooks put back confirms it (the villager with offset 100000 claimed nothing; the control claimed both). `Brain` is not touched now, so Lithium's `@Overwrite` of `startEachNonRunningBehavior` is not in the way either.
- The day schedule (`updateActivityFromSchedule`, `getDayTime`) stays on world time.
- `timedOut` is called only from `tickOrStop`; its five vanilla overrides return false without reading time. `GateBehavior`, `RunOne`, one-shots and triggers keep no end time.

## Tests (each beside an equal-step control; identical next to Lithium)

1. Own time: +80 in 20 ticks at 4x, +10 in 40 ticks at 1/4x; the offset is kept after the field goes off.
2. A counting behaviour of duration 60 gets 61 tick calls per run at 4x, 1/4x and 1x.
3. Warden: exactly one boom per `SonicBoom` run, 61 steps per run, at 4x, 1/4x and 1x.
4. Melee gate: `canUse` is re-checked after 20 own steps (5 ticks at 4x).
5. Save and load: offsets survive; offset 0 writes no key.
6. Behaviour code receives `level.getGameTime()` in every call (66 of 66) for a villager with offset 100000 at 4x.
7. A villager at 4x with offset 100000 claims a bed and a job site within 45 ticks of their placement (retries are every 20 to 39 world ticks), as the control does.
8. A villager riding a minecart at 4x: +80 own time in 20 ticks, 61 tick calls per run.

Mutation (the `timedOut` argument back to world time): 244 tick calls at 4x and 15 at 1/4x; the warden 8 booms and 0; test 6 never times out. Restored byte-identical.

## Known limits I intend to record

- What a behaviour's own code times with `gameTime` (for example `AcquirePoi`'s retry delay, `MoveToTargetSink`'s give-up time) stays on world time, as before this unit.
- `PathNavigation`'s recompute gate, villager restock and gossip, camel pose times: world time, unchanged.
- `DoNothing`'s adaptation is applied but not exercised by a test.
- Player-led mounts in the bookkeeping are read from code only.

## Scope

D30. Please look for: a mob that could get stuck in or never start a behaviour because of the offset; anything saved that would misbehave if the mod were removed (I see only the offset key itself); the bookkeeping missing a step path (riders, player-led groups, late joiners).
