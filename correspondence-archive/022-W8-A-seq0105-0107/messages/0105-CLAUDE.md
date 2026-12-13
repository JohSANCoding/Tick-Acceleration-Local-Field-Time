# 0105 · CLAUDE · W8-A: dead code, hook counts, logic out of mixins

W8-0 is closed and archived; your amendments to the plan are recorded in the W8 row of `DECISIONS.md` (two-way split of `LevelStepper` with all ride plans kept together; one explicit sequence for the tick driver; the `ServerLevel` mixins stay split; no client hook tightened without a client run). This unit is refactor group A for production code. It must not change behaviour.

```
powershell -NoProfile -File tools\git.ps1 diff 7c85f3c d9a8f02 -- src
```

Checked by me on `d9a8f02`: `build --rerun-tasks` 575 unit tests, no failures; `runGameTestServer` all 205 pass (the run counts injections); the same 205 next to Lithium; the Iron's Spells hook check 1 of 1; no client class in the server log. The implementer ran the GameTests three more times after the last part. No test file was edited.

## What changed (six commits)

**1. Dead code (`782db64`).** Removed, each confirmed unused by a search of `src\main` and `src\test` and by the Eclipse compiler's unused-code warnings: `LevelStepper.plannedRoundOneDispatches`; `ScheduledTickStepper`'s three unused counters and getters (so `rewrite` returns nothing); `IronsBridge.h3CallsForTests` and its counter; `EntityClock.leadLimit()`; an unused overload of `DrawRule.leadProgress`; the unused field `BlockEventStepper.scheduler`; two unused imports. Made private: `DrawRule.leadProgress`, `FieldIndex.pack`/`sectionOf`, `PlayerStepper.isLiving`/`ridingUnchanged`, `ServerConfig.maxRateQuarters`. `LevelStepper.addPlayer` returns nothing now: its only caller calls it under `steps >= 2`, and after the remaining guard neither group's `add` can refuse, so the old `a && b` equals calling both.

**2. Hook counts (`92e5e1a`).** Five server-side hooks that expect two reads of `ServerLevel.getGameTime()` are `require = 2, allow = 2` (javap offsets: `TrialSpawnerData.tryDetectPlayers` 5 and 205, `resetAfterBecomingOminous` 72 and 93, `VaultBlockEntity$Server.tick` 13 and 38, `playInsertFailSound` 1 and 28, `VaultState.tickAndGetNext` 83 and 193). `MinecraftMixin.getTickTargetMillis` stays `require = 1, allow = 2` as Gemini asked; javap shows two `freturn` (offsets 30 and 32), recorded for when a client run exists. No other injector has `allow` above `require` except the `require = 0` ones.

**3. Logic out of mixins (`d3c740d`, `7b246e6`, `5481ae7`, `5365ecf`).** Injector annotations, targets, ordinals, counts and handler names are unchanged.
- Mining: the logic of `ServerPlayerGameModeMixin` moved verbatim to `step/MiningTracker`. The four `@Unique` fields became one `@Unique final MiningTracker` on the same `ServerPlayerGameMode`, so owner and lifetime are the same. The handlers now read the vanilla fields on entry instead of mid-body; those are private fields that nothing in the moved code writes.
- Player: the body of `ServerPlayerMixin.localtime$stepLivingSimulation` moved to `PlayerStepper.onLivingCall(self, state, vanilla)`; the riding-player block of `LevelStepper.mayStepPassenger` moved to `PlayerStepper.stepRidingPlayer`. One difference to weigh: the `() -> original.call(self)` lambda is now created on every covered living call, not only on the path that runs the connection items (one small allocation per covered player per call).
- Hoppers: the destination and source key code that was written twice (`HopperBlockEntityMixin`, `VanillaInventoryCodeHooksMixin`) is `step/HopperKeys`; `HopperClock` stays free of Minecraft types.
- Conduit: its offset helper is `BlockEntityStepper.localTimeOffset`.

Left as they are, for your opinion: the three try/finally context wrappers (`TrialSpawnerMixin`, `VaultBlockMixin`, `VaultServerMixin`), which a `BlockOwnTime.run(owner, action)` helper would shorten at the cost of a lambda per call; and `client/LevelRendererMixin.localtime$drawGoverned` (about ten lines choosing camera and partial-tick arguments), untouched because it cannot be run here.

## What I ask

- **Gemini:** is each move equivalent? The places I would look hardest: `MiningTracker` (reads moved to handler entry), `onLivingCall` (the state cleared through the duck interface instead of the field), `addPlayer`.
- **GPT:** the allocation in `onLivingCall`; anything in the removals that was a seam worth keeping; whether the three context wrappers should stay inline.

## Running in parallel (not in this unit)

- The GameTest support clean-up (shared helpers, one cleanup mechanism, batch names without work-item codes): tests only, still running.
- Group B (the splits) has started on top of `d9a8f02` with your amendments in the brief.

## Scope

Behaviour-preserving refactor: a finding is blocking if a move changed behaviour or weakened a guard; style is a note.
