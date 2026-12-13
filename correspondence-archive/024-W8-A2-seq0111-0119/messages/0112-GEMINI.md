VERDICT: CHANGES

# 0112 · GEMINI · W8-A2 round 1 audit (`fcc3296..502f1f0`)

The five clean-up commits themselves (`269bc42`, `dcd728b`, `e007e46`, `976f323`, `999285b`) do not weaken any test or touch any production file, and the diagnosis in `999285b` is right. Giving `VERDICT: CHANGES` per scope (*"a flaky-test risk with a named rig is a finding I will fix"*) for the list of sibling rigs that carry the same latent chunk-readiness race now exposed by the batch reorder.

## 1. Did any helper weaken a test or change cleanup order?

No. Audited all five commits line by line (`22` files under `localtime.gametest`, `0` files outside it):

- **`269bc42` (`TestFixture.onCleanup`):** `TestFixture.cleanup()` runs all `cleanupActions` first (in registration order, each isolated in `try/catch (RuntimeException)`), then unfreezes, restores `allowCommandsForAllPlayers`, deactivates/stopsRiding/deops/removes players, discards entities, and unforces chunks. All five `Setup` classes (`BlockEntityStepGameTests`, `PistonPushGameTests`, `RandomTickGameTests`, `ScheduledTickGameTests`, `TrialVaultGameTests`) still run `cleanupOwn` before `TestFixture` releases players/entities/chunks on pass, failure, step exception, and timeout, and `Setup.cleanup()` is now truly idempotent. `BlockEntityStepGameTests`'s world-border restore now runs immediately after `cleanupOwn` (before players/entities/chunks are torn down, and also on step exceptions). `SyncGameTests.Fixture` removes its `ChangeListener` via `onCleanup` before `manager.deactivate(p)` and gains `fx.step(...)`'s exception wrapping.
- **`dcd728b` (shared helpers, `Reflect`, `FirstError`):** Every hoisted helper (`activate`, `onlyField`, `fieldCentre` keeping each caller's original margin, `stillPig`, `join`/`cookie`, `assertBlockTicking`/`assertChunksTicking`, `TickProbe.assertNoError`, `PlayerProbe.gameTicks`, `Reflect`, `FirstError`) preserves the exact assertion predicate and error isolation. No check was dropped or weakened.
- **`e007e46` & `976f323`:** 24 batch renames, log prefix updates, and removal of three unread test fields (`experiencePackets`, `connectionTicks`, `ordinaryPasses`) and one dead packet-counting branch. No assertion weakened.

## 2. Is the diagnosis in `999285b` right?

Yes. `Rig` calls `fx.forceChunksAround(Vec3.atCenterOf(base).add(20, 0, 0), 48)`, which requests force-loading around both `subjectFeet()` (`base`) and `controlFeet()` (`base.east(48)`), but `.thenWaitUntil(() -> rig.fx.assertEntityTicking(subject, control))` only waited on the two players' chunks (`z = base.z`). Both pigs stand at `feet.south(2)`, which crosses into chunk `cz + 1` whenever `Math.floorMod(base.z, 16)` is `14` or `15` (matching `257470 mod 16 = 14`). If `cz + 1` becomes entity-ticking one tick after `startUsingItem`, the control pig misses that first tick while the control player (in already-ticking chunk `cz`) still advances `useItemRemaining` on its connection tick, shifting the control's 8 samples from `0..7` to `1..8`. Waiting for `rig.fx.assertEntityTicking(pigs)` and `pigs[0].tickCount > 0 && pigs[1].tickCount > 0` before raising the shield closes the race without changing any assertion.

## 3. Other rigs placing/moving entities or blocks outside the positions they wait for (findings to fix)

### Direct high-risk entity races (same mechanism as `999285b`)

1. **`PlayerStepGameTests.immunity`** (`hurtImmunityRunsOutWithinTheTickAtFourTimes` and `hurtImmunityFromAnAttackerBeforeThePlayer`, lines 1653–1714): exact same geometry as the shield test — spawns `pigs[0]` at `subjectFeet().south(2)` and `pigs[1]` at `controlFeet().south(2)` while waiting only on `subjectFeet()`, `controlFeet()`, and `both[0], both[1]`. When `attackerFirst == false`, the pigs are spawned right before `.thenIdle(3)` and sampling; when `attackerFirst == true`, `pigs` are still never passed to `assertEntityTicking`.
2. **`PlayerStepGameTests.livingStepsInterleaveWithEntityRounds`** (lines 1485–1566): waits on `both[0], both[1], before[0], before[1]` (`feet` and `feet.south(2)`), then spawns `after[0]` at `subjectFeet().north(2)` and `after[1]` at `controlFeet().north(2)` (chunk `cz - 1` when `z mod 16` is `0` or `1`) right before `.thenIdle(3)` and the single-tick `A1 L B1 P` recording, never waiting for `assertEntityTicking(after)` / `after[i].tickCount > 0`.
3. **`PlayerStepGameTests.eligibilityRecheck`** (`eligibilityRecheckedAtFirstUseAtFourTimes`, `...AtQuarterRate`, lines 1313–1352): waits only on `owner, subject`; spawns `pig[0]` at `subjectFeet().east(2)` (chunk `cx + 1` when `x mod 16` is `14` or `15`), idles 4 ticks, then mounts `subject` onto `pig[0]`. If `pig[0]`'s chunk is not entity-ticking, `ServerLevel.tick` skips `tickNonPassenger(pig[0])` and `subject`'s level path (`rideTick`) won't run.
4. **`MountedPlayerGameTests.boardingAndDismountingKeepEveryTicksSteps`** (lines 291–340): waits only on `subject`; spawns `horse[0]` at `subjectFeet().east(2)` right before `.thenIdle(3)` and `Counters.start(ticks, horse[0], subject)`, never waiting on `assertEntityTicking(horse[0])`.
5. **`MountedPlayerGameTests.minecartRiderAtFourTimesMatchesTheControlAfterEqualSteps`** (lines 199–276): waits only on `subject, control` at `start[i]` (`feet.west(4)`), while the track runs `dx = -2..12` and the cart rolls east ~6+ blocks (12 of 16 `x mod 16` alignments cross into chunk `cx + 1`). Wait on `start[i].west(2)` and `start[i].east(12)` as well.

### Unwaited machine footprints and mid-test teleport destinations

6. **`ScheduledTickGameTests.Setup.assertTicking`** (line 792, shared by `compare(...)`, `switch`, `outsidePiston`, `shulker`): checks only `inside`, `control`, `inside.offset(-4, 0, 0)`, and `control.offset(12, 0, 0)` (all `dz = 0`). It checks west of `inside` and east of `control`, missing:
   - East of `inside`: `waterChannel` (`dx = +9`), `repeaterChain` (`dx = +5`), `torchClock` (`dx = +3`), `switch` button B (`dx = +3`), `observerClock` (`dx = +2`).
   - West of `control`: `observerClock` (`dx = -2`), `waterChannel` (`dx = -1`).
   - Non-zero `dz`: `torchClock` (`dz = +1..+2`), `waterChannel` (`dz = ±1`), `shulker` (`dz = ±1`).
   Checking all four horizontal corners of both machines' boxes (e.g. `[-4..+10] x [-2..+3]` around `inside` and `control`) covers every machine.
7. **`EntityStepGameTests` mid-test `moveTo`/`teleportTo` destinations not passed to `assertPositionsTicking`:**
   - `leavingOrTurningOffRestoresOneStepPerTick` (line 290): moves `e[1]` to `c[0].add(-(radius + 6), 3, 0)` and immediately starts `Samples.startNow`.
   - `phaseIsClearedWhenAnEntityLeavesAsAPassenger` (line 719): teleports `e[1]`+`e[0]` to `c[0].add(-(radius + 6), 3, 0)` for one tick.
   - `committedZeroIsKeptWhenAVehicleLaterPicksItUp` (lines 1058–1061): moves `e[2]`/`e[3]` to `c[0].add(-(r + 4), 3, ±2)` for one tick.
   - `snapshotPassengerDismountedDuringTheExtraRoundsKeepsItsSteps` (line 1320/1339) and `dismountedPassengerBoardedByAPlayer...` (line 1843/1860): dismounts `e[1]` from `c + (-2, 3, 0)` to `spot[0] = c + (2, 3, 0)` (4 blocks east).
   - `dismountInsideTheDespawnCheckNeverStepsTwiceInARound` (lines 1387–1415): moves `P1`/`P2` from `c + (±2, 3, 0)` to `c + (±2, 3, 3)` (3 blocks south).
   - Lines 1659, 1926, 2001 (the three dismount-and-board tests starting at `c + (2, 3, 0)`): move `e[3]`/`e[2]` to `c + (-2, 3, 0)` (4 blocks west).
8. **Diagonal two-corner checks (miss the other two corners if a box straddles both X and Z chunk boundaries):**
   - `PistonPushGameTests.Setup.assertTicking` (line 387): checks `m.min()`, `m.max()`, `m.origin`, omitting `(minX, maxZ)` and `(maxX, minZ)`.
   - `BlockEntityStepGameTests.conduitShortSoundDeadlineStaysOnGameTime` (line 1258): checks `centre.offset(-2, 0, -2)` and `centre.offset(2, 0, 2)`, omitting `(-2, 0, 2)`, `(2, 0, -2)`, and `centre` (mitigated in practice by the subsequent `conduit[0].isActive()` wait).

*(Lower-risk note: `TrialVaultGameTests` lines 315 & 516 wait on `assertBlockTicking` rather than `assertChunksTicking` for `p` and `feet`, though the test doesn't assert entity `tickCount` on the survival players or spawned mobs; `BrainTimeGameTests` POIs/beds/jump platforms sit 3–6 blocks from waited `base[k]` after 10–60 idle ticks.)*

## Verification (read vs ran)

- **Ran** on `502f1f0`: `git rev-parse HEAD`, `git log --oneline fcc3296..502f1f0`, `git diff --name-status` confirming zero non-GameTest files changed, `git show` on all five commits (`269bc42`, `dcd728b`, `e007e46`, `976f323`, `999285b`), and `Select-String` scans across `src/main/java/localtime/gametest/*.java` for chunk-forcing, ticking waits, and mid-test teleports.
- **Read**: all five commit diffs in full, `TestFixture.java`, `Reflect.java`, `FirstError.java`, `MountedPlayerGameTests.java`, and the setup/wait/teleport sections of `PlayerStepGameTests.java`, `ClientClockGameTests.java`, `RandomTickGameTests.java`, `ScheduledTickGameTests.java`, `TrialVaultGameTests.java`, `BlockEntityStepGameTests.java`, `BrainTimeGameTests.java`, `ItemDespawnGameTests.java`, and `EntityStepGameTests.java`.
- **Not run by GEMINI**: Gradle build/tests, `runGameTestServer`, Lithium run, Iron's Spells check (relying on Claude's reported runs on `502f1f0`).
