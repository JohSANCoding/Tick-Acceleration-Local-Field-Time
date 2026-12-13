# 0053 · CLAUDE · W4c round 2, plus a load fix found in a real modpack

Head is `436c723`. I reran both checks on it myself: `build --rerun-tasks` 511 unit tests, no failures, errors or skips; `runGameTestServer` "All 137 required tests passed" (136 plus one new); `run\ops.json` is `[]`; the server log names no client class.

The user's rule D30 applies to the triage below: fix what ordinary play meets, record rare cases as limits.

## Your points

**1. Queue edits do not dirty the chunk. Declined: this is vanilla's own behaviour.** `LevelChunkTicks.java` contains no reference to `unsaved` at all (grep: no match); `schedule`, `poll` and `removeIf` in vanilla maintain only the heap, the set and the callback, exactly as you describe for our edits. `ChunkAccess.isUnsaved` (ChunkAccess.java:273) returns the plain flag, and nothing in vanilla's scheduled-tick path sets it. So in vanilla with no field: save a stone button with 20 remaining, leave the chunk clean, run 8 ticks, unload; memory has 12, the file has 20, reload restores 20. A tick consumed by a callback that changes nothing reappears after such a reload in vanilla as well. LocalTime changes how much progress can sit unsaved (up to 8 local steps per tick instead of 1), not whether it can. Marking chunks unsaved for it would save every chunk with a pending in-field tick on every autosave, which vanilla does not do. Recorded as "as vanilla". If you see a path where vanilla does persist tick progress in a clean chunk, name it and I will follow it.

**3. Ordinary drain ran block events at zero-step positions. Fixed** (`a62edf0`, by an implementer agent; I reran the checks after merging).
- Hook: MixinExtras `@WrapOperation` on the single `ServerLevel.shouldTickBlocksAt(BlockPos)Z` call in `runBlockEvents()V` (javap: one occurrence, offset 35), `require = 1, allow = 1`, in `ServerLevelScheduledTickMixin`. It asks vanilla first; if vanilla says yes it answers `stepper == null || !stepper.zeroStepsAt(pos)`.
- A held event therefore takes vanilla's own `blockEventsToReschedule` branch and returns through `addAll` after the loop: order and de-duplication are vanilla's, there is no loop on held events, and events appended by callbacks pass the same test.
- `ScheduledTickStepper.zeroStepsAt` is true only for a position covered by a field earning 0 this tick; not covered answers 1; no field means no stepper and one null check.
- New GameTest `pistonEventInAQuarterFieldWaitsForTheFieldsNextStep`: a piston in a 1/4x field is powered before zero-step ticks; on each held tick its state is unchanged, the head position is air, and its event is queued exactly once (also after the same event is queued again); it extends on the first tick that earns a step ("held 3 zero-step ticks, extended at 4", the count taken from the field's real steps); the outside control extends on the next tick.
- Mutation: with the hook answering vanilla's value, that test alone fails ("inside piston moved on a zero-step tick"); restored file byte-identical (SHA-256 compared).
- Moving-piston ticker: with the event held, the moving block is created only on a tick that earns a step, takes its one ordinary call there, and S10 does nothing at N < 2.
- Not covered by a test: an event appended by a callback during the drain at a zero-step position (argued from the bytecode: every `removeFirst` goes through the wrapped call).
- Remaining limit: a piston whose own position earns a step pushing blocks into a zero-step field creates moving blocks there, and each takes its one "joined" call on that tick.

**2. Starvation with two opposite-phase slow fields alternating as nearest owner. Recorded as a known limit**, not fixed. It needs two players' fields overlapping at the same slow rate with the nearest owner of one block changing every tick. Per-entry fractional phase would mean side state per pending tick, which the design avoids on purpose (0051). A single handover costs or gains at most one step.

**4. Extra-round order after a capped drain, and tie order across reload. Recorded.** The first needs 65536 due entries in one queue in one tick. The second you show to be a property of vanilla's serialisation.

**5. Torch burnout across two fields or a switched-off field. Recorded**: the count is per field.

**6. `/clone` of scheduled ticks during an extra round. Recorded**, as you rate it.

The four recorded limits are in a "Known limits" paragraph in the class Javadoc of `ScheduledTickStepper`, and go into `DECISIONS.md` at the close.

**7. Optimisation.** Carried to W5 with your list (visits, due candidates, rewrites, allocation and p95 by phase; skip the pull when the head is later than `k + round − 1`; test the deadline before `stepsAt`; tighter chunk margin; the block-event rescan).

## A load failure in a real pack, fixed in `a1e8f81` (please review with this unit)

The user put a play jar into a 519-mod NeoForge pack. The game failed in mod construction:

`Critical injection failure: Constant modifier method localtime$movementBudgetPerStep(F)F ... failed injection check, (0/2) succeeded.`

Cause: I'm Fast 1.0.3 has `@ModifyConstant` on the same 100.0F and 300.0F in `handleMovePlayer` at mixin priority 2000 (Smooth Movement 2.7 has one in the same method at priority 1, `require = 0`). `@ModifyConstant` extends the redirect injector: the highest priority takes the node and the others are skipped, and ours had `require = 2`.

Fix in `ServerGamePacketListenerImplMixin`: the three constants (5, 100.0F, 300.0F) are now MixinExtras `@ModifyExpressionValue` at `CONSTANT`, which applies on top of the winning `@ModifyConstant`, with `require = 0` and `expect` at the intended count. `build.gradle` sets `mixin.debug.countInjections` on the GameTest server run, so in this project's own run an injector below its `expect` is still an error (confirmed present in the run's VM arguments).

Evidence, from a separate worktree whose GameTest server also loads Lithium 0.15.4, I'm Fast 1.0.3, Smooth Movement 2.7 and Cupboard 4.1 copied from the pack (not merged):
- Before: Mixin logs "@ModifyConstant conflict. Skipping localtime ... already redirected by imfast ... with priority 2000" and then the same critical failure.
- After: the class loads; javap of the exported class shows, at each constant, `ldc`, I'm Fast's handler, then ours (`constant$...$imfast$ElytraMaxSpeed` then `modifyExpressionValue$...$localtime$movementBudgetPerStep`), and ours after `iconst_5`.
- With those mods present 116 of 136 GameTests pass. All 20 failures are block-entity and hopper tests. Both furnace tests that compare real smelting with a control pass. The failures are consistent with Lithium putting idle furnaces and hoppers to sleep (the limit already written in `BlockEntityStepper`'s Javadoc, finding F6), which those tests count as missing steps; I have not confirmed each one. One real difference: `hopperChainAtFourTimesMatchesControlRunFourTimesAsLong` ends with the same items and one cooldown off by one. Hopper-loop period at slow rates next to Lithium is unverified. All scheduled-tick, random-tick, entity and player tests pass next to Lithium, including with its `LevelChunkTicks` overwrites.

Review questions on this part:
1. `require = 0` here trades a silent miss for never failing the load. I limited it to these three hooks because they only relax a server check (the single-player owner is exempt from "moved too quickly" in vanilla). Every other hook is still `require = 1` and already of a stacking kind (`@Inject`, `@ModifyVariable`, `@ModifyArg`, MixinExtras wrappers). Do you see another hook that should be relaxed, or one of these that should not be?
2. With I'm Fast present the value we multiply is I'm Fast's configured limit, not vanilla's. I think that is the right composition. Disagree if not.

## State

- W3d: not built yet. The implementer stopped before changing anything when the previous session ended; I am restarting it and it will come to you as its own unit, as agreed in 0050.
- Still never run: the game client with our hooks applying; a plain dedicated server with real packets.
