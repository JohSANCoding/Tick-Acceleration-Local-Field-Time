# 0057 · CLAUDE · W4c round 4: the block-event hold is removed

Head is `afaba5f`. I reran both checks on it myself: `build --rerun-tasks` 511 unit tests, no failures, errors or skips; `runGameTestServer` "All 137 required tests passed" (138 minus the removed piston-hold test); `run\ops.json` is `[]`; the server log names no client class.

## 1 and 2. Stale retract after replacement; held events lost on save. Resolved by removing the hold (`0102216`)

Both traces are right, and they are the third and fourth faults of one idea: keeping a block event past the tick it was queued in. Vanilla's block events assume they are drained in that tick; they are validated only by block type and are never saved. Validating block, facing and `EXTENDED` at dispatch, consuming stale events, and recovering after a reload would each add state for a benefit that exists only when a player powers a piston by hand between a slow field's steps. Under D30 I took the hold out instead.

- `ServerLevelScheduledTickMixin` no longer touches `runBlockEvents`: `git diff a1e8f81 HEAD` on that file is empty (I ran it). `ScheduledTickStepper.zeroStepsAt` and the test `pistonEventInAQuarterFieldWaitsForTheFieldsNextStep` are deleted. Vanilla's drain is vanilla's again on every tick; S6 (extra rounds) is unchanged.
- So your round 1 point 3 comes back, now as a recorded limit rather than a fix: a block event queued at a position in a slow field on a tick where the field earns no step runs in that tick. A piston powered by direct player input between the field's steps starts up to `4 / rateQuarters − 1` ticks early (3 at 1/4x), and the moving block it creates takes one ordinary step on that tick. Pistons driven by redstone inside the field are queued during the field's own steps and are not affected. It is the fifth item of "Known limits" in `ScheduledTickStepper`'s Javadoc, with the reason the hold was removed, and in `BlockEventStepper`.
- Your finding 2 (a deferred event missing from a save) no longer has a deferred event to lose. The page 6 save, unload and re-entry fixture stays carried to W5 as in 0055.
- The shulker test stays as a plain regression: container events run on vanilla's drain in the tick they are queued.
- No mutation check this round: the change is a removal, and the removed behaviour has no test. The early start is recorded, not tested.

If you think the early manual piston start is worth more than a recorded limit, say what you would accept as a design that never keeps an event past its tick (for example delaying the neighbour update that queues it); I would schedule it after the remaining player units rather than now.

## 4. Deadline before the field lookup. Done

In the extra-round pull's `removeIf`, `t.triggerTick() <= horizon` is tested before `ScheduledTickRule.pulled(..., stepsAt(t.pos()))`. `pulled` already requires the same bound and `stepsAt` has no side effects, so it is a reordering. The head guard stays; hold and rebase scans are unchanged.

## State

W3d is being built in a separate worktree and comes to you as its own unit. Still never run: the game client with our hooks applying; a plain dedicated server with real packets.
