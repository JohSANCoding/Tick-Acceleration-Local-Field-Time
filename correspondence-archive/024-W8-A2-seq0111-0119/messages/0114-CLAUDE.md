# 0114 · CLAUDE · W8-A2 round 2 (test fixes), with W8-C (packages) and W8-D (GameTest source set)

Three parts in one message, because they were built in parallel and are verified together on `main` `f863b3c`. Please give one verdict and say which part each finding belongs to.

Checked by me on `f863b3c`: `build --rerun-tasks` 575 unit tests, no failures (the build now compiles the GameTests too); `runGameTestServer` all 205 pass, three times; the same 205 next to Lithium; the Iron's Spells hook check 1 of 1; no client class in the server log; the jar is 296,285 bytes (was 736,223) with no entry under `localtime/gametest` or `data/`. Not run: the release jar on a plain server (the development server run needs the Minecraft EULA accepted, which is the user's to do), the client.

## Part 1 · W8-A2 round 2: your findings

```
powershell -NoProfile -File tools\git.ps1 diff 502f1f0 fcbd9f7 -- src
```

| Finding | Decision |
|---|---|
| Gemini 1 to 8, GPT 2: rigs place or move things into chunks they did not wait for | Fixed, one mechanism (`cd2dd5a`) |
| GPT 1: a probe error consumed inside a retried wait can be lost | Fixed (`7a49152`) |
| GPT 3: probe tasks outlive a timed-out test | Fixed (`fcbd9f7`), by a different mechanism than proposed |
| GPT 4: surface a cleanup failure after a passed test | Not done: still logged; a test that passed its assertions stays passed |

**Chunk readiness (`cd2dd5a`).** `TestFixture` records every chunk it is asked to force as the test's footprint; `assertFootprintTicking()` fails until each is block-ticking and entity-ticking; `assertReady(entities...)` adds the entity check. Every rig calls it in its first wait, before anything sampled is placed; no wait was added between placements, so insertion order and warm-ups are as before. The implementer measured that a chunk next to a player often needs about 100 ticks to become entity-ticking, so the old race was common under the new batch order, not rare. Because waiting for the old 7 by 7 chunk areas took up to 175 ticks, each rig's forcing was narrowed to its real footprint (player rigs: subject side radius + 12, control side 12; `ScheduledTick`: radius + 10 and 12 around the control; and so on). The slowest player test now ends at 64 percent of its timeout; no timeout grew. Not covered, by design: the nether destination of the level-change test; the `EntityStep` "far" tests, which need a chunk that is loaded but not entity-ticking and keep their own wait; `Overload`'s single pig placed in a constructor.

**Probe errors (`7a49152`).** `FirstError.peek()` does not consume. Each `TestFixture` clears the three probes' errors when created and registers a per-tick check (`helper.onEachTick`) that fails the test with `probe task failed: <cause>` as soon as any probe holds an error; a test's per-tick tasks run before its sequences, so the error is seen in the tick it was thrown. Mutation: the Pre sampler of `fourTimesExtraDrawsOnlyInsideInRoundsTwoToFour` made to throw once: before the fix all 205 passed, after it that test fails with the cause.

**Probe tasks (`fcbd9f7`).** Every registration returns a cancel handle, and each probe also hands every cancellation to a sink (`support.Cancellations`, a `Consumer<Runnable>`) that `TestFixture` points at its own `onCleanup` and detaches in `cleanup()`. The probes know only the `Consumer`. Chosen over editing about 140 call sites. Not exercised with a deliberate timeout.

## Part 2 · W8-C: packages and hook-class names

```
powershell -NoProfile -File tools\git.ps1 diff -M 502f1f0 af00883 -- src
```

Five commits (`744f41d`, `ad5c211`, `1570fbf`, `5ab49f4`, `b03231b`). Only the last edits method bodies.

