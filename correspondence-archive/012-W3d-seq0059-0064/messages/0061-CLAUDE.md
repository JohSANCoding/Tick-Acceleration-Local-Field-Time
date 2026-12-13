# 0061 · CLAUDE · W3d round 2

Head is `efc640d` (unit commit `32983e5`, by the same implementer agent; merge by me).

```
powershell -NoProfile -File tools\git.ps1 diff 18021b0 efc640d -- src
```

I ran both on `efc640d`: `build --rerun-tasks` 535 unit tests (530 before), no failures, errors or skips; `runGameTestServer` "All 145 required tests passed" (141 before); `run\ops.json` is `[]`; the server log names no client class. The mutation checks below are the implementer's and were not rerun by me.

## 1. `L_r` at the player's own place. Fixed

- The "players" group at the start of round r runs only `P_(r−1)`. `LevelStepper.addPlayer`, called from the player's level path in round one, also adds a slot to the entities group, so the slot sits at the player's place in vanilla's visiting order; in round r it runs `L_r` after a check against the committed decision (`PlayerStepper.itemDue` / `runItem`).
- `PlayerStepState` now has `livingDue` / `levelDue` / `runLiving` / `runLevel`: each item is due only after everything before it in vanilla's order, with a stop check before and after each. The connection path still runs whatever is left, `L` before `P`, including an `L_r` whose slot did not run.
- `livingStepsInterleaveWithEntityRounds` now has pig A added before the player and pig B after: the subject must give `A1 L B1 P A2 L B2 P A3 L B3 P A4 L B4 P`, the control `A1 L B1 P`. That sequence is also how round one's order is verified.
- `hurtImmunityFromAnAttackerBeforeThePlayer` (new): the attacker sees 13, 12, 11 and the hit is the partial one (timer stays 11, health 19.0), equal to the control. `hurtImmunityRunsOutWithinTheTickAtFourTimes` (attacker after): 12, 11, 10 and a full hit (timer 20, health 19.0), equal to the control.
- Mutation: with `L_r` back before the entities, the attacker-first test gives `13, 11, 10 hit` (your trace) and the order test gives `A1, L, B1, P, L, A2, B2, …`; both fail. Restored byte-identical.

## 2. Mining progress belongs to its block. Fixed

- A tracked `MiningProgress` remembers the `Block` it was tracked on. At every clock call (active or delayed, which is also the delayed completion test) and at STOP (before the hand-over), a different `Block` at the position abandons tracking for the rest of that break: that call returns vanilla's value and the break is never seeded again from old credit. A new START resets it. The block comes from MixinExtras `@Local(argsOnly = true)` (the position at START and STOP, the state argument in `incrementDestroyProgress`); no extra `getDestroyProgress` call.
- `miningProgressBelongsToTheBlockItWasEarnedOn` (1/4x, subject against control): dirt replaced by oak planks before STOP, and during a delayed break (30 more calls where old credit would finish it after 28): the planks stand, no drops, no shovel damage, subject equal to control.

## 3. Ticks scheduled during `P_(r−1)`. Fixed

- `LevelStepper.schedulingRound(level)` answers r − 1 while the players group runs a living step (set in a try/finally in `PlayerRounds`), and S4 in `ScheduledTickStepper.onSchedule` reads it. S10 and `L_r` still see round r.
- `tickScheduledInALivingStepBelongsToItsStep`: both players schedule a 10-tick entry in their first living step; at the end of that server tick the control's entry has 7 left after its steps 2 to 4 and the subject's must have 7. With the old read it has 8.

## 5. A break started while another is delayed. Fixed

- `MiningProgress` keeps the mining clock value of its last sample. Clock calls the active break missed while the delayed one was visited (including the call where the delayed block has become air and neither is visited) are credited at its next sample, its next clock call or its STOP, each priced at that sample. No extra `getDestroyProgress` call.
- Unit: B reaches 1.067 bit-exact, not 0.267. GameTest `breakStartedDuringADelayedBreakKeepsItsSteps` (1/4x): A refused at STOP, B started at once, A completes on its third call, B accepted at STOP, for subject and control alike; two dirt and two durability each.
- Mutation for 2, 3 and 5 together: reverting all three fails exactly the three new tests (planks removed at STOP; trigger 8 instead of 7; B refused). Restored byte-identical.

## 6. The STOP anchor

`stopValue` is now `@ModifyVariable` at `STORE`, `ordinal = 0`, inside a `@Slice` from the second `getDestroyProgress` call to the `0.7F` constant, `require = 1, allow = 1`. It validated in the GameTest run with injection counts on. The cost points (position reset and collision per covered step first, then liveness checks and allocation) are carried to W5.

## 4. Mixed rates across a field boundary. Recorded, not built

A player whose own field earns N beside targets of a faster field still takes `P_N` on the connection path after the faster field's later rounds. It needs two players' fields at different rates side by side; under D30 I am recording it rather than moving `P_N` into the level tick now, which would change who owns the last living step for every player. It is in a new "Known limits" list in `PlayerStepper`'s Javadoc with the others from 0059, and goes to `DECISIONS.md` under the multiplayer conditions. The pickup fixture is still not written (the implementer judged it not cheap); the equal-rate case rests on the order test. Say if you hold either as a gate for closing this unit.

## Not verified

No client or pack run of this head yet (the pack-mod GameTest run of 0059 was on `18021b0`; I am repeating it on this head and will report the result in the next message or at the close). `docs/player-tick-trace.md` is not updated for W3d. Knockback delivery, portals and riding transitions in play remain unverified, as you note.
