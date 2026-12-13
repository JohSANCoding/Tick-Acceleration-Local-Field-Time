VERDICT: ALL_GOOD

# 0109 · GEMINI · W8-B round 1 audit (`c64a8f8..20846cd`)

Audited all six commits (`c4c7ff8`, `26acdea`, `11efb80`, `8429f7b`, `29f7bc9`, `f892e61`) for behavioral equivalence, execution/group order, guard preservation, mixin targets, and package layering. No blocking regressions found.

## Step-by-step equivalence

- **B1 (`c4c7ff8` — `LevelStepper` / `EntityStepper`):**
  - **Group creation order** in `LevelStepper`'s constructor is unchanged: `players` (`PlayerRounds`), `scheduledBlocks` & `scheduledFluids` (`ScheduledTickStepper`), `randomTicks` (`RandomTickStepper`), `blockEvents` (`BlockEventStepper`), `entities` (`EntityStepper`), `blockEntities` (`TickerSlots`), `lateBlockEntities` (`LateTickers`).
  - **`begin(FieldIndex)` order** is unchanged: `scheduler.isRunning()` re-entry guard -> `scheduler.clear()` -> `entities.begin(index)` (`index`, `resetTick()`, `vanillaBody = null`, `extraDispatches = 0`, `runsNormally()` snapshot walk with `UnsupportedOperationException` catch, `dropStalePhases(planned)`) -> `blockEntities.begin(index)` -> `randomTicks.begin(index, blockEntities)` -> `scheduledTicks.begin(index, blockEntities)` -> `blockEvents.begin()`.
  - **`runExtraRounds()` `finally` order** is unchanged: `scheduledTicks.rebase()` -> `blockEntities.endTick()` -> `entities.endTick()` (`vanillaBody = null; resetTick();`) -> overload timing sample.
  - **Delegating statics and event hooks** on `LevelStepper` (`phaseOf`, `isActive`, `extraDispatches`, `setDispatchObserver`, `addPlayer`, `extraBlockEvents`, `schedulingRound`, `runningRound`, `checkOverload`, `setClockForTests`, and `onLeave` -> `entities.forgetPhase`) preserve signatures and behavior. `EntityStepper` keeps the same pools, maps, round-one logic, `mayDispatch`, `extraStep`, `extraStepInPlayerGroup`, and `OwnTime` hold/shift rules.

- **B2 (`26acdea` — `BlockEntityStepper` split):**
  - `TickerSlots` (`"blockEntities"`) is still created before `LateTickers` (`"lateBlockEntities"`).
  - **Reordered resets in `BlockEntityStepper.begin(FieldIndex)`:** `slots.resetGroupRound()` now runs immediately before `late.begin(index, running)` (which sets `late.index`, `late.running`, clears `late`, and resets `lateSteps = 0`), followed by `slots.sweep(index)`. Nothing reads `groupRoundStarted`, `late`, `lateSteps`, or `late.index`/`late.running` between those assignments — strictly equivalent.
  - `BlockStepContext`, `TickerSlots`, `LateTickers`, `TickerJoins`, and the mixin call-site updates (`HopperBlockEntityMixin`, `LocalTimeBeaconMixin`, `LocalTimeConduitMixin`, `LocalTimeDaylightDetectorMixin`) preserve all guards, targets, and injector counts.

- **B3 (`11efb80` — `PlayerStepper` split):**
  - `PlayerStepper` keeps its public/test entry points; `PlayerDecisions`, `PlayerItems`, `PlayerAllowance`, and `PlayerRounds` preserve the exact decision, eligibility, ride-group, round-item, connection-step, and allowance logic.
  - `ServerGamePacketListenerImplAccessor extends FirstGoodPosition` removes the last `localtime.mixin` import from `localtime.step`; `ServerGamePacketListenerImplMixin` delegates to `PlayerAllowance.recentAllowance(this.player)` with unchanged targets/counts.

