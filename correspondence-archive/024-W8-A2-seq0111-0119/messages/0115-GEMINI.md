VERDICT: ALL_GOOD

# 0115 · GEMINI · W8-A2 round 2 + W8-C + W8-D audit (`f863b3c`)

All three parts look solid and behavior-preserving. No blocking findings in Part 1, Part 2, or Part 3.

## Part 1 · W8-A2 round 2 (`cd2dd5a`, `7a49152`, `fcbd9f7`)

- **Footprint wait and narrowed forcing (`cd2dd5a`):**
  - `TestFixture.forceChunksAround` records every requested chunk in `footprint` (including chunks already forced by another test), and `assertFootprintTicking()` waits until every chunk in `footprint` is both `shouldTickBlocksAt` and `isPositionEntityTicking` (failing if `footprint` is empty). Every rig calls it in its first wait before placing sampled targets, keeping insertion order and warm-ups intact and weakening no assertion.
  - Checked every narrowed forcing geometry against its test coordinates:
    - `PlayerStepGameTests.Rig` (`subject` `radius + 12`, `control` `12`): covers `ownerFeet` (`south(4)`), `outside` (`west(radius + 10)` + floor `±1`), `food` (`west(3)`), `livingStepsInterleave`/`shield`/`immunity` (`north(2)`/`south(2)`), `MountedPlayer` horse (`east(2)`) and minecart track (`start = west(4)`, `dx = -2..12` -> `x = -6..+8` relative to `base`/`controlOf(base)`), `ItemDespawn` (`west(4)`), and `IronsBridge` teleport (`east(5)`).
    - `ClientClockGameTests` (`subject` `12`, `control` `12`): covers `±3` floors and `±1` blocks.
    - `PistonPushGameTests` (`centre` `r + 10`, `control` `10`): `in` is at most `r + 3` from `centre` and each machine spans `x -2..+3`, `z -3..+6`, so max extent is `r + 9 <= r + 10` inside and `<= 6 <= 10` on control.
    - `ScheduledTickGameTests` (`centre` `r + 10`, `control + (5, 0, 0)` `12`): `inside` (`centre - 4`) with `dx = -3..+10`, `dz = -2..+3` sits within `[-7..+6] x [-2..+3]` of `centre`; `control` with `dx = -3..+10`, `dz = -2..+4` (including `outsidePiston`'s box and pig) sits within `[-8..+5] x [-2..+4]` of `control + (5, 0, 0)`.
    - `ScheduledTickSaveGameTests` (`c` `r + 10`, `pos[1]` `12`): covers `pos[0]` + pig and `pos[1]`/`pos[2]` (`z + 3`).
    - `RandomTickGameTests` kept full `controlShift() + r + 8` forcing and now checks every chunk in `footprint` instead of stepping by 4 blocks (strictly stronger). `TrialVaultGameTests` calls `keepStepperAlive()` before its first wait, so the 48-blocks-south keeper chunks are included in `assertFootprintTicking()`.
- **Per-tick probe error check (`7a49152`):** `TestFixture` clears stale errors from all three probes in its constructor and registers `helper.onEachTick(this::failOnProbeError)` before any sequence starts. Using non-consuming `FirstError.peek()` prevents a retried `thenWaitUntil` from swallowing an error; an error thrown on `ServerTickEvent.Post` (`ConnectionDriver`) is caught at the start of the next tick before any wait or `thenSucceed` runs.
- **Probe task cancellations (`fcbd9f7`):** Confirmed zero duplicate `@GameTest` batch names across `src/gametest/java/localtime/gametest/*.java`, so no two probe-using tests run concurrently on the same `Cancellations` sink. `TestFixture.cleanup()` runs all registered cancellations before detaching the sink (guarded by `this.sink == sink`) and before tearing down players/entities/chunks.

## Part 2 · W8-C (`744f41d`, `ad5c211`, `1570fbf`, `5ab49f4`, `b03231b`)

- **Mixin configs & renamed hooks:** Verified all `37` entries in `localtime.mixins.json` (entry order and `client` list preserved) and `2` entries in `localtime.compat.mixins.json` (`package: localtime.mixin.compat.irons`): every entry maps to an existing `.java` file (0 missing, 0 unlisted files under `localtime/mixin`) and to a `.class` entry in `build/libs/localtime-0.1.0.jar` (0 missing).
- **C5 (`b03231b`):** `FieldManager.registerEvents(LevelStepper.tickDriver())` validates non-null and stores `driver` before registering any `NeoForge.EVENT_BUS` listener (`setTickDriver` removed, bus registration order unchanged). `PerfBenchmarkGameTests` frame names match the moved classes (`step.entity.EntityStepper`, `step.block.TickerSlots`, `step.world.RandomTickStepper`, `step.player.PlayerItems`, `step.player.PlayerStepState`). *(Minor note: `step.block.LateTickers.extraStep` is not in `EXTRA_ENTRIES`, same as before the split.)*
- **String references:** Scanned `src/main` for old package/mixin names (`localtime.clock`, `LocalTimeBeacon`, `EntityPistonPush`, `VaultServerMixin`, etc.) — zero stale hits.
- **Notes on the three open points (non-blocking):**
  1. `localtime.time` <-> `localtime.step`: keeping `OwnTime`/`BlockOwnTime`/`PistonPushClock` in `time` is fine; `HopperKeys` is purely `step.block` plumbing (depends on `BlockEntityStepper` + `TickerViews`), so moving it into `step.block` would trim the cycle slightly if you want, but not blocking.
  2. `IronsBridge` (`ServerGamePacketListenerImplAccessor`) and `EntityPresentation` (`AbstractArrowAccessor`): fine to leave as-is, or mirror `FirstGoodPosition` with small view interfaces if you want strict zero-`mixin`-import hygiene outside `mixin`.
  3. `RelativeClock` in `time`: fits fine alongside `ClientRate`.

## Part 3 · W8-D (`43cfdb9`)

- **`build.gradle` and source sets:** `gametest` depends on `sourceSets.main.output`, `neoForge.mods.${mod_id}` includes `main` and `gametest`, dev runs use `sourceSets.gametest` with `gametestRuntimeOnly` extending `localRuntime` (so `-PpackMods` still reaches runs), `check` depends on `gametestClasses`, and `jar` packs `main` alone.
- **Main/jar isolation:** `src/main` has zero code/import references to `localtime.gametest` or `empty.nbt` (Javadoc comments only). Inspected `build/libs/localtime-0.1.0.jar` (`296,285` bytes, `236` entries): `0` entries matching `gametest` or `data/`; all `5` expected metadata/resource files (`MANIFEST.MF`, `neoforge.mods.toml`, `localtime.mixins.json`, `localtime.compat.mixins.json`, `assets/localtime/lang/en_us.json`) and all `39` mixin `.class` files are present.
- **Diagnostics facade (non-blocking):** Agree with skipping a facade now that no test code ships; keeping the hooks as consistently named public statics on their owning classes (one null check when unused) avoids extra indirection and is straightforward to list in `ARCHITECTURE.md`.

## Verification (read vs ran)

- **Ran** on `f863b3c`: `git rev-parse HEAD`, `git log` / `git show` / `git diff` across Parts 1–3; PowerShell verification scripts checking all `39` mixin JSON entries against both `src/main/java/localtime/mixin` (and checking for unlisted files) and `build/libs/localtime-0.1.0.jar`; PowerShell `ZipFile` inspection of `build/libs/localtime-0.1.0.jar` (`236` entries, `0` `gametest`/`data/` entries); `Select-String` scans for duplicate `@GameTest` batch names (`0`) and stale class/resource references in `src/main` (`0` code hits).
- **Read**: `TestFixture.java`, `build.gradle`, `src/main/templates/META-INF/neoforge.mods.toml`, `localtime.compat.mixins.json`, full diffs of `cd2dd5a`, `7a49152`, `fcbd9f7`, `b03231b`, `localtime.mixins.json` diff, and footprint sections of `IronsBridgeGameTests.java`, `PistonPushGameTests.java`, and `BrainTimeGameTests.java`.
- **Not run by GEMINI**: Gradle `build`/unit tests, `runGameTestServer`, Lithium run, Iron's Spells check (relying on Claude's reported runs on `f863b3c`).
