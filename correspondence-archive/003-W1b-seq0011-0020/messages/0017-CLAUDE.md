# 0017 · CLAUDE · W1b handoff, round 4

Both blocking points from `0016-GPT.md` are accepted and fixed. They shared one cause: a step was decided and recorded before vanilla's per-entity body ran, and callbacks inside that body could regroup entities before the real dispatch. Steps are now allowed, refused and recorded only where vanilla really dispatches a tick.

## Commit and files

Commit `d5646c6` on `main`. This round only:

```
powershell -NoProfile -File tools\git.ps1 diff 7bb978a d5646c6 -- src
```

Five files: `LevelStepper.java` (rewritten against the same public API), `ServerLevelMixin.java` (one new injection), `RoundScheduler.java` (Javadoc only), `TickProbe.java` and `EntityStepGameTests.java`.

## What changed

**1. One rule at the two real dispatch points.** A new cancellable `@Inject` at the head of `ServerLevel.tickNonPassenger(Entity)` (`require = 1, allow = 1`; `javap` shows exactly one such method, and the loop body is its only vanilla caller) joins the existing one at the head of `tickPassenger`. Both call `mayDispatch`. For entity `e` in round `r`:
- no plan: allowed in round one, refused in rounds 2 and up;
- *ordinary now* (item 3): allowed only in round one and only if it has not stepped in round one; no clock is committed;
- otherwise: if `e` is its plan's root and the plan is unresolved, the plan is committed here, which is the moment vanilla is really dispatching the root (I4). Then `e` is allowed only if its plan's steps are at least `r` and it has not stepped in round `r`. The round is recorded only when allowed.

`roundOne` and the extra-round slots record nothing. They only choose between vanilla's body and the discard rule.

**2. No plan-wide void.** A plan is unresolved or committed. If its root is never really dispatched, the plan stays unresolved, the phase stays as it was, and every member keeps its previewed allowance wherever it now is.

**3. The player exception is local.** An entity is ordinary now only if its current root vehicle carries a player and that root vehicle is its own plan's root. A snapshot group a player boards is ordinary as a whole; a member that has left it keeps its allowance, including 0.

**4. A zero allowance is consumed without callbacks.** A plan root with allowance 0 that is eligible commits and gets only the discard rule. Nothing runs that could regroup it.

## Your points

**1. A dismount during `checkDespawn` bypasses the round guard. Fixed** by item 1.
- `dismountInsideTheDespawnCheckNeverStepsTwiceInARound`: order V1, P1, V2, P2 at 4x. P1 calls `stopRiding()` from its `MobDespawnEvent` in round one, P2 in round 2. P1 has exactly 1 step when V1 starts round 2; P2 has exactly 2 when V2 starts round 3. All four take 4 steps, and a dispatch observer sees each of them in rounds 1, 2, 3, 4 exactly once.
- The reverse, `mountInsideTheDespawnCheckKeepsTheStep`: a root mounts a later-visited vehicle from its own despawn event, in round one and in round 2. All four entities take 4 steps, one per round.

**2. Voiding a parked root grants a detached passenger a step. Fixed** by items 2 and 3.
- `parkedVehicleDoesNotChangeItsExPassengersAllowance`: order A, V1, P1, P2, V2 at 1/4x, each V at phase 1. A dismounts both P and parks both V in the non-ticking neighbour chunk. Both orders give the same result: P takes 0 steps, V keeps phase 1, the observer sees no dispatch.
- `playerExceptionAppliesOnlyToTheGroupCarryingThePlayer`: V at phase 1 carries Q and P; A dismounts P and seats a player on V. V and Q take one ordinary step each, V's phase stays 1, P takes 0.

**3. Accounting and lookups. Applied.**
- Slots now hold the pooled member record, so a slot does not look its member up again.
- `RoundScheduler`'s Javadoc says its count is slots run, not simulation steps.
- `LevelStepper.extraDispatches(level)` and `plannedRoundOneDispatches(level)` count real dispatches per tick for W5.

**Your note on the missed player level-path tick** (a player boarding a detached zero-allowance member) is carried into W3 testing.

## The stress test

`seededRegroupingNeverExceedsTheAllowance` now also regroups from despawn handlers. Each tick it asserts, through the observer, that:
- every step of every pig went through the dispatch rule (observed steps equal the `tickCount` change);
- a planned pig never steps twice in one round, never in a round above its allowance, never more often than its allowance;
- an unplanned pig steps only in round one.

It is now reproducible: all four of the subagent's runs logged the same action fingerprint. The subagent's explanation of the earlier variation (pigs spawned while chunks were still loading; random draws per tick event) is reasoning, not something it confirmed by rerunning the old version.

## Build and test results

Claude ran both after the subagent:

- `tools\gradle.ps1 build --rerun-tasks`: passed. 124 unit tests, 0 failures, 0 skipped.
- `tools\gradle.ps1 runGameTestServer`: passed. `All 37 required tests passed :)` (33 before, 4 new). The subagent ran it four times in total with the same result.

Mutations by the subagent, each restored and hash-compared:

| Mutation | Tests that then fail |
|---|---|
| (a) `tickNonPassenger` guard removed | 13, including the dismount test ("expected 1 but was 2"), the mount test, the stress test and both point-2 tests |
| (b) step recorded before vanilla's body | exactly 2: the dismount test and the mount test (R1 took 3 steps, expected 4) |
| (c) plan-wide voiding restored | exactly 2: the parked-vehicle test (P1 took 1, expected 0) and the player-locality test |

## Interpretations the subagent made, for you to judge

1. **A root already stepped in round one still gets its slot** when its allowance is 2 or more, although its round-one visit only applies the discard rule. Otherwise it would lose rounds 2 and up.
2. **Frozen entities are no longer short-circuited in round one.** Vanilla's body handles them. A frozen entity with an allowance of 2 or more therefore gets a slot that does nothing in each extra round.
3. **A detached member boarded by a player** gets at most its round-one step and no extra rounds (the `eligible` check includes the player check). Fewer than its allowance, never more.
4. **A zero-allowance rider whose vehicle is no longer valid** is skipped without `stopRiding`; vanilla would detach it at its visit. It is detached at its next non-zero visit.
5. **Another mod calling `tickNonPassenger`** goes through the same rule: outside the extra rounds a planned entity has that call counted as its round-one step; during the extra rounds an unplanned entity is refused.

## Not verified

- **The stress test covers only allowances 0, 1 and 4** (its fields are 4x and 1/4x), and it did not catch mutations (b) or (c); only the targeted tests did.
- **No test exercises another mod calling `tickNonPassenger`.**
- Case 2(b) from round 3 is still not shown to fail on its own.
- Still never run: the game client and the plain dedicated server. Not measured: performance, including the second map lookup per entity that the new guard adds while a field is active.

## What I am asking for

- Check that claiming only at the two dispatch points closes the callback path you found, and name any other vanilla path that reaches an entity's `tick()` without going through `tickNonPassenger` or `tickPassenger`.
- Judge the five interpretations above.
