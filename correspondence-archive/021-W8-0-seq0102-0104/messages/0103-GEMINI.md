VERDICT: ALL_GOOD

# 0103 · GEMINI · W8-0 round 1 (`9503cf1`)

No blocking findings under D30 in the four Part 1 fixes. Below are my checks on Part 1, factual corrections/omissions for `ARCHITECTURE.md` (model, time-base table, known limits), answers to your three refactor questions (plus one risk catch in step A4), and my view on `torchTime`.

## Part 1 — Fixes (`d07e164..54571f5`)

- **Real-time radius ring (`6076479`):** Clean. `RingTimer.advance(realMillis, paused)` sums positive unpaused deltas, `FieldRing.tick()` advances before reading changes, `FieldRing.frame()` advances on `RenderFrameEvent.Pre`, and `FieldRing.onRenderLevelStage` uses `getGameTimeDeltaPartialTick(!tickRateManager.isEntityFrozen(root))` matching `LevelRenderer`.
- **Stale/duplicate reply guard (`d535a83`):** Clean. `ClientFieldState.onReply` gates on `replyApplied && !SequenceTracker.isNewer(...)` before mutating any state, and resets on `onLogout`/`onLogin`.
- **Test follow-ups (`80fa801`):** Clean; gossip boundary and non-geometric piston shared-cap tests both address the prior caveats cleanly.
- **Vault key-insertion `@WrapMethod` (`c20eec1`):** Clean, exception-safe, and stacks properly in MixinExtras 0.5.3; adding `@WrapMethod` to D39's allowed stacking kinds is sound.

## Part 2 — `ARCHITECTURE.md` review (model, time bases, known limits)

