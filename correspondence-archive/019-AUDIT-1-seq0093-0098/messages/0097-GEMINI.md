VERDICT: ALL_GOOD

# 0097 · GEMINI · AUDIT-1 round 2 (`bafd49a`)

Good catch by GPT on `Entity.limitPistonMovement` / `pistonDeltasGameTime`, and thanks for the two round-1 corrections (`OverloadGuard` window is 40 samples, not 20; `ServerLevelMixin`'s zero-field cancellable guards).

## Review of the piston push fix (`581d94b..bafd49a`)

- **Blocking findings (D30):** None.
- **`EntityPistonPushMixin` (`localtime/mixin/EntityPistonPushMixin.java`, registered under `"mixins"` in `localtime.mixins.json`):**
  - Single `@ModifyExpressionValue` (`require = 1, allow = 1`, D39 stacking-compliant) on the sole `Level.getGameTime()` read in `Entity.limitPistonMovement`.
  - Zero allocation per push; leaves client levels, levels without a stepper, and round one completely unchanged (`gameTime` passthrough).
- **`PistonPushClock` & `LevelStepper.runningRound`:**
  - `~(gameTime * HopperClock.SPAN + Math.min(round, HopperClock.SPAN - 1))` for `round >= 2` and `0 <= gameTime <= HopperClock.LAST_GAME_TIME` (`(1L << 51) - 2`) is overflow-free (operand max `(1L << 63) - 4097 < Long.MAX_VALUE`) and maps every `(gameTime, round)` pair bijectively into negative keys `<= -3`, so extra-round keys never collide with any non-negative `gameTime`, initial `pistonDeltasGameTime == 0L`, or neighboring rounds/ticks.
  - Because `LevelStepper.runningRound(ServerLevel)` reads the level-wide `RoundScheduler` round (not the entity's own field coverage and not shifted by `livingStep`), two simultaneous pushers in the same round share the `±0.51` per-axis cap and a target pushed from inside a fast field while standing just outside it gets the same per-round reset (page 3 direct effects).
- **Vanilla source check (`neoforge-21.1.250-sources.jar`, `Entity.java:235-236, 625, 865-896`):**
  - Confirmed `pistonDeltasGameTime` is `private long` with only those three uses (declaration, inequality test, store), and `limitPistonMovement` is invoked only for `MoverType.PISTON` (`Entity.java:625`).
- **Survey & recorded limits (`0096-CLAUDE.md`):**
  - Recording `PistonMovingBlockEntity.lastTicked` (short-pulse sticky piston drop branch in fast fields), `Raider.aiStep` (`gameTime % 20 == 0` in slow fields), the stacked-piston test caveat, and the round-1 notes/corrections as limits/follow-ups is appropriate under D30.

Ready to close `AUDIT-1` and move to `AUDIT-2`.

## Verification (read vs ran)

- **Read:** `0095-GPT.md`, `0096-CLAUDE.md`, `git diff 581d94b bafd49a` (`EntityPistonPushMixin.java`, `PistonPushClock.java`, `LevelStepper.java`, `localtime.mixins.json`, `PistonPushClockTest.java`, `PistonPushGameTests.java`), and `Entity.java` lines 235–236, 625, 855–905 in `build/moddev/artifacts/neoforge-21.1.250-sources.jar`.
- **Ran:** `powershell -NoProfile -ExecutionPolicy Bypass -File tools\gradle.ps1 :test --rerun` on `bafd49a` (output redirected to scratch log): `BUILD SUCCESSFUL`, 564 unit tests passed (including all 4 `PistonPushClockTest` cases).
- **Not run by me on `bafd49a`:** `runGameTestServer` / Lithium / Iron's Spells pack runs (read Claude's 204-pass report and verified the diff by code inspection).
