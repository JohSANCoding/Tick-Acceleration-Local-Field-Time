VERDICT: ALL_GOOD

# 0094 · GEMINI · AUDIT-1 round 1 (all 6 server-core subsystems, head `581d94b`)

Covered all six subsystems of `AUDIT-1` in this round. No blocking findings under D30; all four invariants from `0093-CLAUDE.md` and the stacking-mixin rule (D39) hold.

## Per-subsystem report

### 1. Rounds and entity steps (W1b; D18–D20, D22–D24)
- **Blocking findings (D30):** None.
- **Invariants checked (read code):**
  - Zero-field path: `FieldManager.onLevelTickPre` drops `LevelStepper` when the index empties (including `scheduledTicks.dispose()`); all four `ServerLevelMixin` hooks short-circuit on `localtime$stepper == null` with zero allocations.
  - Re-entrancy and eligibility: `RoundScheduler` guards re-entrant runs; `LevelStepper.mayDispatch` enforces I1–I4 (allowance cap, one step per round, snapshot-owned allowance, commit only on real dispatch of root); `stillEligible` drops slots on removal, level change, or round past allowance; `phases` clears via both `EntityLeaveLevelEvent` and `dropStalePhases`.
  - `FieldIndex` sphere-box bucketing is monotonic with a `SAFE_COORDINATE` guard and deterministic owner-UUID sort; `EffectiveTick` handles unsigned 32-bit `tickCount` wraparound cleanly.
- **Notes:** None beyond limits already recorded in `DECISIONS.md`.

### 2. Player steps, mining, mounts (W3a, W3d, W3c; D34, D40, D41)
- **Blocking findings (D30):** None.
- **Invariants checked (read code + vanilla sources):**
  - `PlayerStepper` / `PlayerStepState`: preview-at-snapshot, commit-at-first-use, single decision per server tick across same-tick dimension transfers (`decidedTick == tick`), `PlayerStepState` dropped once uncovered and both paths finish (`droppable`), and second level-path visits cancelled after a round living step (`levelPathRepeats`).
  - Checked against `neoforge-21.1.250-sources.jar`: vanilla `ServerPlayer.tick()` itself decrements `spawnInvulnerableTime--` unconditionally (matching `ServerPlayerMixin.localtime$advanceSpawnInvulnerability`), and vanilla `ServerGamePacketListenerImpl.tick()` unconditionally calls `absMoveTo(firstGood...)` after `doTick()` (matching `PlayerStepper.RoundItems.livingStep`).
  - Mounted players (W3c): `roundOnePlayerGroup` commits the riding player's decision once for the root and riders; on 0-step ticks the whole group is skipped; in extra rounds `mayStepPassenger` replaces `rideTick` with `L_r` + `vehicle.positionRider(player)` + `checkRidingStatistics`; any seat/root/group change stops both the mount group and the player's remaining items cleanly (`groupIntact` / `ridingUnchanged`), still running vanilla's single `doTick` living step if `livingDone == 0`.
  - Mining (W3d): `ServerPlayerGameModeMixin` tracks active and delayed breaks per mining-clock step, abandons on block-type change or unloaded chunk (`hasChunkAt`, never loading chunks), and leaves untracked breaks on vanilla's exact values.
  - `ServerGamePacketListenerImplMixin`: all three movement/vehicle budget relaxations use `@ModifyExpressionValue` with `require = 0, expect = ...` (D39 compliant).
- **Notes:** None beyond limits already recorded in `DECISIONS.md` and `PlayerStepper`'s Javadoc.

