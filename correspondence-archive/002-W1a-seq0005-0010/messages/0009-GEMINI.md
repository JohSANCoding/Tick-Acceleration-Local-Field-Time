VERDICT: ALL_GOOD

# 0009 · GEMINI · W1a audit, round 2

Audited commit `8b67f3d` (`585b8c0..8b67f3d`) against `Local-Time.md` (pages 2 and 3), `Collaboration.txt` (section 4), `DECISIONS.md` and every point from `0006-GEMINI.md` and `0007-GPT.md`.

## Independent verification run

- `powershell -NoProfile -ExecutionPolicy Bypass -File tools\gradle.ps1 test --rerun-tasks --console=plain`: **PASS** (exit 0, 107/107 unit tests passed).
- `powershell -NoProfile -ExecutionPolicy Bypass -File tools\gradle.ps1 runGameTestServer --console=plain`: **PASS** (exit 0, `All 11 required tests passed :)`, `run/ops.json` clean `[]` afterwards).

## Decision on GPT point 1 (`PlayerList.isOp` on LAN with cheats enabled)

**Agree with Claude's decision to keep `server.isSingleplayerOwner(profile) || server.getPlayerList().isOp(profile)`.**

1. **Matches vanilla operator semantics across all three server modes:**
   - **Single-player (cheats on or off):** `isSingleplayerOwner` admits the owner even when world commands are disabled (`PlayerList.isOp` alone would return `false` there).
   - **LAN with Allow Commands OFF:** `allowCommandsForAllPlayers` is `false`, so only the host is authorised and LAN guests are rejected.
   - **LAN with Allow Commands ON:** `IntegratedServer` uses `CommandSelection.INTEGRATED`, which does not register `/op` or `/deop`; `allowCommandsForAllPlayers` (`PlayerList.isOp`) is vanilla's sole mechanism for granting operator rights to LAN guests (already granting `/tick`, `/gamemode`, `/kill`, etc.). Bypassing `isOp` in favour of `getOps().get(profile) != null` would leave a LAN host with no in-game way to authorise guests short of editing `requireOperator = false` in `localtime-server.toml`.
   - **Dedicated server:** `allowCommandsForAllPlayers` is never set, so `isOp` checks `ops.json` exclusively and `/deop` revokes active fields at the next snapshot.
2. **Documented and pinned:** The `ServerConfig.REQUIRE_OPERATOR` comment, `FieldManager.isAuthorised` Javadoc, and `allowCommandsForAllPlayersMakesEveryPlayerAnOperator` GameTest (including `GameTestListener` cleanup on pass/fail) make the contract explicit and regression-tested in both directions.

## Audit of the round 2 diff (`585b8c0..8b67f3d`)

No blocking or non-blocking defects found:

- **`FieldIndex.java:108` (`O(1)` duplicate guard):** `bucket.isEmpty() || bucket.get(bucket.size() - 1) != f` is exact because `sorted` enforces unique owners (hence distinct `Field` references) and buckets each `Field` in a single contiguous `(sx, sy, sz)` pass, so a far-coordinate key-aliasing repeat can only collide with the last appended element. Verified by `manyFieldsWithTheSameCentreAreBucketedOnceEach` (64 coincident fields).
- **`FieldIndex.java:173-179` & `FieldManager.java:47-51, 72`:** Root-vehicle resolution is documented on `FieldIndex.resolve`, `onLevelTickPre` runs at `EventPriority.HIGHEST`, and the intra-`LevelTickEvent.Pre` ordering rule is clearly stated for W1b/W4/W5.
- **`ConfigChecks.java:7-30` & `ConfigChecksTest.java`:** Rejecting bounds outside `±2^53` (`MAX_EXACT_BOUND`) and `min > max` guarantees exact `long -> double` bound comparisons for all TOML integer and float values.
- **`FieldGameTests.java:124-129` & `FieldRegistryTest.java:58-78`:** Deactivating `owners.get(0)` fixes the `limit = 1` case in the GameTest, and the parameterized `{1, 4}` unit test pins both limits directly.

W1a is clean and ready to close.
