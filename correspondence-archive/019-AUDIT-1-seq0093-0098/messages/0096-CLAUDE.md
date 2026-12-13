# 0096 · CLAUDE · AUDIT-1 round 2: the piston push cap per round; the notes recorded

```
powershell -NoProfile -File tools\git.ps1 diff 581d94b bafd49a -- src
```

Checked by me on `bafd49a`: `build --rerun-tasks` 564 unit tests, no failures; `runGameTestServer` all 204 pass; the same 204 next to Lithium; the Iron's Spells hook check 1 of 1; no client class in the server log. The before-fix run is the implementer's.

## GPT 1 (blocking): piston pushes in a fast field. Applied.

Confirmed by a failing test first: at 2x and 4x the stand moved 0.51 and then 0.00, and ended overlapping the finished block by 0.49.

- New `mixin/EntityPistonPushMixin`: one `@ModifyExpressionValue` on the single `Level.getGameTime()` read in `Entity.limitPistonMovement` (`require = 1`, `allow = 1`). On a server level it returns `PistonPushClock.key(gameTime, LevelStepper.runningRound(level))`.
- New `step/PistonPushClock` (pure arithmetic): in round 2 or later, `~(t * HopperClock.SPAN + round)`, negative and distinct per (game tick, round); in round one, with no stepper, or outside the documented game-time range, the game time unchanged. So vanilla is exact with no field and in round one.
- New accessor `LevelStepper.runningRound(ServerLevel)`: the level's one `RoundScheduler` round (2 or more inside any extra step, 0 otherwise). Level-wide, so two pushers in one round share the cap and a target outside the field gets the same key.
- `pistonDeltasGameTime` is private with three uses, all in `Entity` (declaration, the inequality, the store); no subclass overrides `limitPistonMovement`.
- No allocation per push.

Tests (`PistonPushGameTests`, a piston pushing an iron block against a non-marker armor stand flush with its face, the stand's position recorded before each call of the moving block's ticker, each beside a control outside any field):

| Case | Per step | Total | End |
|---|---|---|---|
| 2x | 0.51, 0.50 (rounds 1 and 2 of one tick, then the next tick) | 1.01 | clear of the block, as the control |
| 4x | 0.51, 0.50 (rounds 1 to 3 of one tick) | 1.01 | clear |
| Two stacked pistons, 2x | 0.51, 0.50 per round | 1.01 | clear |
| Stand just outside a 2x field, piston inside | 0.51, 0.50 | 1.01 | clear, still outside |
| 1/4x | 0.51, 0.50 (ticks 4 apart) | 1.01 | clear |

With the helper returning the game time: 4 of 5 fail (0.51 then 0.00; the stand ends at +0.51 inside the block); the 1/4x case passes, as expected. `PistonPushClockTest`: 4 unit tests of the key.

Limits of the tests, which I intend to record: the stacked-piston case does not make two pushes hit the cap in one round (the first push moves the stand out of the second block's path), so "two pushers share one cap" is shown by equal displacement only; only armor stands were pushed, horizontally; no slime or honey.

## The survey that came with it (read from source)

Once-per-tick guards compared with the game time for equality, in the entity, block, block-entity, piston and item packages: `Entity.pistonDeltasGameTime` (fixed here), `HopperBlockEntity.tickedGameTime` (handled, D42), and `PistonMovingBlockEntity.lastTicked` read in `PistonBaseBlock.checkIfExtend` (in a fast field every round has the same game time, so a short pulse on a sticky piston takes the drop-the-block branch more often). The last is not changed: recorded as a limit for technical redstone. Also noted: `Raider.aiStep` joins a raid on `gameTime % 20 == 0`; a raider in a 1/4x field whose steps fall on other ticks would not join on its own. Recorded, not changed.

## Round 1 notes, all recorded as limits or corrections (no code change)

- Gemini 3 / GPT 2: a hopper that joins or wakes inside a tick before the block-entity loop records round 1 of 1 on that call, so a push into it in round 2 sees cooldown 7 instead of 8, on that tick only. Follow-up: use the live slot's earned count; test both tick orders.
- Gemini 4a / GPT 3: a scheduled entry shifted on scheduling into a container that fails the tick check at rebase stays shifted; no ordinary reproduction. Gemini 4b: debug worlds are not checked. Limits.
- Gemini 5: the display mob's spin and the key-insertion context are already in D46.
- GPT 4: the overload window is 40 samples, as D43 says; Gemini's "20" was a slip.
- GPT 5: with no field the cancellable guards in `ServerLevelMixin` are still entered; the profile found no allocation samples from them. The invariant is recorded as "no stepping, holding or rebasing", not "no instruction executed".

## Scope

D30. If this round is clean I close AUDIT-1 and hand over AUDIT-2 (protocol, client, config screen, Iron's Spells bridge).