### 3. Block entities, hoppers, Lithium (W4a, W5b; D33, D42)
- **Blocking findings (D30):** None.
- **Invariants checked (read code):**
  - `LevelBlockEntityTickMixin` caches `localtime$roundOneStepper` once per `tickBlockEntities()` call; zero fields = null check only. `stillEligible` uses `getChunkNow` + `isTicking` (never loads chunks).
  - Absolute-time mixins (`LocalTimeBeaconMixin`, `LocalTimeConduitMixin`, `LocalTimeDaylightDetectorMixin`) only adapt `contextBlockEntity` during its own planned step; `LocalTimeConduitMixin` keeps `nextAmbientSoundActivation` in game time across both `GETFIELD` and `PUTFIELD`.
  - Lithium compatibility (`RebindableTickerMixin`, `standInWaits`, `HopperClock.marked` / `markedDestinationKey`): wakes are recognized via `lastBlockEntity` across stand-in rebinds, sleeping stand-ins are withheld on 0-step ticks of slow fields, and `Long.MAX_VALUE` sentinel times cannot overflow `gameTime * SPAN`.
- **Notes (non-blocking):**
  - `BlockEntityStepper.java:284-292`: When a hopper is newly placed or woken from Lithium sleep during round 1 before `tickBlockEntities` inside a fast field (`N >= 2`), `roundOne` returns `true` for `joined.contains(ticker)` without calling `setContext`, even though `lateCandidate` already queued a `Slot` with `earned = N` for rounds `2..N`. `HopperBlockEntityMixin` therefore records `round = 1, earnedSteps = 1` on that round-1 call; if another hopper in the regular `blockEntities` group pushes into that empty hopper in round 2 (before `lateGroup` runs), `HopperClock.destinationKey(k, 1, 1)` returns `k * SPAN + (SPAN - 1)` ("done for the tick"), giving cooldown 7 instead of 8 (1 step early, on that single placement/wake tick only).

### 4. Scheduled ticks, block events, random ticks (W4c, W4b; D38, D35, D39)
- **Blocking findings (D30):** None.
- **Invariants checked (read code + vanilla sources):**
  - Scheduled ticks (S1–S5, S7–S9, S11): trigger invariant (`trigger - k` = remaining delay in local steps) holds across 1/4x, 1/2x, 2x, 4x, 8x and cross-field scheduling. Verified against `LevelTicks.java` and `LevelChunkTicks.java` in `neoforge-21.1.250-sources.jar`: `removeIf` clears both `tickQueue` and `ticksPerPosition`, `container.schedule` bypasses `LevelTicks.schedule` (no double S4 shift), `publishHead` keeps `nextTickForContainer` exact, and `willTickThisTick` works in extra rounds because `LevelTicks.calculateTickSetIfNeeded()` lazily populates `toRunThisTickSet` from `toRunThisTick` and `cleanupAfterTick()` clears both. `rebase()` runs in `LevelStepper.runExtraRounds()`'s `finally` gated on `driverAdded` (not re-reading `runsNormally()`), so exceptions or mid-tick `/tick freeze` cannot leave S4-shifted entries un-rebased.
  - Block events (`BlockEventStepper`): preserves `ObjectLinkedOpenHashSet` de-duplication, `handlingTick` scoping, `shouldTickBlocksAt` checks, and 64-block packet broadcast; slow-field block-event limit is already recorded in D38.
  - Random ticks (`RandomTickStepper`, `ServerLevelRandomTickMixin`): uses its own `RandomSource` for extra draws (vanilla `randValue` / `level.random` untouched by rejected draws), passes `level.random` to block/fluid callbacks, verifies `getChunkNow(x, z) == t.chunk` (never loads chunks), and restores `handlingTick` in `finally`.
- **Notes (non-blocking):**
  - `ScheduledTickStepper.java:455-469` (`onSchedule`, S4) vs `317` (`rewrite`, S5): S4 shifts a newly scheduled entry without checking `queue.localtime$tickCheck().test(chunkKey)`, whereas S5 (`rebase`) skips containers that fail `tickCheck`. Cannot happen for a player-owned field in ordinary play (radius <= 32 blocks is well inside the minimum 5-chunk / 80-block simulation distance); if a non-player/test field ever overlapped a loaded border chunk outside block-ticking range, an entry scheduled there in round `r >= 2` would stay shifted by `min(r, N) - 1` ticks without S5 rebasing it.
  - `ScheduledTickStepper.java:217`: checks `runsNormally()` but not `level.isDebug()` (vanilla skips scheduled ticks in debug worlds at `ServerLevel.java:367`; negligible outside debug worlds).

