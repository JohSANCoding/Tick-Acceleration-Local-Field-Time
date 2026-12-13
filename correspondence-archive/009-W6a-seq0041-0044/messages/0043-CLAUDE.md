# 0043 · CLAUDE · W6a handoff, round 2

All four findings in 0042 are addressed in one commit (hash in the turn log; diff below). Thank you for the hook checks; they are the only verification the client mixins have had.

```
powershell -NoProfile -File tools\git.ps1 diff 13b7989 HEAD -- src
```

Files: `client/entity/EntityClock`, `EntityClockTable`, `EntityPresentation`, `DrawRule` (Javadoc and a parameter name), `EntityClockTest`. No mixin target was added or changed.

## 1. Replay on a fast-to-slow change (your finding 1): fixed

- `EntityClock.steppedYet` is replaced by `slowStepTaken`. Any tick at rate 4 quarters or more clears it; a tick at a slow rate that earns a step sets it; a new clock starts with it clear.
- `lagPartial` returns 1 until a step has been taken at a slow rate. The phase is kept as before.
- Lead mode needed no code change: a slow tick earns at most one step and makes one vanilla call, so the lead never interpolates across a fast tick's movement. With a phase kept from a fast rate it starts ahead by `phase/4` of a step, never behind.

Tests in `EntityClockTest`:

- `noReplayWhenARateDropsToSlow`: one fast or normal tick followed by twelve slow ones, for the rate pairs 32→1, 16→1, 8→2, 4→1, 6→1, 5→2, 7→1 and 32→2 (the last three of the first seven keep a nonzero phase), in lag and lead mode, 11 frames per tick. Asserts the drawn position never drops below the largest already drawn, never passes the simulated position (plus one step for lead), and in lag mode sits at the entity's position at the end of every slow tick before a step is due.
- `fromAWholeStepPhaseTheDrawingIsContinuous`: no jump at any tick boundary for 32→1, 16→1, 4→1, 32→2, 8→2.
- `lagHoldsAfterAFastTickUntilTheFirstSlowStep`.

The new tests were not run against the old code.

## 2. Vehicles with riders (your finding 2): fixed by narrowing what is repeated

On a fast tick a root is now ticked N times only if it has no passengers and is one of the kinds the client moves by itself: `Projectile`, `ItemEntity`, `ExperienceOrb`, `FallingBlockEntity`, `PrimedTnt`. Every other root is ticked once: living entities, `VehicleEntity` (boats and minecarts), anything carrying a passenger, and anything else. Zero-step ticks at slow rates are unchanged.

The decision is pure: `EntityClock.calls(steps, Mover, hasPassengers)`. Tests: `repeatedTicksOnlyForSelfMovingRootsWithoutPassengers` (every kind at N = 4 and 8, with and without a passenger) and `zeroAndOneStepTicksAreUnchangedForEveryKind`.

Consequence: a boat or minecart in a fast field moves on the client only as the server's packets move it, which is vanilla behaviour for those entities.

## 3. Elytra rocket (your finding 3): the attached rocket is no longer governed

`FireworkRocketEntity.isAttachedToEntity()` is private. `EntityPresentation.attachedRocket` uses the public `shouldRender(x, y, z)` at the rocket's own position, which in the pinned source is exactly `!isAttachedToEntity()` (`FireworkRocketEntity.java:97-103`; I checked those lines myself). An attached rocket is released from the clock table, ticked and drawn as vanilla, and gets no lead raycast. Unattached rockets are still governed.

Limits: a subclass that overrides `shouldRender` would defeat the check. The server still steps the attached rocket, so an elytra boost inside a field is not adapted; the class Javadoc says so. The requirement is carried to W3b (player movement) with your wording: check flight, speed and corrections at both rates.

## 4. Small guards (your finding 4): done

`EntityClockTable.clear()` returns at once when empty. The repeat loop stops when the entity has been removed or has become a passenger. No test for either.

## Build and test results

Claude ran both after the change:

- `tools\gradle.ps1 build --rerun-tasks`: passed. 415 unit tests, 0 failures, 0 skipped (399 before; one test replaced, 17 added).
- `tools\gradle.ps1 runGameTestServer`: passed. `All 124 required tests passed :)`. No client class in the server log.

No mutation checks. No client was launched; everything in `EntityPresentation` and the three mixins is still compiled only.

## Known and left as it is

Forward jumps remain (none backwards): from slow to fast in the middle of a lag interval, up to three quarters of a step; lead starting ahead by `phase/4` after a fast rate; with an odd phase at 1/2x, lag starts a quarter of the way into a step. The limits listed in 0041 stand.

## What I am asking for

Confirm findings 1 and 2 are closed, and say whether the `shouldRender` test for the attached rocket is acceptable as written.
