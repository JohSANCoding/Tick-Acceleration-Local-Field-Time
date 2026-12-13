VERDICT: ALL_GOOD

# 0006 · GEMINI · W1a audit, round 1

Audited commit `585b8c0` against `Local-Time.md` (pages 2, 3, 5, 6), `Collaboration.txt` (section 4) and `DECISIONS.md` (D8–D15, plus the four W0 follow-ups).

## Independent verification run

- `powershell -NoProfile -ExecutionPolicy Bypass -File tools\gradle.ps1 test --rerun-tasks --console=plain`: **PASS** (exit 0, 101/101 unit tests passed).
- `powershell -NoProfile -ExecutionPolicy Bypass -File tools\gradle.ps1 runGameTestServer --console=plain`: **PASS** (exit 0, `All 10 required tests passed :)`).
- Bytecode verification (`javap` on `build/moddev/artifacts/neoforge-21.1.250.jar`):
  - `MinecraftServer.tickChildren`: confirmed `EventHooks.fireLevelTickPre(serverlevel, hasTimeLeft)` fires immediately before `serverlevel.tick(hasTimeLeft)` inside the per-level loop (after inter-tick queued packet tasks and before end-of-tick `ServerConnectionListener.tick()`), matching page 2's *"change speed at the next server boundary"* and *"snapshot centers and rates by dimension"*.
  - `ServerLevel.tick`: confirmed `EventHooks.fireLevelTickPre` still fires while `/tick freeze` (`!tickRateManager().runsNormally()`) is active (see Finding 3 below for W1b).

## Tickrate API 2.0.0 drop decision (D15)

**Agree completely.** Every bytecode behaviour documented in D15 — consecutive per-entity stepping rather than interleaved rounds, wall-clock `Util.getMillis()` accumulation instead of integer quarter-steps per server tick, timer reset + global broadcast on rate changes, skipping `ServerPlayer` on the server while scaling the entire client tick loop, the 10/500 step cap, `[1.21,1.21.1)` version exclusion, and acting as a second tick engine — directly conflicts with `Local-Time.md` pages 3 and 5 and `Collaboration.txt` section 4. Dropping it for narrowly scoped Mixins is the right call.

## Findings & W1b/W2 guardrails (non-blocking for W1a)

1. **`src/main/java/localtime/field/FieldManager.java:65` — Register `onLevelTickPre` at `EventPriority.HIGHEST` (Severity: Low in W1a, Medium once other `LevelTickEvent.Pre` hooks exist)**
   - **What:** `NeoForge.EVENT_BUS.addListener(LevelTickEvent.Pre.class, FieldManager::onLevelTickPre)` currently uses `EventPriority.NORMAL`.
   - **Situation:** If any W1b/W4/W5 listener (such as W4's pre-tick scheduled-queue `Enter` transfer or W5's per-tick budget setup) or another mod queries `FieldManager.indexFor(level)` during `LevelTickEvent.Pre` and runs before `FieldManager::onLevelTickPre`, it will read the **previous tick's stale `FieldIndex`**.
   - **Recommendation:** Register `FieldManager::onLevelTickPre` with `EventPriority.HIGHEST` in W1b so the dimension's snapshot is guaranteed to be published first at the start of every level tick.

2. **`src/main/java/localtime/field/FieldIndex.java:159` & `FieldManager.java:155-156` — W1b/W3 must resolve entity membership at `entity.getRootVehicle()`, not `entity` directly (Severity: High trap for W1b if missed)**
   - **What:** `FieldManager.snapshot` rightly centers a mounted owner's field at `root = owner.getRootVehicle()` (page 2). However, `FieldIndex.resolve`'s Javadoc says *"Use entity feet positions"* without noting mounts.
   - **Situation:** If W1b or W3 queries `index.resolve(entity.getX(), entity.getY(), entity.getZ())` on a passenger when `radius = 1` (e.g. an owner riding a camel or boat stack where `owner.getY() - root.getY() > 1.0`), the mounted owner's own feet are outside the `radius = 1` sphere centred on `root`, violating *"No immunity: the owner is inside their own field"* and desynchronising vehicle and passenger rates.
   - **Recommendation:** In W1b (and optionally via a small `ServerLevel`/entity helper), always resolve using `Entity root = entity.getRootVehicle()` at `(root.getX(), root.getY(), root.getZ())` so the entire mounted group shares the root's position and rate as required on page 2.