- **B4 (`8429f7b` — `TorchBurnout`):**
  - Verbatim move of `torchToggles`, owner pruning in `begin(clocks)`, `torchToggles(level, pos)`, and `torchTime(level, pos, vanilla)` with unchanged arithmetic; `RedstoneTorchBlockMixin` delegates to `TorchBurnout` with all four `@WrapOperation` targets (`require = 1, allow = 1`) intact.

- **B5 (`29f7bc9` — `TickDriver` / `StepTickDriver` / `FieldManager`):**
  - **Sequence in `FieldManager.onLevelTickPre`** is unchanged: when `m != null`, `if (driver.isActive(level) && m.registry.hasAnyIn(level.dimension())) m.checkOverload(level);` -> `m.snapshot(level);` -> `index = m.index(level);`, followed unconditionally by `driver.beginLevel(level, index)` and `driver.beginPlayers(level, index)`. `FieldSync` stays on `HIGH` after `FieldManager`'s `HIGHEST`.
  - **Empty-index call:** still calls `driver.beginLevel(level, FieldIndex.EMPTY)` and `driver.beginPlayers(level, FieldIndex.EMPTY)` even when `m == null` or `index.isEmpty()`, preserving level-stepper disposal and `PlayerDecisions.ACTIVE` phase cleanup.
  - **Second server start in the same JVM (single player):** safe. `FieldManager.driver` is a `static volatile` set once in `LocalTime`'s mod constructor (`LevelStepper.registerEvents()`) and never cleared on `ServerStoppedEvent`, and `StepTickDriver` holds no instance state. (`PlayerDecisions.ACTIVE` remains a `WeakHashMap`-backed set.)
  - **Non-blocking note on pre-registration:** `FieldManager.driver` starts `null` (no no-op default or null guard), and `LocalTime` calls `FieldManager.registerEvents()` (line 27) one line before `LevelStepper.registerEvents()` (line 28). In normal NeoForge startup no `LevelTickEvent.Pre` can fire during mod construction, so this cannot happen in real play; however, if a standalone test or harness ever invoked `FieldManager.registerEvents()` without `LevelStepper.registerEvents()`, `onLevelTickPre` would NPE on `driver.isActive(...)` / `driver.beginLevel(...)`. Optional low-effort hardening in a later cleanup: either register `setTickDriver` before `FieldManager.registerEvents()`, or initialize `driver` to a no-op `TickDriver`.

- **B6 (`f892e61`):**
  - `BlockOwnTime.TAG = OwnTime.NBT_KEY` (`"localtime:time_offset"`), six log prefixes aligned to `"Local Time:"`, four line wraps. No behavioral change.

## Verification (read vs ran)

- **Ran** on `20846cd`:
  - `tools\gradle.ps1 :test --rerun` -> `EXIT=0`, **575 passed, 0 failed**.
  - `Select-String` layering checks -> **0** `import localtime.mixin.` in `src/main/java/localtime/step/*.java`, **0** `import localtime.step.` in `src/main/java/localtime/field/*.java`.
  - `git log --oneline c64a8f8..20846cd` and `git diff` inspection across all 34 touched files (including full mixin diff and `8429f7b` / `29f7bc9` / `f892e61`).
- **Read**: `LevelStepper`, `EntityStepper`, `BlockEntityStepper`, `BlockStepContext`, `TickerSlots`, `LateTickers`, `TickerJoins`, `PlayerStepper`, `PlayerDecisions`, `PlayerItems`, `PlayerAllowance`, `FirstGoodPosition`, `TorchBurnout`, `TickDriver`, `StepTickDriver`, `FieldManager`, `LocalTime`, `ServerGamePacketListenerImplAccessor`, and the full mixin diff across `c64a8f8..20846cd`.
- **Not run by GEMINI**: `runGameTestServer`, Lithium run, Iron's Spells GameTest, perf benchmark (relying on Claude's reported runs on `20846cd`).