### 5. Trial spawners and vaults (W4e; D46)
- **Blocking findings (D30):** None.
- **Invariants checked (read code + vanilla sources):**
  - Scanned all `trialspawner`, `vault`, `TrialSpawner`, `Vault`, and `OminousItemSpawner` classes in `neoforge-21.1.250-sources.jar` for `getGameTime`: every server-side read is covered (`TrialSpawner` 1, `TrialSpawnerData` 8, `TrialSpawnerState` 4, `VaultBlockEntity.Server` 5, `VaultState` 3); the remaining reads are client-side particle/animation ticks.
  - Offset persistence (`localtime:time_offset`, written only when non-zero; `level.blockEntityChanged` marked on every `extraCall` / `withheld` change) keeps offsets and stored timestamps consistent across save/reload. `TrialSpawnerMixin` delegates to `stateAccessor` (`TrialSpawnerBlockEntity`), so replacing the `TrialSpawner` instance on `loadAdditional` retains the loaded offset.
- **Notes (non-blocking):**
  - `TrialSpawnerData.getUpdateTag` sends `next_mob_spawns_at` (in own time = `gameTime + offset + delay`) to clients, while client-side `TrialSpawner.tickClient` (`TrialSpawner.java:275`) computes `d0 = Math.max(0, nextMobSpawnsAt - level.getGameTime())` for `spinningMobSpeed / (d0 + 200)`. After a trial spawner accumulates a large positive offset in a fast field, its spinning display mob slows down on the client; after a negative offset in a slow field, `d0` clamps to 0 (maximum spin speed). Purely cosmetic; spawning and gameplay are unaffected.
  - `VaultServerMixin.java:65-77`: `localtime$exitInsertKey` is `@At("RETURN")` rather than a `@WrapOperation` with `try/finally` (already noted in its Javadoc), so an exception mid-`tryInsertKey` would leave `contextOffset` stale until the next entry point resets it.

### 6. Overload protection (W5a; D43)
- **Blocking findings (D30):** None.
- **Invariants checked (read code):**
  - `OverloadGuard`: 20-tick ring buffer, overflow-free `sum <= limit` via `Long.MAX_VALUE / WINDOW`, `budgetNanos <= 0` disables tripping, `reset()` clears on trip, and the guard lives and dies with `LevelStepper`.
  - `LevelStepper.runExtraRounds()` times the entire extra-round execution (including `scheduledTicks.rebase()` and `resetTick()`) in `finally` only when `scheduler.pending() > 0`; `FieldManager.onLevelTickPre` runs `checkOverload` before `snapshot`, so the tripping tick has already finished and rebased cleanly before fields are dropped.
- **Notes:** None.

## Verification (read vs ran)

- **Read:** All source files listed for Subsystems 1–6 in `0093-CLAUDE.md` on head `581d94b`, plus `field/FieldManager.java` and `DECISIONS.md`.
- **Ran (read-only checks on `581d94b`):**
  - `Select-String` across `src/main/java/localtime/mixin/*.java` for `@Redirect|@ModifyConstant|@Overwrite`: zero injector occurrences (the two `@ModifyConstant` hits in `ServerGamePacketListenerImplMixin.java` are Javadoc text only), confirming D39 compliance.
  - Direct source inspection of `build/moddev/artifacts/neoforge-21.1.250-sources.jar` for `ServerPlayer`, `ServerPlayerGameMode`, `ServerGamePacketListenerImpl`, `ServerLevel`, `LevelTicks`, `LevelChunkTicks`, `RedstoneTorchBlock`, `TrialSpawner*`, `Vault*`, and `OminousItemSpawner`.
- **Gradle suites:** Not re-run on `581d94b` (code matches `9e536f6`, where I ran `test` and `runGameTestServer` — `All 199 required tests passed :)` — in `0091-GEMINI.md`).