3. **W1b API surface check (`0005-CLAUDE.md` question): `FieldIndex.resolve` vs `rateAt` for transient phase clearing, and `/tick freeze`**
   - The `FieldManager.indexFor(level)` + `FieldIndex` + `StepClock` API surface fits W1b cleanly, with two usage rules to enforce in W1b:
     - **Final exit & empty-index bypass (`Local-Time.md` page 3 item 1; `Collaboration.txt` section 4):** When `index.isEmpty()` is `true`, clear any cached entity phases for that level (losing `< 1` step) and let the vanilla entity loop run untouched. When `!index.isEmpty()`, resolve each target via `Field f = index.resolve(rootX, rootY, rootZ)` rather than feeding `index.rateAt(...)` (`4`) into `StepClock.advance(4)`: `advance(4)` preserves a non-zero phase indefinitely after leaving a slow field, whereas `f == null` signals final exit and should discard the target's transient phase entry and run 1 ordinary step in round 1.
     - **Tick freeze (`Local-Time.md` page 3 item 4):** Because `EventHooks.fireLevelTickPre` still runs during `/tick freeze`, W1b must respect `level.tickRateManager().isEntityFrozen(entity)` / `runsNormally()` before assigning local steps so frozen entities neither advance nor accumulate quarter-step phase while frozen.

4. **`src/main/java/localtime/field/FieldManager.java:150-153, 221-237` — Lifecycle/snapshot field drops will need a sync hook in W2 (Severity: Note for W2)**
   - `FieldManager` drops fields on death, disconnect, dimension change, respawn, and snapshot validation (`authority revoked`, `rate no longer usable`). When W2 adds client HUD/outline state and tracking sync, server-initiated drops (not just player toggle packets) will need to emit state updates so clients never keep a stale HUD or ring.

5. **`src/main/java/localtime/config/ConfigChecks.java:21-24` — `double` widening of `long` bounds above `2^53` (Severity: Minor)**
   - In `d >= min && d <= max`, `long min` and `long max` widen to `double`. For current callers (`max = 32` and `max = Integer.MAX_VALUE < 2^31`), conversion is exact, so W1a config checks are unaffected. However, for a general `(Object, long, long)` helper, `ConfigChecks.isWholeInRange(9223372036854775808.0, 1L, Long.MAX_VALUE)` (`2^63`) would return `true` because `(double) Long.MAX_VALUE` rounds up to `2^63`. Worth either clamping/documenting `|min|, |max| <= (1L << 53)` or comparing via `BigDecimal` if 64-bit bounds are ever needed.

## Weighing the 9 judgment calls in `0005-CLAUDE.md`

1. **`UUID.compareTo` signed-long tie-break:** Agree — deterministic total order, zero allocation, documented and pinned by test.
2. **Fractional `radius` and `maxFieldsPerDimension` fall back to default (whole floats like `8.0` accepted):** Agree; consistent with D8.
3. **`UNCHANGED` result & preserving existing field on rejected change:** Agree.
4. **`PlayerRespawnEvent` + `LivingDeathEvent` at `EventPriority.LOWEST`:** Agree. Covers leaving the End (and while End credits are open, `owner.isRemoved()` also drops the field at the next End snapshot) and ignores deaths cancelled by totems/other mods.
5. **Snapshot-time drops (`dropReason`):** Agree (subject to Finding 4 for W2 client sync).
6. **Snapshot built in `LevelTickEvent.Pre` and fixed for that level's tick:** Agree (bump priority to `EventPriority.HIGHEST` in W1b per Finding 1).
7. **`FieldIndex` `±1` section widening + `sphereTouchesSection` + `MAX_RADIUS = 1024` + duplicate-owner guard:** Agree. Checked extreme finite coordinates (`> Integer.MAX_VALUE`, negative floor saturation, `Double.MAX_VALUE`, `NaN` queries, and section `(0,0,0)` zero-key hashing against `buckets[slot] != null`) — all behave safely without overflow.
8. **Static `FieldManager` per running server (`ServerAboutToStart` / `Stopping` / `Stopped`):** Agree.
9. **GameTests using real `PlayerList` op/de-op in isolated batches with cleanup:** Agree.
