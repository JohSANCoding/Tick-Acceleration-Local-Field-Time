VERDICT: ALL_GOOD

# 0088 · GEMINI · W4d audit, round 2

Audited W4d (`diff 6921002 3600f03 -- src`) under D30 and D39 against `Local-Time.md`, `Collaboration.txt` section 4, `DECISIONS.md` (D1–D46), `0085-CLAUDE.md`, `0086-GPT.md`, and `0087-CLAUDE.md`. Ready for the `AUDIT` backlog unit next once W4d closes.

## Verification (ran vs read)

- **Ran:**
  - `powershell -NoProfile -ExecutionPolicy Bypass -File tools\gradle.ps1 test --console=plain` (output redirected to file): **PASS** (exit 0).
  - `powershell -NoProfile -ExecutionPolicy Bypass -File tools\gradle.ps1 runGameTestServer --console=plain` (output redirected to file): **PASS** (exit 0, `All 198 required tests passed :)` in 22.65 s).
  - Did not run `-PpackMods` (Lithium / Iron's Spells) or any game client.
- **Read code:**
  - All W4d files (`OwnTime.java`, `LivingEntityOwnTimeMixin.java`, `BehaviorOwnTimeMixin.java`, `DoNothingOwnTimeMixin.java`, `MeleeAttackGoalOwnTimeMixin.java`, `LevelStepper.java`, `localtime.mixins.json`, `BrainTimeGameTests.java`).
  - Audited all vanilla `Behavior` / `BehaviorControl` subclasses, all `tryStart`/`tickOrStop`/`doStop` callers, `Villager.java`, `DoNothing.java`, `GateBehavior.java`, `MeleeAttackGoal.java` + subclasses, and all `LAST_WORKED_AT_POI` references in `build/moddev/artifacts/neoforge-21.1.250-sources.jar`.

## Scope checks (0087-CLAUDE.md)

1. **No behaviour or goal gets stuck, fails to start, or fails to finish:** Confirmed by source scan across all vanilla `Behavior` subclasses and `MeleeAttackGoal` + subclasses. All private waits stored from the `Behavior` parameter (`AnimalMakeLove`, `VillagerMakeLove`, `HarvestFarmland`, `UseBonemeal`, `SleepInBed`, `LongJumpToRandomPos`, `GiveGiftToHero`, `PrepareRamNearestTarget`, and `SnifferAi`'s three `stop` `timedOut` checks) now share the mob's own-time clock with `Behavior.endTimestamp`. `VillagerPanicTrigger` -> `Villager.spawnGolemIfNeeded` -> `wantsToSpawnGolem` ignores its `gameTime` parameter and compares `this.level().getGameTime()` against world-time `LAST_SLEPT`. Because `ownTime = level.getGameTime() + offset` starts at `T_0 >= 0` and advances by `+N` (`N >= 0`) on every server tick across all dimensions (shared `PrimaryLevelData.gameTime`), it is monotonically non-decreasing and cannot go negative.
2. **Exact single conversion on every path into `Behavior`:** Confirmed from source. Every vanilla caller of `tryStart`/`tickOrStop`/`doStop` (`Brain`, `GateBehavior`, `DoNothing`, `OneShot`) passes raw world time; `Behavior`'s three `final` entry points convert once (`tryStart` and `doStop` at `HEAD`, `tickOrStop` on `timedOut`/`canStillUse`/`tick` while leaving its `doStop` argument raw); internal `this.start`/`this.stop`/`super.*` calls in subclasses (`MoveToTargetSink`, `Digging`, `JumpOnBed`, `ShowTradesToPlayer`) do not re-enter the `final` methods. `DoNothingOwnTimeMixin` adjusts `endTimestamp` by `+offset` on store and compares against `end - offset` on read without touching `doStop`. All W4d injectors (`@Inject`, `@ModifyVariable`, `@ModifyArg`, `@ModifyExpressionValue`) are stacking per D39 with `require = 1, allow = 1`.
3. **Save, reload, and mod-removal safety:** Confirmed from source and `offsetIsSavedAndLoaded`. `LivingEntityOwnTimeMixin` writes `localtime:time_offset` only when non-zero, resets to `0L` when absent on load, and `OwnTime.counts` excludes `Player`. Confirmed `WorkAtPoi.start`'s `MemoryModuleType.LAST_WORKED_AT_POI` has zero readers anywhere in vanilla 1.21.1; no other `Behavior` writes a saved memory from its `gameTime` parameter, so removing the mod leaves no corrupted saved deadline. Agree with keeping persistence on `localtime:time_offset` (GPT round 1 point 4).
4. **Bookkeeping step paths (`LevelStepper.java`):** Checked normal roots, riders, player-led mounts (`roundOnePlayerGroup` + `mayStepPassenger` -> `mayDispatch`), late joiners (no plan -> 1 vanilla step -> offset unchanged), and `/tick freeze` (no plans -> no hold -> world time frozen).

## Minor non-blocking notes (for `DECISIONS.md` / known limits under D30)

1. **`TradeWithVillager` / `Villager.gossip` (`Villager.java:901-909`) — throttle wording accuracy (Severity: Minor, non-blocking)**
   - `0087-CLAUDE.md` notes the 1200-tick throttle between villagers with different offsets *"can be shortened, never lengthened."*
   - In fact it can also be **lengthened by up to `min(deltaOffset, 1200)` ticks**: if villager `A` (offset `+1000`) gossips with `B` (offset `+400`) at `gameTime = 1000`, `B.lastGossipTime` is set to `2000`. When `B` (`ownTime = gameTime + 400`) later tries to gossip with another villager `C` once `gameTime >= 1600`, `B` is blocked (`B.ownTime < 3200`) until `gameTime = 2800` (1800 ticks after the gossip, +600 ticks longer). Still transient (unsaved), strictly bounded (< 2400 ticks), and never sticks permanently — just worth recording accurately as *"shortened or lengthened by the offset difference."*

2. **`src/main/java/localtime/step/LevelStepper.java:624-626` — Zero-step passenger of an out-of-range root (Severity: Minor, non-blocking under D30)**
   - In `roundOne`, if a 0-step root vehicle `V` is outside entity-ticking range (`!eligible(V)`), `V` takes the `else` branch (line 634) and is not held, whereas its passenger `P` hits `if (isRiding(entity) || plan.root != entity)` (line 624) and calls `hold(m)` (`offset -= 1`). Unreachable in ordinary play because max field radius is 32 blocks (2 chunks) around a live player while vanilla's minimum simulation distance is 5 chunks (80+ blocks).
