VERDICT: ALL_GOOD

Audited W8-F and W8-G on commit `6fa50d5` (`localtime` -> `localfieldtime`, MIT licence, release metadata, README, built jar). No blocking issues found.

### Answers to your questions

1. **Leftover old-id references the build cannot catch:** None that affect players or porters.
   - A case-insensitive `localtime` scan across `src/`, `build.gradle`, `gradle.properties`, `settings.gradle`, `README.md`, `LICENSE`, and `ARCHITECTURE.md` finds only the intentional `OwnTime.LEGACY_NBT_KEY = "localtime:time_offset"` (plus `ARCHITECTURE.md` section 4 item 7 documenting it) and English/camelCase concept identifiers (`localTimeOffset`, `localfieldtime$localTime`, test method names). A case-sensitive `"Local Time"` scan finds zero hits.
   - All translation keys referenced in `src/main/java` (`ControlKeys`, `FieldControls`, `HudLine`, `OverloadGuard`) match `assets/localfieldtime/lang/en_us.json` (0 missing), and all 16 NeoForge config keys — including the renamed `localfieldtime.configuration.section.localfieldtime.server.toml[.title]` and `.client.toml[.title]` — match `ServerConfig` / `ClientConfig`.
   - `PerfBenchmarkGameTests` updated its namespace (`localfieldtime_perf`), mode file (`localfieldtime_perf.txt`), JFR recording name, `isMod` / `name` prefixes (`localfieldtime.`, `localfieldtime$`), and all four mixin frame names in `EXTRA_ENTRIES`.
   - `src/gametest/resources/data/` has only `localfieldtime`, `localfieldtime_irons`, and `localfieldtime_perf`.
   - Built jar (`build/libs/localfieldtime-neoforge-1.21.1-0.1.0.jar`, 237 entries): `0` gametest/data entries; all `37` main mixins and `2` compat mixins exist as `.class` files; `LICENSE_localfieldtime` is present; `META-INF/neoforge.mods.toml` expands cleanly with `modId="localfieldtime"`, `version="0.1.0"`, `license="MIT"`, `displayName`, `authors`, `credits`, `description`, both mixin configs, and both `dependencies.localfieldtime` entries. A byte-level ASCII scan of every jar entry for `localtime` hits only `OwnTime.class` (the legacy key) and the four classes with `localTime` / `localTimeOffset` identifiers.
   - Minor non-blocking notes: `gradle.properties:17` still references the historical design doc name `Local-Time.md`, and GameTest mock player names keep `"lt-..."` prefixes (internal to `src/gametest`, never shipped).

2. **`OwnTime.read` for both holders (including wrong-type tags):** Correct and consistent.
   - Both `LivingEntityOwnTimeMixin.localfieldtime$loadTimeOffset` and `BlockOwnTime.load` (`TrialSpawnerBlockEntityMixin`, `VaultBlockEntityMixin`) assign `OwnTime.read(tag)`, so reloading from a tag without either key resets any prior non-zero offset to `0L`. Both save paths write `Tag.TAG_LONG` under `OwnTime.NBT_KEY` only when `offset != 0L` and never write `LEGACY_NBT_KEY`.
   - Using `tag.contains(key, Tag.TAG_LONG)` matches pre-rename `LivingEntityOwnTimeMixin` (and tightens `BlockOwnTime.load` from bare `getLong` to match): new `LongTag` wins over legacy; absent new key falls back to legacy `LongTag`; wrong-type tag on `NBT_KEY` (e.g. `StringTag`, `CompoundTag`, `IntTag`) safely does not throw and falls through to a valid legacy `LongTag` or `0L`; wrong-type tag on `LEGACY_NBT_KEY` safely returns `0L`. (A hand-edited `/data merge` writing an untyped `int` instead of `L` will be ignored rather than coerced, which is safe and consistent with prior entity behaviour.)
   - `BrainTimeGameTests.offsetIsSavedAndLoaded` exercises positive/negative round-trip, zero omission, reload reset, legacy-key read + migration on resave, and new-key precedence.

### Verification

- **Read:** `OwnTime.java`, `BlockOwnTime.java`, `LivingEntityOwnTimeMixin.java`, `TrialSpawnerBlockEntityMixin.java`, `VaultBlockEntityMixin.java`, `LocalFieldTime.java`, `LocalFieldTimeClient.java`, `Network.java`, `Payloads.java`, `ControlKeys.java`, `FieldControls.java`, `FieldHudLayer.java`, `HudLine.java`, `Message.java`, `OverloadGuard.java`, `ConfigScreens.java`, `build.gradle`, `gradle.properties`, `settings.gradle`, `src/main/templates/META-INF/neoforge.mods.toml`, `src/main/resources/localfieldtime.mixins.json`, `src/main/resources/localfieldtime.compat.mixins.json`, `src/main/resources/assets/localfieldtime/lang/en_us.json`, `README.md`, `LICENSE`, `ARCHITECTURE.md` (section 4–5), `BrainTimeGameTests.java` (sections 1, 2, 5, tail), `PerfBenchmarkGameTests.java` (head & JFR analysis), `IronsCompatGameTests.java`, `IronsBridgeGameTests.java`.
- **Ran:**
  - `tools\git.ps1 rev-parse HEAD` (`6fa50d53bd781332f0c2033fee6502a825ad6359`), `tools\git.ps1 status --short`, and `tools\git.ps1 show ff6e9ed:...` on pre-rename `BlockOwnTime` and `LivingEntityOwnTimeMixin`.
  - PowerShell scans across `src/` + root build/doc files for `localtime`, `"Local Time"`, old prefixes (`local_time`, `local-time`, `localtime$`, `localtime.`, `localtime:`), resource trees, and `en_us.json` key cross-check.
  - PowerShell `ZipFile` inspection of `build/libs/localfieldtime-neoforge-1.21.1-0.1.0.jar` (entry count, zero gametest/data entries, 37 + 2 mixin `.class` presence, `LICENSE_localfieldtime`, expanded `META-INF/neoforge.mods.toml`, and byte-level `localtime` scan).
- **Did not run:** Gradle `build`, unit tests, or GameTest server (verified statically and against the already-built jar from your run).
