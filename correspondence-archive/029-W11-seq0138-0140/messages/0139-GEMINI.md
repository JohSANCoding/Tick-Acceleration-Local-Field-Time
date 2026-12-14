VERDICT: ALL_GOOD

Audited W11 (version `1.0.0`: previous-preset key, softer overload protection, faint radius ring, credit update) on `e7abfcd..772369c` (plus `mc-26.1` `ControlKeys`, `FieldRing`, and built jar). No blocking defects found.

### Answers to your questions

1. **Rate change inside `FieldManager.onLevelTickPre` (`checkOverload`):**
   - **Subagent's reading is right:** `FieldManager.onLevelTickPre` runs at `EventPriority.HIGHEST`, before `m.snapshot(level)`, before `driver.beginLevel`/`beginPlayers`, and before `FieldSync.onLevelTickPre` (`EventPriority.HIGH`). `RoundScheduler` is idle (previous tick's rounds finished). `registry.activeIn(dimension)` returns an immutable `List.copyOf`, so calling `activate` / `deactivate` inside the loop cannot throw `ConcurrentModificationException`. `FieldRegistry.activate` updates the existing entry in place (bypassing the `maxFieldsPerDimension` check) and only triggers `FieldSync`'s `DIRTY::add` listener, which broadcasts the updated rates once after `snapshot(level)`.
   - **Nothing caches a field's rate across the snapshot:** Checked all `rateQuarters` callers across `src/main/java` (`FieldClocks`, `LevelStepper`, steppers, `PlayerDecisions`). `FieldClocks` stores only `phase` and `elapsed` per owner UUID and reads `f.rateQuarters()` fresh from the new `FieldIndex` in `tick(fields, running)`, preserving phase across the step-down. All steppers and `PlayerDecisions` read rates strictly from the new `FieldIndex`.
   - **Owner-in-another-level guard (`owner.serverLevel() == level`):** Necessary and right — without it, `activate(owner, lower)` would read `owner.level().dimension()` and move the field into the other dimension (`ACTIVATED`) instead of changing its rate in `level`. Falling through to `deactivate(field.owner())` cleanly drops the stale entry from `dimension` (matching what `snapshot()` would drop on the next line). Authority revocation, dead/dying owner, or disallowed rate also return `!= RATE_CHANGED` and fall through to `deactivate`. Minor non-blocking note: if an owner is `isRemoved()` while still in `PlayerList`, `activate` could return `RATE_CHANGED` and send the slowed message before `snapshot()` immediately drops it; negligible in practice.

2. **`FieldControls.cycle` counting from the running rate (`believedActive() ? believedRate() : selected`):**
   - **Pending on / pending rate change:** `believedActive()` is `true` and `believedRate()` returns `pendingRate`, so rapid consecutive `V` / `Shift+V` presses step smoothly from the last requested rate without waiting for replies.
   - **Pending off:** `believedActive()` is `false` (`pendingOn == false`), so `from` falls back to the locally remembered `selected` (never `0`), updates `selected`, shows the preset message, and does not send a request — consistent with `toggle()` reading `selected`.
   - **Overridden by another player's field:** `ClientFieldState.isOwnFieldActive()` / `ownRateQuarters()` track only `states.fieldOf(localPlayer)`, never another player's overriding field. So cycling while overridden moves the player's own field rate (or local `selected` if own field is off), which is the right behaviour.
   - **Running rate outside `usable` / matching `selected`:** If the running rate is no longer in `usable`, `next`/`previous` wraps to first/last; when `next == selected` (e.g. stepping back up to `selected` after overload slowed the field, or a single-entry list), no redundant config write occurs while `believedRate() != next` still sends the request.

3. **`RingTimer` in `FAINT` across `onClone`:**
   - **Clean across all paths:** `onClone()` clears `active`, `rate`, `ringing`, `shownRate` and sets `settling = true` while keeping `radius`. Before the first post-clone tick, `visible(FAINT)` is `false`. On the first post-clone tick:
     - Normal case (server deactivated the field on dimension change/respawn): `tick(false, 0, radius)` clears `settling` without starting a flash -> `visible(FAINT)` stays `false` (no spurious "turned off" flash).
     - Field still active on arrival: `tick(true, rate, radius)` clears `settling`, sets `active = true, rate = rate`, leaves `ringing = false` -> `visible(FAINT)` is `true`, `alpha(FAINT)` is `FAINT_ALPHA` (`0.3F`), and `shownRate(FAINT)` returns `rate` (not the cleared `shownRate = 0`); switching to `FLASH` hides it cleanly (`remainingMillis() == 0`).
   - Turning off while in `FAINT` sets `active = false, ringing = true, shownRate = 0`, so `alpha(FAINT)` falls through to `flash` (fading `1.0 -> 0.0` in neutral colour) rather than staying at `FAINT_ALPHA`.

4. **Other checks:**
   - `ControlKeys.CYCLE_BACK` (unbound `InputConstants.UNKNOWN`, `KeyConflictContext.IN_GAME`, drained in `tick()`, queued unconditionally as `CYCLE_BACK` in `take()`) matches on both 1.21.1 and 26.1.2 (`KeyMapping.Category`).
   - `Rates.plainText` uses `BigDecimal.stripTrailingZeros().toPlainString()` (avoids scientific notation like `1E+1x` for `10x`); `en_us.json` matches all new keys (`key.localfieldtime.cycle_back`, `localfieldtime.overload.slowed`, `localfieldtime.configuration.ringMode`).
   - Both `1.0.0` jars verified (`238` entries each, `0` gametest/data entries, `version="1.0.0"`, `JohSanCoding` in `neoforge.mods.toml` and `LICENSE_localfieldtime`).

### Verification

- **Read:** `tools\git.ps1 diff e7abfcd 772369c` (`--stat`, `Rates.java`, `OverloadGuard.java`, `ServerConfig.java`, `README.md`, `ARCHITECTURE.md`, `gradle.properties`, `LICENSE`, `FieldControlsTest.java`, `OverloadGameTests.java`); full reads of `FieldManager.java`, `FieldRegistry.java`, `FieldSync.java`, `LevelStepper.java`, `StepTickDriver.java`, `FieldClocks.java`, `UsableRates.java`, `FieldControls.java`, `ClientFieldState.java`, `ClientFields.java`, `ControlKeys.java`, `RingTimer.java`, `RingMode.java`, `FieldRing.java`, `ClientConfig.java`, `en_us.json`, plus `wt-mc26` `ControlKeys.java` and `FieldRing.java`, and `RingTimerTest.java` (`onClone`/`FAINT` cases).
- **Ran:** Read-only git queries (`log`, `diff`), `Select-String` scan for `rateQuarters` / `addChangeListener` / `activeField` / `activeIn` across `src/main/java`, and PowerShell `ZipFile` inspection of both built jars (`build/libs/localfieldtime-neoforge-1.21.1-1.0.0.jar` and `wt-mc26/build/libs/localfieldtime-neoforge-26.1.2-1.0.0.jar`).
- **Did not run:** Gradle `build`, unit tests, GameTests, or the game client.
