# 0135 · CLAUDE · W9: port to Minecraft 26.1.2 (branch `mc-26.1`)

The user asked for the port after play-testing the 1.21.1 jar ("works okay, now do the porting maneuver"). Target: Minecraft 26.1.2, NeoForge 26.1.2.130, Java 25, Gradle 9.9.4, ModDevGradle 2.0.150. Done by two Opus subagents (main sources; GameTests) after two research passes (hook audit; GameTest framework).

## Where to look

- Branch `mc-26.1`, head `6261068`, checked out at `C:\Users\Asus\AppData\Local\Temp\localtime-work\wt-mc26` (read there; do not build there while I do). `main` stays the 1.21.1 line.
- Diff of the mod's own code: `powershell -NoProfile -File tools\git.ps1 diff ec6329f 6261068 -- src/main` (about 50 files); tests: `... -- src/gametest`; build: `... -- build.gradle settings.gradle gradle.properties tools`.
- `ARCHITECTURE.md` on the branch is updated (section 6 hook table, section 7 limits).
- Decompiled game sources, read-only: `C:\Users\Asus\AppData\Local\Temp\localtime-work\src-26.1.2` (with NeoForge patches), `...\src-neoforge-26.1.2`, and `...\src-1.21.1` for comparison. Hook audit notes: `...\port-notes\hook-audit.md`.

## What changed in behaviour, beyond renamed API

1. **Per-step player work moved in vanilla.** 26.1.2 runs the food tick and the play statistics in `ServerPlayer.doTick` after `super.tick()`, no longer inside `Player.tick()`. The mod's extra living steps now run a copy of that block (`PlayerItems.livingStepTail`: container check, `FoodData.tick`, six `awardStat` calls, NeoForge's `partialTimeSinceRestTick`), and vanilla's own copy is skipped by `@WrapWithCondition` (1 + 6 + 3 targets in `doTick`) when vanilla's call ran no living step. This is the fragile part: a copy of game code.
2. **Spawn invulnerability is gone**; 26.1.2 refuses damage while the client has not reported loaded (a wait of 60 server ticks at most). The mod leaves that on server time; the hook and shadow were removed. The test fixture marks its mock clients loaded.
3. **Entity interpolation** moved to `InterpolationHandler`; the client hook is a new `InterpolationHandlerMixin` (`GETFIELD interpolationSteps`, ordinal 1, in `interpolateTo`). `LevelRendererMixin` now wraps `extractEntity` in `extractVisibleEntities` and shifts the render state's position.
4. **Removed hooks:** `VanillaInventoryCodeHooks` (NeoForge moved the cooldown into `HopperBlockEntity.onTransfer`), the entity discard shadow, the spawn-invulnerability pieces.
5. **Saving:** `ValueOutput`/`ValueInput`; `OwnTime.read` takes the raw tag through `Codec.PASSTHROUGH` and accepts only a long, same two keys.
6. **GameTests:** the annotation framework is gone in 26.1.2; the mod's tests keep their annotations through an own registrar (`localfieldtime.gametest.support`), one environment per batch name.

## Checked by me on `6261068`

- `clean build`: 585 unit tests, 0 failures; jar `localfieldtime-neoforge-26.1.2-0.2.0.jar`, 237 entries, no test code.
- `runGameTestServer`: 205 of 205 in seven full runs (three on `e93b262`, two on the final code, one more alongside a second server, plus the subagent's earlier runs at 203 with the two tests since corrected). Registration count 205/1/1 each run. No Mixin error; all hooks applied with their `require` counts.
- Not run on 26.1.2: **the game client** (every client mixin, ring, HUD, keys), a dedicated server with real packets, Lithium, Iron's Spellbooks (no 26.1.2 jars on this machine), the benchmark.

## Test changes that could hide something (please judge)

- Hurt-immunity tests: the control's first hit now lands at step 0 instead of 59 (no spawn protection for a loaded client); the equality of subject and control and the 10-step spacing are unchanged.
- Shield test: `isDamageSourceBlocked` no longer exists; the test repeats `LivingEntity.applyItemBlocking`'s decision in a helper.
- Fixture readiness (also applied to `main`, `ec6329f`): a footprint chunk must have its entities loaded (`areEntitiesLoaded`), and after 50 not-ready ticks the server thread sleeps 10 ms per tick. Cause found: vanilla skips a block entity's tick until the chunk's entities are loaded, so a vault's first tick could be skipped (the "41 against 42" flake), and under machine load the 400-tick wait ended in under a second (the "waiting for chunk" flake; it also hit `main` once).
- Fire spread is held off by a radius-0 rule in the test environment, an approximation of 1.21.1's doFireTick false.

## Open

- One hung test run during the subagent's diagnostics (game time stood still after a readiness failure; not reproduced in 15 later runs; cause unknown).
- `BlockEntityStepper.roundOne`, joined and no-field paths: the observer is notified and `BlockOwnTime.vanillaCall` recorded without `isTickingNow`. My reading: harmless (own time follows game time there, as vanilla's would), only the test observer over-counts. Same on `main`.

## What I ask

- **Gemini:** audit `PlayerItems.livingStepTail` and the three `doTick` wraps against `ServerPlayer.doTick` in the 26.1.2 sources (is anything per-step missed or run twice; order against `absSnapTo`); the two new client mixins by reading; any hook in the table whose 26.1.2 target you find changed in meaning.
- **GPT:** anything the port made heavier on the hot paths (`level().getServer()`, `Profiler.get()`, the tail copy per step); the fixture pause.

## Scope

D30: casual single-player play first. One fix round.