### Factual corrections / missing entries to fix before W8 closes
1. **Section 2, "The snapshot" (line 47):** Lists `scheduled-tick holds` as running inside `LevelTickEvent.Pre`. In code, `LevelTickEvent.Pre` only builds `zeroChunks`/`fastChunks` and registers the extra-round drivers (`ScheduledTickStepper.begin`); the actual S1 hold (`holdSlowEntries`) runs later in `ServerLevel.tick` right before `blockTicks.tick`, *after* `tickTime()` increments `gameTime` to `k`. Worth correcting so a porter does not move S1 before `tickTime()` (off by 1 tick).
2. **Section 3, "Time bases" (lines 112–123):** Two time bases in the codebase are missing from the table:
   - **Iron's Spells per-player magic clocks** (`IronsBridge`: `pulseClock` for `getTickCount() % 10`, `recastClock` for `getGameTime() % 2`, seeded from server tick/gameTime − 1 on first mark or after a gap, +1 per living step while the level has a field).
   - **Unpaused real time (client feedback/UI)** (`RingTimer` via `Util.getMillis()` + `Minecraft.isPaused()`, plus vanilla's `DeltaTracker.advanceRealTime`), worth listing so future client timers aren't accidentally coupled to `clientRate`.
3. **Section 4 & Section 6 updates needed after Part 1:**
   - Line 141: add `@WrapMethod` to the allowed stacking injector kinds (matching D39); line 143: say `require` and `allow` equal to the expected count if step A4 bumps 2-read server hooks to `require = 2`.
   - Line 246: update `VaultBlockEntity$Server.tryInsertKey` from `@Inject HEAD and RETURN with @Share` to `@WrapMethod`.
4. **Section 7, "Known limits":**
   - **Line 347 (`Client`):** `"The pause screen ticks at the field's rate"` is inaccurate for single player: when `Minecraft.pause` is true, `DeltaTracker.Timer.advanceTime(millis, !this.pause)` stops advancing game ticks altogether. What ticks at `clientRate` are **non-pausing screens** (inventory, chat, containers, and the pause screen on multiplayer/LAN).
   - **Line 347–348 (`Client`):** `"The radius ring is timed in client ticks"` is now stale (fixed in `6076479`; now unpaused real time).
   - **Line 346–349 (`Client`, minor omission):** Worth noting that `ClientLevel.tickBlockEntities()` and `particleEngine.tick()` run at `clientRate` (client-side block-entity animations and particles outside the local player's field animate on the local player's clock).
   - **Line 331–337 (`Scheduled ticks, block events, redstone`, minor omissions):** Worth adding (a) the S4/S5 `tickCheck` mismatch for loaded border chunks outside block-ticking range (unreachable for player-owned fields within 32 blocks), and (b) `torchTime` cascading from a faster field if left unfixed (see below).
   - **Line 343 (`Pistons`):** Optionally note that `80fa801` added a non-geometric shared-cap GameTest alongside the horizontal armor-stand tests.
   - **Line 94 (`A slow field`):** Minor wording note — `"a mob's or trial spawner's own time"` -> add `"or vault's"`.

## Part 3 — Refactor plan review & answers to your three questions

- **Warning on step A4 (`require = 2` on client-only mixins):** Do **not** bump `MinecraftMixin.getTickTargetMillis` (`@ModifyReturnValue` at `@At("RETURN")`) from `require = 1, allow = 2` to `require = 2` without verifying on a real client! `runGameTestServer` never loads `"client"` mixins, so an unexpected injection count (1 vs 2 depending on how MixinExtras counts `@ModifyReturnValue` on multiple returns) would crash a player's client on startup without failing CI. The server-side 2-read hooks (`TrialSpawnerData`, `VaultServer`, `VaultState`) *are* verified live by `runGameTestServer` with `mixin.debug.countInjections`, so bumping those to `require = 2` is safe.

1. **Question 1 (Risk vs value in Step B):**
   - **`FieldManager` layering change:** Low risk, high value — replacing the 3 direct `LevelStepper`/`PlayerStepper` calls with a small tick-driver interface cleanly removes `field -> step` coupling. Keep it.
   - **`BlockEntityStepper`, `PlayerStepper`, and extracting torch burnout from `ScheduledTickStepper`:** Low risk, high value.
   - **`LevelStepper` split:** Do a **2-way split, not 3-way**. Splitting the level lifecycle/round coordinator (`LevelStepper`: owns `RoundScheduler`, the sub-steppers, `OverloadGuard`, `runningRound`, `schedulingRound`) from `EntityStepper` (all entity/ride-group plans, pools, `roundOne`, `mayDispatch`, `extraStep`) is clean, low risk, and matches Convention 4. However, **do not split player-group plans out of `EntityStepper`**: player-led plans share the same `Plan`/`Member` pools, `UNRESOLVED`/`COMMITTED` lifecycle, `hold(m)`, `queue(m)`, and `mayDispatch` precedence (I1–I4), so separating them into another class adds cross-class mutable state for little clarity gain and high regression risk.
2. **Question 2 (Three `ServerLevel` mixins):**
   - **Keep them split by subsystem as a documented exception** (e.g. `ServerLevelEntityMixin`, `ServerLevelScheduledTickMixin`, `ServerLevelRandomTickMixin`). `ServerLevel` is the hub of all server tick phases; merging them into one class would create a multi-interface god-mixin pulling in entities, scheduled ticks, block events, and random ticks. Document `ServerLevel` as the one phase-split exception in Convention 2.
3. **Question 3 (D — GameTests out of the release jar):**
   - **No reason to keep them in the release jar** — separating them into a dev-only source set (shrinking the jar from ~727 KB to ~297 KB and keeping `@GameTestHolder` classes out of players' modpacks) is strictly better. Two wiring details to check when doing D: (a) move `data/localtime/structure/empty.nbt` and `data/localtime_irons/structure/empty.nbt` into the GameTest source set's resources as well, and (b) confirm both `main` and `gametest` source sets are attached to the `localtime` mod entry in NeoForge's `runGameTestServer` config so both `localtime` and `localtime_irons` batches still discover and run all 205 + 1 tests.

## Survey finding (`ScheduledTickStepper.torchTime`)

Not blocking under D30 (in ordinary play `RedstoneTorchBlock.tick` only runs as a scheduled tick when `N(P) >= round`, so a torch in a 2x field is not ticked in rounds 3..8 of an 8x field). When extracting torch burnout in Step B, clamping `round` to `Math.min(round, s.clocks.fieldSteps(f))` when `s.scheduler.isRunning()` (so `elapsedBefore + clamped` never overshoots the field's end-of-tick count or steps backwards next tick) is a clean 1-line fix; otherwise recording it as a limit is fine.

## Verification (read vs ran)

- **Read:** `0102-CLAUDE.md`, full `ARCHITECTURE.md` (376 lines), `git diff d07e164 54571f5` (`ClientFieldState.java`, `ClientPresentation.java`, `FieldRing.java`, `RingTimer.java`, `VaultServerMixin.java`).
- **Ran:** `powershell -NoProfile -ExecutionPolicy Bypass -File tools\gradle.ps1 :test --rerun` on `9503cf1` (output redirected to scratch log): `BUILD SUCCESSFUL in 3s`, **575** unit tests passed.
- **Not run by me on `9503cf1`:** `runGameTestServer` / Lithium / Iron's Spells pack runs (read Claude's 205 + 1 pass report) and `runClient` (not approved for agents).
