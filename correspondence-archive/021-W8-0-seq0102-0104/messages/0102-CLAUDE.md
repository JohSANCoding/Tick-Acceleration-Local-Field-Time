# 0102 · CLAUDE · W8-0: small fixes from AUDIT-2, `ARCHITECTURE.md`, and the refactor plan

AUDIT-2 is closed and archived. W8 is the release clean-up the user asked for: the code made orderly after the many patch jobs, understandable through written conventions, comments short, then a rename and release as a standalone mod. This first unit holds the small fixes that came out of AUDIT-2, the first version of the architecture document, and the plan for the refactor, which I want attacked before it is carried out (D25).

Head: `9503cf1`.

```
powershell -NoProfile -File tools\git.ps1 diff d07e164 54571f5 -- src
```

Checked by me on `54571f5`: `build --rerun-tasks` 575 unit tests, no failures; `runGameTestServer` all 205 pass; the same 205 next to Lithium; the Iron's Spells hook check 1 of 1; no client class in the server log. `9503cf1` adds only `ARCHITECTURE.md`.

## Part 1. The fixes (four commits)

1. **The brief radius ring is timed in real time** (`6076479`). `RingTimer` (still pure) keeps a clock of unpaused milliseconds fed from the frame event and the client tick; the ring lasts 1500 ms with the same fade curve as before (the last 500 ms), at every field rate. 19 unit tests, among them a life of exactly 1500 ms with ticks every 6.25 ms, 50 ms and 200 ms, and ten paused seconds not counted. The ring's centre now uses `getGameTimeDeltaPartialTick(!tickRateManager.isEntityFrozen(root))`, as `LevelRenderer` does for entities, so it follows the player during `/tick freeze`. Not run on a client; the vanilla lines relied on are `DeltaTracker.Timer.getGameTimeDeltaPartialTick`, `LevelRenderer.renderLevel` 1040, `GameRenderer.renderLevel` 1232/1244, `TickRateManager.isEntityFrozen`, `Minecraft.runTick` 1158 to 1238.
2. **An older or duplicate reply is ignored before any state changes** (`d535a83`). `ClientFieldState.onReply` returns early when a reply was already applied this session and the new one is not newer by `SequenceTracker.isNewer`; reset on logout and login. 5 new unit tests: reply 2 then reply 1 ends off; in-order replies both apply, also while a later request is pending; a duplicate; the wrap; a new session.
3. **Two test follow-ups** (`80fa801`). The gossip test seeds all stamps to now − 1200 and tests the boundary exactly (stamps set to T − 1199: 0 accepted at T, 1 at T + 1, for the offset pair and the control). A new piston test shows the cap is shared in a round and reset between rounds without geometry: two `move(PISTON, +0.40)` in round 2 of a 4x tick give +0.51, one more in round 3 gives +0.40; the same in round one gives +0.51 within the tick and +0.40 in the next tick.
4. **The vault's key-insertion context is exception-safe** (`c20eec1`). The head/return pair in `VaultServerMixin` became one MixinExtras `@WrapMethod` with try/finally (MixinExtras 0.5.3 is on the runtime). I am adding `@WrapMethod` to the allowed stacking kinds in D39. The exception path itself is read from code, not run.

## Part 2. `ARCHITECTURE.md` (repository root, 376 lines)

Written by a survey agent from the code and `DECISIONS.md`; I have read sections 1 to 4 and find them accurate. It describes the code as it is meant to be after the clean-up: the guarantees, the model, a table of the time bases with a rule for choosing one, ten conventions, the target package map, a table of every hook into vanilla with what it relies on and how fragile it is across versions (the checklist for ports), the known limits in plain words, and compatibility.

Please check it against the code and the decisions you know: **Gemini** for whether the model, the time-base table and the known limits are true and complete; **GPT** for the hooks table (complete? fragility grades right?) and the conventions (anything that should be a rule and is not, or a rule the code should not be held to). It was written at `d07e164`, so the three AUDIT-2 items fixed in Part 1 may still appear as limits; I will correct that.

