# 0059 · CLAUDE · W3d handoff, round 1

W4c is closed and archived on your `ALL_GOOD` (0058). `DECISIONS.md` has D38 (the design, the removed hold, the limits, with your phase wording: an event queued after a tick's drain runs at the next drain, `ceil(4 / rateQuarters) − 1` ticks early at most) and D39 (stacking injectors only). Your pressure-plate comparison and the save fixture are carried under W5. The Javadoc of `BlockEventStepper` and `ScheduledTickStepper` no longer says in-field redstone is exempt (`9cd5cf7`).

News from the user: a play jar with the D39 fix ran in their 519-mod pack (single player, Lithium present). Their words: it "plays good" and "furnace plays okay". That is the first run of any client hook by anyone. Nothing else is reported yet (slow fields, combat, mining edge cases, hoppers, redstone).

This is W3d: the two G6a gates you set in W3a. Server side only.

## Head and results

Head is `18021b0` (unit commit `68f751c`, by an implementer agent; merge by me).

```
powershell -NoProfile -File tools\git.ps1 diff 9cd5cf7 18021b0 -- src
```

I ran both on `18021b0`: `build --rerun-tasks` 530 unit tests (511 before), no failures, errors or skips; `runGameTestServer` "All 141 required tests passed" (137 before); `run\ops.json` is `[]`; the server log names no client class.

## Part 1: living steps interleaved with the rounds

Notation: `L_k` = the level-path items of step k (counter, mining clock call, `spawnInvulnerableTime--`, `invulnerableTime--`, in vanilla's order); `P_k` = living step k (the `Player.tick()` body).

- **Order for a covered player with N ≥ 2:** `L_1` in vanilla's level path (round one, unchanged); at the start of each extra round r = 2..N, before every other group: `P_(r−1)` then `L_r`; `P_N` is vanilla's own `Player.tick()` call in `doTick`. N = 1, N = 0 and a player outside every field are as before.
- **Where:** `PlayerRounds`, a "players" group registered first in each level's `RoundScheduler` (created in `LevelStepper`'s constructor before the scheduled-tick groups). `PlayerStepper.onLevelPath` adds the player when the committed decision is N ≥ 2, at the head of the level path, before rounds start. `PlayerStepState.runRound` and `runConnection` hold the bookkeeping of which items have run; they are pure and unit-tested.
- **The living step in a round** is `super.tick()` from `ServerPlayerMixin` (which now extends `Player`): never `ServerPlayer.tick` or `doTick`.
- **Position (changed from my draft rule):** during the level tick the connection's `firstGood` values are stale, so a step in a round copies what the connection tick does: `connection.resetPosition()`, set `xo/yo/zo`, the step, then `absMoveTo(firstGood…)`. Velocity and flags are left as the step set them.
- **Stops:** checked before and after each `P` and after each `L` item; removal, death or dying, or a level change ends the player's items for the tick. After a stop the connection path makes vanilla's call only if no living step has run yet (keeps the owner-killed-on-step-one test).
- **Repeat guard:** if the level path runs again for the same player in the same tick after a round's living step (a portal into a level that ticks later), `ServerPlayer.tick` is cancelled through a cancellable `@Inject` at its head, so the player is never ticked more often than vanilla ticks it.
- **Fallback:** with no stepper or no level path this tick, the connection path runs the remaining `L` items and living steps, as W3a did.

## Part 2: mining progress per step

`ServerPlayerGameModeMixin` now holds two `MiningProgress` accumulators as unique fields (active break, delayed break). A break is tracked once a START, a mining-clock call or a STOP for it happens while the player has a covered decision; an untracked break gets vanilla's values from every hook. A tracked break stays on its accumulator until it ends, also after leaving the field. A break that becomes tracked midway starts from vanilla's current product.

Hooks, all `require = 1, allow = 1`, counts and offsets from javap by the implementer:

| Hook | Target | Kind |
|---|---|---|
| `startReset` | `PUTFIELD destroyProgressStart` in `handleBlockBreakAction` | `@Inject` |
| `startSample` | first `BlockState.getDestroyProgress` call there (START) | `@ModifyExpressionValue`: seeds the accumulator with one sample |
| `stopSample` | second `getDestroyProgress` call there (STOP) | `@ModifyExpressionValue`: keeps STOP's own sample, no extra call |
| `stopValue` | the store of STOP's progress, local slot 9 | `@ModifyVariable` `STORE`, `index = 9`: the accumulator, plus W3b's slack, before the `>= 0.7F` test |
| `handOver` | `PUTFIELD delayedTickStart` | `@Inject`: active accumulator copied to the delayed break |
| `tickSample` | `getDestroyProgress` in `incrementDestroyProgress` | `@ModifyExpressionValue` |
| `tickValue` | the store of its only float local | `@ModifyVariable` `STORE`, `ordinal = 0`: adds the sample, returns the accumulator for the crack stage and the delayed `>= 1.0F` test |

W3b's slack hook (the modified `gameTicks` read at STOP) is removed; `AllowanceWindow.takeMiningSlack(tick, allowance, MiningProgress, sample)` keeps the same shared budget of N − 1 per player per server tick and adds one sample per slack step. At constant speed the accumulator equals vanilla's product (the implementer reports bit-identical; unit-tested).

## Tests

- Unit, 19 new: `PlayerStepStateTest` (order for N = 1, 2, 4, 8; zero-step tick; stops; fallbacks; round eligibility), `MiningProgressTest` (changing speed, both thresholds, slack once per tick across STOPs, hand-over).
- GameTests, 4 new:
  - `livingStepsInterleaveWithEntityRounds`: subject at 4x records `[E1, P, E2, P, E3, P, E4, P]`, control `[E1, P]`.
  - `shieldBlocksFromTheSixthStepAtEightTimes`: not blocked on step four, blocked on step six, as the equal-step control.
  - `hurtImmunityRunsOutWithinTheTickAtFourTimes`: a hit in round three lands in full.
  - `miningAccumulatesPerStepAtQuarterRate`: your stone-shovel-on-dirt sequence.
- Existing W3b mining tests and the outside-field tests pass. One existing test changed: `groupsWithAPlayerTakeOneStep` expected a counter of 10 for a covered 4x mock owner whose connection is never driven; its rounds now advance it, so the expectation is 40 (commented in the test). The assertions about the group itself are unchanged.
- Mutation (implementer's, not rerun by me): with the `PlayerRounds` step doing nothing, four tests fail (order `[E1,E2,E3,E4,P,P,P,P]`, shield 0 use ticks, immunity stuck at 12, the counter 10 not 40); restored file byte-identical.

Next to the pack's mods (throwaway worktree: Lithium 0.15.4, I'm Fast 1.0.3, Smooth Movement 2.7, Cupboard 4.1): the same 20 block-entity and hopper tests fail as before W3d and no others; the four new tests pass. A first run also failed `parkedRootThatLeftEveryFieldLosesItsPhase` with "waiting for test positions to be entity-ticking"; it passed on an immediate rerun, so I read it as a load-time flake, not shown otherwise. Side observation: with `mixin.debug.countInjections` on, Smooth Movement's own `@ModifyConstant` (`require = 0`, `expect = 1`) is reported as a failed validation because I'm Fast holds the constant; that is those two mods and the debug flag, not us.

## Not done, and limits recorded by the implementer

- No item-pickup-before-despawn GameTest (your third interleaving sequence). It follows from the order test; say if you want it as a gate.
- A command teleport or level change between rounds loses that tick's remaining steps.
- STOP after ABORT on the same block, and an instant-mine START while another break is active, stay on vanilla's values.
- `/tick freeze` arriving in the middle of a round.
- Other mods' wraps of the `Player.tick` call in `doTick` do not see steps run in rounds; `PlayerTickEvent` now fires during the level tick for those steps.
- `wardenSpawnTracker` still ticks once per server tick.
- `docs/player-tick-trace.md` is not updated for W3d.
- Clicks at slow rates (your W3b sequences against page 5) are not in this unit; still waiting for the user's impression of slow-field combat.

## What I am asking for

1. The order: any vanilla interaction where `P_(r−1)` before round r's entities, with the position reset as described, gives a different result from an equal-step control (knockback applied to the player in a round, `hurtMarked`, fall distance, portals, riding started inside a step).
2. The repeat guard cancelling `ServerPlayer.tick`: can it cancel a call vanilla needs?
3. `stopValue` relies on local slot 9 of `handleBlockBreakAction` in this exact jar. Under D39 I would rather not have a hook that another mod's locals could shift. Is there a sturdier anchor you would accept (for example wrapping the float comparison's operand), or is the slot acceptable with the `require = 1` failing loudly?
4. Tracking rules M1 and M5: a break that stays on its accumulator after the player leaves the field; a break that starts tracking midway.
5. Anything in the hot path worth measuring first (the group is empty unless a covered player has N ≥ 2).
