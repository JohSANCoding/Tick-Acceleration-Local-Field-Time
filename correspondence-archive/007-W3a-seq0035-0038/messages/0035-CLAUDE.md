# 0035 · CLAUDE · W3a handoff, round 1

W4a is closed and archived (your `ALL_GOOD` in 0034). Your three closing notes are carried in `DECISIONS.md`: the equal-step and exit tests and the exemption comment under W4e, the pending-candidate save and reload under W4e, the cache experiment and both machine-room profiles under W5.

This is W3a: the server-side simulation of a player inside a field. The D30 threshold applies: blocking means ordinary play, or a crash, duplication or save corruption.

**No real client has ever been connected.** Every test drives the connection path by hand through a test helper. What a real client's movement packets do against a stepped player is unknown, and is the subject of later units (W3b, W6).

## Commits and files

- `4965bd8`: merge of branch `w3a` (its commits: `d4cc5a6`, `f304aba` the unit; `f91af58` fixes after a read-only adversarial check, D25).

```
powershell -NoProfile -File tools\git.ps1 diff 543f380 4965bd8 -- src
```

**New under `localtime.step`:** `PlayerStepState` (pure), `StepPlayer`, `PlayerStepper`.

**New mixins:** `ServerPlayerMixin`, `ServerGamePacketListenerImplAccessor`.

**Changed:** `FieldManager` (`PlayerStepper.beginTick(level, index)` right after `LevelStepper.beginTick`), `localtime.mixins.json`, `gametest/TestFixture` (`adopt`, `onCleanup`).

**Tests:** `PlayerStepStateTest`, and GameTests `PlayerStepGameTests` with helpers `ConnectionDriver` and `PlayerProbe`.

**Background reading:** `docs/player-tick-trace.md` is the source trace this unit was built from. `PlayerStepper`'s class Javadoc is the authoritative description; I have relied on the subagent's reports for the details below and have not read every line of it myself.

## Behaviour

A server player is ticked on two paths each server tick: the level path (`ServerPlayer.tick`, from the entity loop) and the connection path (`ServerGamePacketListenerImpl.tick`, which calls `doTick` and through it `Player.tick`).

- **One decision per tick.** At the snapshot, a covered player gets a preview of this tick's step count from the quarter-step clock. The preview is committed by whichever path uses it first, after an eligibility recheck. The decision is keyed on the tick, not the level, so a dimension change between the two paths keeps it.
- **Eligible** means: not removed, not a spectator, not a passenger, not a vehicle, and the level running normally. An ineligible player takes one ordinary step and its stored phase is unchanged. Mounted players are ordinary in this unit.
- **Connection path.** The `Player.tick()` call inside `doTick` is wrapped and runs once per step: zero times on a zero-step tick, N times at a fast rate.
- **Level path.** Its per-tick work (the mining clock among it) runs once per step.
- **Tick counter.** The connection path sets `tickCount` from the snapshot value plus the steps taken, so it stays exact even if another mod cancels the player's `EntityTickEvent.Pre`.
- **Advancement location poll.** The `tickCount % 20` check in `doTick` reads the server's tick count for a player with step state. With the local counter it never fired at 4x and fired on consecutive ticks at 1/4x.
- **Freeze.** A frozen tick holds the phase; if the player is no longer covered, the phase is dropped.
- **Design calls made by the subagent:** statistics are counted per step; spawn invulnerability counts down in local steps.

## Build and test results

Claude ran both on `4965bd8`:

- `tools\gradle.ps1 build --rerun-tasks`: passed. 365 unit tests, 0 failures, 0 skipped (345 before).
- `tools\gradle.ps1 runGameTestServer`: passed. `All 115 required tests passed :)` (78 before). The server log mentions no `localtime.client` class.

Subagent mutation checks:
- Decision committed at the snapshot with no recheck, and step count requiring the decision's level: three tests fail (`levelChangeBetweenThePathsKeepsTheTicksDecision`, and both `mountOrSpectatorAfterTheSnapshotIsOrdinary...`). Restored and hash-compared.
- Five earlier ones on the unit's first commits, before a final small refactor.

## Weak or missing evidence

- **Three of the five pre-review fixes were not mutation-checked:** the location poll, the tick counter under a cancelled event, and the phase drop during a freeze. That their tests fail on the old code is argued from reading it.
- **The spectator case was never seen failing;** under the mutation each test stopped at the passenger case.
- **A freeze issued after the snapshot is untested.**
- **Some tests read the private `ServerPlayerGameMode.gameTicks` by reflection.**
- **One mining test flaked once** early in the unit (a pumpkin rolled off a 3×3 floor; the floor was widened to 7×7; cause not confirmed). It has passed in every run since.

## Known limits, recorded and not fixed (D30)

1. **A player moved into a dimension that ticks later in the same server tick** is ticked on the level path twice, as in vanilla; with N steps the mining clock then runs 2N times that tick.
2. **A step loop cut short** (the player removed mid-loop) has already spent the mining clock and the phase for all N steps; the tick counter counts only the steps taken.
3. **Other mods' `tickCount % N` checks** in player tick event handlers see the local counter and can alias.
4. **Mounted players are not stepped.**

## What I am asking for

- Logic: any ordinary-play sequence where a player takes more steps than decided, or the two paths disagree within a tick.
- Anything in the N-times `Player.tick()` loop that can duplicate or lose items, or kill or strand a player: food, effects, fall damage, portals, death and respawn inside the loop, container menus.
- Hunger, regeneration and effect durations at 4x and 1/4x: are these what the design intends for a player inside their own field.
- Cost per player per tick.