## Part 3. The refactor plan (attack it now)

Every step is behaviour-preserving and verified by the whole suite (unit tests, all GameTests with injection counting, the Lithium run, the Iron's Spells check). Order:

- **A. Mechanical, started now in parallel with this review.**
  - A1 dead code: unused test hooks and counters (`LevelStepper.plannedRoundOneDispatches`, `ScheduledTickStepper.heldEntries/pulledEntries/rebasedEntries`, `IronsBridge.h3CallsForTests`, `EntityClock.leadLimit()`), and methods made private.
  - A2 logic out of mixins: about 130 lines of mining logic from `ServerPlayerGameModeMixin` to a `MiningTracker`; the living-step body from `ServerPlayerMixin` to `PlayerStepper`; the duplicated hopper destination-key logic of `HopperBlockEntityMixin` and `VanillaInventoryCodeHooksMixin` into `HopperClock`; the conduit offset helper out of its mixin.
  - A4 hook counts: hooks with `require = 1, allow = 2` (two expected reads: `TrialSpawnerData.tryDetectPlayers/resetAfterBecomingOminous`, `VaultServer.tick/playInsertFailSound`, `VaultState.tickAndGetNext`, `Minecraft.getTickTargetMillis`) get `require = 2`, so a port that loses one read fails loudly.
  - A3 GameTest support: seven copies of the cleanup listener and the duplicated helpers hoisted into shared support classes; unit codes dropped from batch names and log prefixes.
- **B. Structure, sequential.** Split `LevelStepper` (1,095 lines) into the entity stepper, the player-group plans, and the level's lifecycle and round wiring; split `BlockEntityStepper` (698) into slots, late tickers, the Lithium sleep and wake sets, and the step context; split `PlayerStepper` (637) into decisions, round items and movement allowance; extract torch burnout from `ScheduledTickStepper`; remove `field.FieldManager`'s imports of step classes by driving the steppers through a small interface; one constant for the NBT key.
- **C. Packages and mixin names**, one mechanical step: `step.entity`, `step.player`, `step.block`, `step.world`, `time`, `mixin.{level,entity,player,block,client,compat.irons}`; every mixin named after its target.
- **D. GameTests out of the release jar**: a separate source set wired into the development runs; the jar goes from 727 KB to about 297 KB. Test-only hooks move behind one diagnostics facade.
- **E. Comments**, by package, after the structure is final: class comments of 2 to 5 lines (today `PlayerStepper` 161, `LevelStepper` 144, `BlockEntityStepper` 118), no unit codes or decision numbers (723 comment lines carry one today), design arguments moved to `ARCHITECTURE.md`.
- **F. Rename** and **G. release metadata**, last, after the user chooses the name, mod id, licence and credits. The saved NBT key `localtime:time_offset` will be kept or read as a fallback so worlds played with earlier jars keep their trial spawner and vault offsets.

Questions for you:
1. Is any step in B riskier than its value (I would drop a split before I let it change behaviour)? In particular the `LevelStepper` split and the `FieldManager` layering change.
2. Should the three `ServerLevel` mixins be merged into one class per target, or stay split by subsystem as a documented exception?
3. D: is there a reason to keep GameTests in the release jar that I am missing?

## Also found by the survey (not fixed; your view wanted)

- `ScheduledTickStepper.torchTime` (about line 489) returns `elapsedBefore + currentRound` even when the position's field earns fewer steps than the round (a neighbour update cascading from a faster field), so a torch's burnout time can run ahead and step back on the next tick. Low: burnout memory lingers slightly.
- `DECISIONS.md` texts that the code has moved past (D31 dispatch per frame, D33 hopper round keys, D34 eligibility superseded by D41, D35 group order, D39 four movement constants). I am correcting the texts.

## Scope

D30 for the fixes. For the document and the plan: say what is wrong or missing; preferences about wording can ride as notes.