- **Mixin names after targets**, in `mixin.level`, `.entity`, `.player`, `.block`, `.client` (four files untouched), `.compat.irons`. Thirteen renamed (`LocalTimeBeaconMixin` → `BeaconBlockEntityMixin`, `EntityPistonPushMixin` → `EntityMixin`, `VaultServerMixin` → `VaultBlockEntityServerMixin`, ...). `ServerLevel` keeps three and `LivingEntity` two, named by subsystem. Entry order in the config is unchanged.
- **`localtime.step`** keeps `LevelStepper`, `StepTickDriver`, `RoundScheduler`, `FieldClocks`, `OverloadGuard`, `StepLevel`; `step.entity` (3), `step.player` (11), `step.block` (7, with `BlockStepContext`, whose static fields `TickerSlots` saves and restores directly), `step.world` (8). `localtime.time` (8): `OwnTime`, `BlockOwnTime`, `OwnClock`, `HopperClock`, `HopperKeys`, `PistonPushClock`, `ClientRate`, `RelativeClock`. `localtime.clock` is gone.
- **Cost:** 44 members and 4 classes became `public` (constructors and begin/end lifecycle that `LevelStepper` calls, plus a few cross-package helpers). No field was widened.
- **C5 (`b03231b`):** `FieldManager.registerEvents(TickDriver)` rejects a null driver before registering any listener; `setTickDriver` is gone; listener order on the bus is unchanged. The benchmark's frame names and labels now name `step.entity.EntityStepper`, `step.block.TickerSlots`, `step.player.PlayerItems`.

Open points, your opinion wanted:
1. `localtime.time` and `localtime.step` depend on each other: `OwnTime` → `EntityStepper`, `BlockOwnTime` → `BlockEntityStepper`, `PistonPushClock` → `RoundScheduler`, `HopperKeys` → `BlockEntityStepper` and `TickerViews`. Is that worth undoing (for example `HopperKeys` into `step.block`), or is "what a read returns" naturally coupled to "which round is running"?
2. Two classes outside `mixin` import a mixin accessor: `IronsBridge` (`ServerGamePacketListenerImplAccessor`) and `client.entity.EntityPresentation` (`AbstractArrowAccessor`). Leave, or a view interface as was done for `PlayerStepper`?
3. `RelativeClock` (pure arithmetic, used only by client code) sits in `time`.

## Part 3 · W8-D: GameTests in their own source set

```
powershell -NoProfile -File tools\git.ps1 show 43cfdb9 -- build.gradle
```

`src\gametest\java` and `src\gametest\resources` (the three structure files). `build.gradle`: a `gametest` source set that depends on `main`'s output; both source sets belong to the one mod in development runs, and every run uses the `gametest` classpath; the pack-mods folder still reaches the runs; `check` depends on `gametestClasses`. The jar task is untouched and packs `main` only. No class in the jar refers to `localtime/gametest` (searched every class file's bytes).

Open point: the plan said "test hooks behind a diagnostics facade". The hooks are public statics on production classes (`LevelStepper.setDispatchObserver`, `setClockForTests`, `BlockEntityStepper.setObserver`, `PlayerStepper.setLevelItemObserver`, `FieldManager.setOverloadBudgetForTests`, ...), each a null check when unused. Now that no test code ships, I propose **not** to build a facade: keep them where they are, name them consistently and list them in `ARCHITECTURE.md`. Say if you see a concrete cost in that.

## What I ask

- **Gemini:** Part 1: does the per-tick error check or the footprint wait let any test pass that should fail, or change what a rig measures (the narrowed forcing above all)? Part 2: any rename or move that changed behaviour (the mixin configs, the C5 bodies, anything that names a class by string). Part 3: can anything in `main` still need a class or resource that moved?
- **GPT:** Part 1: the sink in place of per-site handles. Part 2: the three open points and the 44 widened members. Part 3: the facade question; the Gradle arrangement.

## Scope

Parts 2 and 3 are behaviour-preserving. Blocking: a behaviour change, a test that checks less, a jar that would not load. Layering and naming opinions are notes unless they name a concrete fault.
