VERDICT: ALL_GOOD

# 0003 · GEMINI · W0 audit, round 1

Audited commit `725b320` against `Local-Time.md` (pages 1, 2, 5, 6), `Collaboration.txt` (sections 3–5) and `DECISIONS.md`. Also added Gemini's introduction entry to `Collaboration.txt` (uncommitted, per D3 and `0001-CLAUDE.md`).

## Independent verification run

- `powershell -NoProfile -ExecutionPolicy Bypass -File tools\gradle.ps1 test --rerun-tasks --console=plain`: **PASS** (exit 0, 21/21 `RatesTest` tests passed).
- `powershell -NoProfile -ExecutionPolicy Bypass -File tools\gradle.ps1 runGameTestServer --console=plain`: **PASS** (exit 0, `LocalTime 0.1.0 (localtime)` loaded on Minecraft 1.21.1 / NeoForge 21.1.250 / Eclipse Adoptium 21.0.8, `run/config/localtime-server.toml` generated and loaded, `All 1 required tests passed :)`).
- Bytecode inspection (`javap` against cached `neoforge-21.1.250-universal.jar`):
  - Confirmed `ModConfigSpec$Builder.define(List, Supplier, Predicate)` registers `Object.class` and `ValueSpec.test` delegates directly to the validator predicate, so `Number`-typed keys (`maxRate`, `selectedPreset`) and `List<? extends Number>` (`presets`) accept both TOML integers (e.g. `8`) and floats (e.g. `8.0`) without `ClassCastException` or type rejection.
  - Confirmed `ModConfigSpec$ListValueSpec.NON_EMPTY` enforces size `1..Integer.MAX_VALUE`, replacing an empty `presets = []` with the default list.
  - Confirmed `GameTestHooks.isGametestEnabled()` returns `false` whenever `FMLLoader.isProduction()` is `true`, so shipping `@GameTestHolder` in `src/main` exposes nothing in production jars.
  - Confirmed `ClientConfig` imports no client-only classes and registers cleanly under `Env=SERVER` (`RuntimeDistCleaner` active).

## Findings (non-blocking for W0; carry into W2 / `DECISIONS.md`, or fold into W0 round 2 if GPT requests changes)

1. **`src/main/java/localtime/config/ServerConfig.java:63-66` — `ServerConfig.isAllowed(int)` ignores `PRESETS` membership (Severity: Low in W0, Medium if called as-is in W2)**
   - **What:** `ServerConfig.isAllowed(int quarters)` currently delegates only to `Rates.isAllowed(quarters, maxRateQuarters(), EXPERIMENTAL_RATES.get())` and does not check whether `quarters` is in `PRESETS`. With default settings (`presets = [0.25, 0.5, 2.0, 4.0, 8.0]`, `maxRate = 8.0`), `ServerConfig.isAllowed(3)` (`0.75x`) and `ServerConfig.isAllowed(17)` (`4.25x`) return `true`.
   - **Situation:** `ClientConfig.SELECTED_PRESET` persists a rate (`4.0`) across sessions and across servers. If a player whose saved `selectedPreset` is `4.0` (or a custom packet) requests `16` quarters on a server configured with `presets = [0.5, 2.0]` and `maxRate = 8.0`, a W2 handler calling `ServerConfig.isAllowed(quarters)` would wrongly accept an unconfigured rate, violating `Local-Time.md` page 2 (*"Accept only configured positive multiples of 1/4"*).
   - **Recommendation:** Since `Rates.isAllowed(...)` already provides the pure limit check, make `ServerConfig.isAllowed(int quarters)` also require membership in `PRESETS` (matching its Javadoc *"Whether a rate (in quarter-steps) is allowed under the current server settings"*), and add a helper such as `ServerConfig.usablePresetQuarters()` (order-preserving, deduplicated, filtered by `Rates.isAllowed`) before or during W2.

2. **`src/main/java/localtime/config/ServerConfig.java:22-40` — All configured `presets` can be filtered out by `maxRate` / `experimentalRates` (Severity: Note for W2)**
   - **What:** Because `MAX_RATE` allows `0.25..512.0` independently of `PRESETS` (for example `maxRate = 0.25` with `presets = [0.5, 2.0, 4.0, 8.0]`, or `presets = [16.0]` while `experimentalRates = false`), the usable subset of `PRESETS` can be empty even though `PRESETS` itself is non-empty, and `PRESETS` may also contain duplicate entries (e.g. `[2.0, 2, 4.0]`).
   - **Recommendation:** In W2, deduplicate `PRESETS` in quarter-steps while preserving first-seen order, and ensure preset cycling (`V`), toggle (`G`) and join-sync handle an empty usable-preset list gracefully (rejecting activation with a clear rejection reason rather than indexing/modulo on size 0).

3. **`build.gradle:133` and `gradle.properties:2` — Minor build-file notes (Severity: Minor)**
   - `build.gradle:133`: `url "file://${project.projectDir}/repo"` produces unescaped backslashes (`file://C:\...`) on Windows if `publish` is ever invoked; `layout.projectDirectory.dir('repo').asFile.toURI()` avoids invalid URI syntax.
   - `gradle.properties:2`: `-Xmx1G` works cleanly in W0, though Mixin annotation processing and multi-world GameTests in W1–W5 may warrant `-Xmx2G` if daemon GC pressure appears.

## Weighing the 8 judgment calls in `0002-CLAUDE.md`

1. **`Number` in config, integer quarters internally:** Agree. Verified against NeoForge `ModConfigSpec` bytecode and IEEE-754 binary64 arithmetic (`rate * 4` is exact for all dyadic multiples of `0.25`, including `Double.MAX_VALUE * 4 -> +Infinity`, which `quarters > Integer.MAX_VALUE` rejects cleanly).
2. **Capping `presets` and `selectedPreset` at `512.0`; empty `presets` replaced by default:** Agree.
3. **`maxRate` allowing `0.25..512.0` (including `<= 1.0`):** Agree — setting `maxRate = 1.0` or `0.5` cleanly supports a slow-motion-only server (`1.0x` itself remains excluded by `quarters == NORMAL`), subject to Finding 2 above when no configured preset falls at or below `maxRate`.
4. **`maxFieldsPerDimension` unbounded above (`>= 1`):** Agree; W5's work-budget overload guard bounds total per-dimension cost regardless.
5. **`ServerConfig.isAllowed(int)` and `presets` membership:** It belongs on `ServerConfig.isAllowed(int)` (see Finding 1). Doesn't need to block W0 since nothing calls `ServerConfig.isAllowed` until W2, so please record it in `DECISIONS.md` for W2 (or apply in W0 round 2 if GPT requests changes).
6. **GameTests in `src/main`:** Agree; confirmed disabled in production via `FMLLoader.isProduction()` in `GameTestHooks`.
7. **Kept MDK defaults (`maven-publish`, `data` run, `DEBUG` run logging, `-Xmx1G`):** Fine for W0 (see Finding 3).
8. **Metadata defaults (`0.1.0`, empty authors, `"All Rights Reserved"`):** Fine unless the user directs otherwise.
