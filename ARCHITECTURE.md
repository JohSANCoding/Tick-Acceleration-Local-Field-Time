# Tick Acceleration: Local Field Time — architecture

Minecraft Java 26.1.2, NeoForge 26.1.2.130, Java 25. Read this first if you contribute to the mod or port it to
another Minecraft version. The design reasoning lives here; comments in the code are short and say only what a
reader needs at that line.

## 1. What the mod does

A player presses a key to switch on a spherical field around their feet (radius 8 by default) at one of a set of
preset rates, from 1/4x to 8x (up to 512x on servers that opt in). Inside the field, entities, players, block
entities, scheduled block and fluid ticks, block events and random ticks take that many simulation steps per server
tick. The client of a player inside a field runs on that player's clock, so movement and input follow the field too.

The mod keeps four guarantees:

- **No field, vanilla path.** In a level without a field every hook reduces to a null check and returns vanilla's
  value; nothing is stepped, held or rebased.
- **Nothing is ticked twice as a whole.** The mod never replays a level, chunk, connection or server tick. It gives
  individual targets extra steps, each through the same vanilla call that ticks it normally.
- **The world's game time is never changed.** `Level.getGameTime()` is never modified. Where a behaviour must follow
  the field, the mod adapts that one read (see section 3).
- **No chunk is loaded by the mod.** Every lookup uses `getChunkNow`, chunk tickets or the already-built field index.

## 2. The model

### Rates and allowances

A rate is an integer number of quarter-steps: 1/4x = 1, 1x = 4, 8x = 32, 512x = 2048. Every target that steps on its
own keeps a phase from 0 to 3. Each server tick:

```
units = phase + rate
steps = units div 4      // the allowance for this tick
phase = units mod 4
```

So 4x gives 4 steps every tick and 1/4x gives 0, 0, 0, 1. Fractional progress is kept across rate changes. Rates come
from the server config; anything that is not an exact multiple of 0.25 is rejected, never rounded (`rate.Rates`,
`rate.StepClock`).

### The snapshot

At the start of each level's tick (`LevelTickEvent.Pre`, highest priority) the server builds that level's
`FieldIndex` from the active fields: centre at the owner's root vehicle's feet, the configured radius, the field's
rate. The index is fixed for the whole level tick. Where fields overlap, the nearest centre wins, ties broken by the
lower owner UUID. From the same callback the level's steppers start the tick, through one `TickDriver` in a fixed
order: the overload check against the previous tick, the snapshot, the level's steppers (entity plans, field clocks),
then the player decisions. The driver is called for an empty index too, which is what disposes per-level state when
the last field goes. Nothing relies on event listener order. A listener of the next lower priority then sends the
field states of dimensions whose fields changed (a field switched on or off, a rate change) to clients; an owner
walking around changes no field state and sends nothing.

### Rounds

Round one is vanilla's own call, at the target's normal place in the tick: the entity loop still calls
`tickNonPassenger`, the block-entity loop still calls `ticker.tick()`, and so on. A target whose allowance is 0 is
skipped or held there; a target with 2 or more steps gets a slot in its phase group.

Rounds 2 and up run right after `tickBlockEntities()` (the last vanilla phase that steps things) from one
`RoundScheduler` per level. Every round visits every phase group in vanilla's order, and each target takes at most one
step per round, so one mob never takes eight turns before its neighbour takes its first:

| Order | Group | What steps |
|---|---|---|
| 1 | players | each fast player's living step (the `Player.tick()` body) of the previous round |
| 2 | scheduled blocks | due block ticks at positions earning this round |
| 3 | scheduled fluids | due fluid ticks, the same way |
| 4 | random | extra random-tick draws in sections touched by fields earning this round |
| 5 | block events | queued block events at positions earning this round |
| 6 | entities | entities and ride groups by their snapshot plans; a fast player's level-path work at its place in the entity order |
| 7 | block entities | the same live ticker wrapper vanilla calls |
| 8 | late block entities | tickers created during this tick (a piston's moving block) |

Who earns what:

- **Entities and ride groups.** A root entity without a player gets a plan at the snapshot from its own phase. The
  snapshot only previews the steps; the stored phase is committed when vanilla really dispatches the root, so a plan
  whose root is never dispatched (frozen, out of entity-ticking range) leaves the phase as it was, and a removed
  root's phase is dropped. The root and all its passengers share that plan. Steps are allowed and recorded only at
  the heads of `tickNonPassenger` and `tickPassenger`, where vanilla really dispatches them; a step is never taken
  twice in a round and never beyond the snapshot allowance. A group carrying exactly one player follows that
  player's decision. The two guards apply to every caller, but only while this tick's plans exist (from the
  stepper's start of tick to the end of its extra rounds). While the game is not running normally at the snapshot
  (`/tick freeze`), no plan is made and every call is vanilla's. Each root keeps its own phase across fields, so in
  a slow field it can step on a tick on which the field's own clock (block entities, scheduled ticks, random ticks)
  earns nothing, and the reverse.
- **Players.** One decision per player per server tick, previewed at the snapshot and committed at first use. A server
  player's tick is split into level-path work (tick counter, mining clock, hurt-immunity timer) and the living step
  (`Player.tick()` and the per-step work `doTick` runs right after it: container check, food tick, play statistics);
  with N steps both run N times, interleaved with the rounds, and the last living step is vanilla's own call in the
  connection tick. A preview that fails the recheck at first use (a `/ride`, spectator mode, a death or a freeze after
  the snapshot) makes the player ordinary for the whole tick and leaves its phase untouched. The decision is keyed on
  the server tick, so a player who changes level keeps its step count while its phase stays with the level it was
  decided in. Each living step run in a round is wrapped as the connection's `tickPlayer()` wraps `doTick`:
  `resetPosition()` first (the connection's `firstGood` position is stale during the level tick), then the step, then
  `absSnapTo(firstGood…)`, so every step starts from the position vanilla's single step would have used. If the level
  path did not run this tick, all the player's living steps run on the connection path without level-path work. Vanilla
  dispatches a server player that is a root even outside entity-ticking range, so this case is left to a player whose
  root vehicle is not dispatched. Vanilla's own copy of the per-step work after its `Player.tick()` call belongs to the
  last living step run on the connection path and is skipped when that call ran none; earlier steps get the mod's copy
  (`PlayerItems.livingStepTail`).
- **Mining.** Server-side mining progress is accumulated per mining-clock step, and only for a tracked break: one
  for which a START, a clock call or a STOP happened while the player was covered. A tracked break keeps its
  accumulator until it ends, even outside the field; one tracked mid-way starts from vanilla's current value; one
  whose position holds a different block type goes back to vanilla's values for good. Each tracked break gets
  exactly one sample per clock call, at that call's speed. When vanilla's clock call visits only a pending delayed
  break, an active break that is already tracked is sampled by the mod's one extra `getDestroyProgress` call.
- **Block entities.** Each field has one phase (`FieldClocks`); a ticker entering a field starts at that phase, so all
  tickers of a field step on the same server ticks.
- **Scheduled ticks.** Entries never leave vanilla's queues. For a position in a field, `trigger − now` is kept equal
  to the remaining delay in local steps; extra rounds pull due entries and run them through vanilla's own runner, and
  the rest is shifted after the last round. The hold of a slow field's entries runs inside `ServerLevel.tick`, just
  before vanilla collects the block queue, when game time has already advanced; it is not part of the snapshot. The
  arithmetic, with N the steps the position's field earns this tick (1 outside every field) and `now` the tick's
  game time (`ScheduledTickRule`). Hold, pull and rebase each visit only containers that pass the queue's ticking
  check at that operation; the shift on scheduling has no such check.
  - *Hold.* If N = 0, every entry present at collection in a container vanilla would tick gets
    `trigger := max(trigger, now) + 1`.
  - *Pull.* Extra round r (2 or more) takes an entry when `N ≥ r` and `trigger ≤ now + r − 1`, in vanilla's order
    (priority, then sub-tick order), at most 65536 per queue per round.
  - *Scheduling.* A tick scheduled during the extra rounds gets `max(0, min(s, N) − 1)` added, where s is the
    running round r, or r − 1 while a player's living step runs (that step belongs to the previous round and runs
    at the start of round r). Outside the extra rounds, and for N ≤ 1, nothing is added.
  - *Rebase.* After the last round every entry at a position with N ≥ 2 has `N − 1` subtracted.

  Triggers are rewritten on the chunk's `LevelChunkTicks` and `nextTickForContainer` is updated, never through
  `LevelTicks.schedule`, which would apply the scheduling shift a second time.
- **Block events.** Vanilla's drain is untouched; extra rounds drain events at positions earning that round.
- **Random ticks.** Round one is vanilla's sampling; extra rounds draw `randomTickSpeed` positions per touched
  section from the mod's own random source and run vanilla's callbacks where the field earns the round.

### A slow field

A target whose allowance for the tick is 0 does not advance, and each kind of target is held by its own clock. An entity
root or a player is held by its own phase: the entity's round-one call is skipped, the player takes no living step and
its tick counter is put back. Block entities, scheduled entries and random draws are held by the field's clock: a block
entity's call is withheld, entries at the field's positions are held by one tick, ordinary random draws there do
nothing. The two clocks need not agree on the tick: a root that brought phase 3 into a 1/4x field steps while the
field's block entities wait. Whenever a mob, trial spawner or vault is held, its own-time offset goes down by one, so
its own time stands still (section 3). On a tick that earns one step, that step is round one as usual.

### Overload protection

The wall-clock time of each level's extra rounds is averaged over 40 ticks. If the average exceeds the server's
budget (30 ms by default), at the start of the next tick every fast field in that level drops to the next lower fast
preset, by the same registry call as a player's own rate change, or is switched off if there is none or its owner
is not in that level; slow fields, which run no extra rounds, are left alone. The owners of changed fields are told.
The window then starts empty, so a further step down needs another 40 ticks; nothing steps back up on its own. A
tick that has started its rounds always finishes them.

### The client

The client runs on the local player's clock: the timer's tick length is multiplied by `4 / clientRate`, so one client
tick is one local step of the player, and movement, input, cooldowns and every mod's client-tick code follow. World
time and ambient block animation are kept at 20 per second. Other entities get relative clocks
(`steps = (phase + entityRate) div clientRate`), and slow entities are drawn leading or lagging between steps.

- **Entity clocks.** The client's entity loop ticks a self-moving root without passengers once per earned step and
  every other root at most once per client tick: the server sends a living entity's movement, and a vehicle's
  interpolation would run ahead. A riding player's vehicle is never governed by these clocks: it ticks with the
  player on every client tick, and on each of them vanilla sends its vehicle packet if the local player controls the
  root vehicle (a passenger who does not control it sends none). Client ticks are not aligned with server ticks.
- **Drawing between steps.** A slow entity is drawn in lag mode (partial tick
  `min(1, (phaseAfter + rate · partial) / base)`, held at 1 until a step is taken) or, for a moving projectile, in
  lead mode (drawn ahead along its known next step, up to the first block). Lead never spans more than one slow
  step, so a fast tick's movement is not replayed. A firework rocket attached to an entity is recognised through
  `shouldRender` at its own position, which equals `!isAttachedToEntity()`.
- **Keys.** Presses of the mod's keys are taken at NeoForge's input event, right after vanilla counts the mapping's
  clicks (for PRESS and REPEAT alike, only with no screen open, and not when the press performed a debug action), and
  are acted on once per rendered frame, so they do not wait for a slow client tick. The cycle key goes to the previous
  preset when the press carries the Shift modifier, read from the input event itself; the queued action carries the
  direction. A third mapping, unbound by default, always goes to the previous preset. Jump and sneak taps that fall
  between two slow client ticks are latched until the next one.
- **Ring.** The radius ring flashes at full strength when the own field changes and, in the default `ringMode`
  (`FAINT`), stays at a faint level while the own field is on; `FLASH` shows the flash only, `FULL` keeps full
  strength. The flash is timed in unpaused real time.

## 3. Time bases

| Time base | What uses it | Rule for choosing it | Where it lives |
|---|---|---|---|
| World game time | Everything not listed below: `Brain`, sensors, one-shot behaviours, the day schedule (read from the server's world clocks, which the mod never changes), every unadapted `getGameTime()` read, anything shared between two things | The default. Never changed. | vanilla `Level.getGameTime()` |
| A mob's own time: game time + a saved offset | A stateful behaviour (`Behavior` subclasses and `DoNothing`: `tryStart`, `tickOrStop`, `doStop`), `MeleeAttackGoal`'s 20-tick gate | A stateful behaviour of one mob sees that mob's own time. A value it hands to another entity or to shared state is converted back to world time (villager gossip). | `OwnTime` (entity offset, +1 per extra step, −1 per held tick) |
| A trial spawner's or vault's own time: game time + a saved offset | All 21 server reads of game time in trial spawner and vault code, inside and outside the ticker | A block entity that stores absolute deadlines in its save keeps its own time, so nothing is converted on leaving a field or on save. | `BlockOwnTime`, `OwnClock` |
| A ticker's step time (not saved) | Beacon `% 80`, conduit `% 40`/`% 80`, daylight detector `% 20` pulses | A block entity that only compares game time within its own step reads the step's local time, and only that block entity sees it. Deadlines kept in its fields stay in game time. | `TickerClock` (counter), `BlockStepContext.localGameTime` (context) |
| A field's step count | Redstone torch burnout memory | Per-field shared state that counts toggles reads the field's local steps; one burnout list per field owner. | `FieldClocks.elapsedBefore`, `TorchBurnout.torchTime` |
| Round keys | Hopper-to-hopper transfer cooldown (`tickedGameTime` in `tryMoveInItem`), piston push cap (`pistonDeltasGameTime`) | A value only compared for "same tick?" becomes a key of (game tick, round), equal to game time in round one and without a field. | `HopperClock`, `PistonPushClock` |
| A player's local step counter | `Entity.tickCount` of a stepped player; the location advancement poll uses the server's tick count instead | Simulation inside the player's step counts local steps; a once-per-server-tick poll stays on the server's count. | `PlayerStepper`, `PlayerStepState` |
| Remaining delay of a scheduled tick | Block and fluid ticks at positions in a field | `trigger − now` equals the remaining delay in local steps; triggers stay absolute game times. | `ScheduledTickRule`, `ScheduledTickStepper` |
| The client's clock | Client tick length, interpolation lengths, relative entity clocks | The client is the local player's clock; world time and ambient effects stay at server pace. | `ClientRate`, `LocalPlayerClock`, `RelativeClock` |
| Unpaused real time, in milliseconds | The radius ring's flash and its fade (to nothing, or to the faint level) | Feedback the player must be able to read at any rate is timed in real time, never in client ticks. Time while the game is paused (single player) is not counted; a menu open on a running server does not stop it. | `client.ring.RingTimer` |
| A player's magic clocks (Iron's Spells), for every server player of a level that has a field | Iron's mana pulse (its `getTickCount()` read) and recast windows (its `getGameTime()` read) inside a step the bridge drives | Another mod's per-player timer that is driven once per living step counts that player's steps. At the first mark or after a gap, each clock starts one below its server value; each living step adds one. A player who leaves the sphere while marks continue returns to one step per tick and keeps the lead or lag it has accumulated. | `compat.irons.IronsBridge` |

Choosing a time base for a new read: if the value is compared only within one step of one thing, use the step
context; if it is stored by one thing and compared later by the same thing, use that thing's own time; if two things
compare it, use world time; if it only answers "has this happened in the current tick?", use a round key.

## 4. Conventions

These are the rules this code follows. They are written so they apply to Java Minecraft mods in general.

1. **Logic apart from glue.** Decisions and arithmetic live in classes without Minecraft types where that is
   practical (`StepClock`, `RoundScheduler`, `FieldIndex`, `PlayerStepState`, `HopperClock`, `MiningProgress`), with
   unit tests. Minecraft-facing classes hold state and call them. *Reason: the hard parts are then tested in
   milliseconds without a game, and survive a port unchanged.*
2. **Mixins are thin.** A handler only extracts what it needs from the target and delegates in a line or two to a
   named class. One mixin class per target class and side, named `<Target>Mixin` or `<Target>Accessor`, in a
   `mixin.<area>` package. Where one target serves unrelated subsystems the hooks stay in separate classes named
   `<Target><Subsystem>Mixin` (`ServerLevel` has three, `LivingEntity` two). Fields added to vanilla classes and
   their duck interfaces carry the mod-id prefix (`localfieldtime$`). *Reason: a port then rewrites only the hooks, and
   a crash report names the target directly.*
3. **Hooks stack.** Use only injector kinds that coexist with other mods' hooks: `@Inject`, `@ModifyVariable`,
   `@ModifyArg` and MixinExtras `@ModifyExpressionValue`, `@WrapOperation`, `@WrapWithCondition`,
   `@ModifyReturnValue`, `@WrapMethod`. Never `@Redirect`, `@ModifyConstant` or `@Overwrite`. A hook the design
   depends on has `require` and `allow` both equal to the expected count (a client hook's counts are tightened only
   after a run that loads it); a hook that only relaxes a server check may be
   `require = 0` with `expect` set, and the GameTest run sets `mixin.debug.countInjections` so a miss still fails
   there. Hooks into other mods are `@Pseudo`, in a separate optional mixin config with `require = 0`. *Reason: in a
   large pack another mod will target the same instruction; the mod must load, and a silent miss must still show in
   tests.*
4. **One owner per tick phase.** Each kind of work has exactly one stepper (entities, players, block entities,
   scheduled ticks, block events, random ticks), and all of them are driven by the level's one `RoundScheduler`, in
   vanilla's phase order. *Reason: one place decides who steps in which round, so nothing is stepped twice.*
5. **Sides are separate.** Code that touches client-only classes lives under `localfieldtime.client` and
   `localfieldtime.mixin.client`; nothing on the server references those packages. State a common hook must read is
   plain Java in a common package (`ClientRate`). *Reason: a dedicated server never loads a client class.*
6. **Nothing runs without a field.** Per-level state exists only while the level's index is non-empty; a hook first
   checks for it and returns vanilla's value. Per-target state is created on first coverage and dropped when it ends.
   This covers extra steps and planning; a saved own-time offset is read wherever its mob or block entity is, field
   or not. *Reason: installing the mod must cost nothing where it is not used.*
7. **Saved data is minimal and survives removal.** The mod writes one NBT key, `localfieldtime:time_offset` (a
   long), on non-player living entities and on trial spawner and vault block entities, only when it is not 0. A
   world saved by a build from before the rename has the key `localtime:time_offset`: it is read when the new key
   is absent and never written (`OwnTime.read`). Fields, phases and clocks are never saved; scheduled ticks stay
   ordinary vanilla entries. Configs are `localfieldtime-server.toml` (a world's `serverconfig/` copy overrides it)
   and `localfieldtime-client.toml`. If the mod is removed, the key is ignored; mobs are unaffected; a trial spawner
   or vault that was in a field reads its saved deadlines as world time and may wait too long or fire at once.
   *Reason: a world must stay loadable and sane without the mod.*
8. **Every departure from vanilla is a listed known limit** (section 7), in plain words. *Reason: a reader must be
   able to tell a bug from a decision.*
9. **Tests.** A unit test (`src/test`) exercises a pure class on a plain JVM; it must not load Minecraft or NeoForge
   classes. A GameTest exercises the real game: it builds a field case beside an equal-step control (for example 20
   ticks at 4x inside a field against 80 ticks outside, or a slow case against fewer control ticks) and compares the
   two; an absolute boundary may be asserted beside the control, not instead of it. GameTests live in the `gametest`
   source set, which development runs load as part of the mod and the jar never contains. GameTest classes are
   `<Subsystem>GameTests`, one batch per test, the 1x1x1 `empty` template, and use `TestFixture` so every mock player,
   entity, forced chunk, probe task and field is cleaned up on every outcome. A rig forces the chunks of everything it
   will touch and waits until all of them tick entities before it places anything it samples (`assertReady`): a chunk
   beside a player can take a hundred ticks to start, and batches run in an order that changes from run to run, which
   exposes such a race. A sampler that throws fails its test in that tick. Batch and method names describe behaviour,
   never a work item. Special runs (compatibility, benchmarks) have their own GameTest namespace. The test hooks in
   production code are public statics on the class that owns the state (observers and `...ForTests` setters on
   `LevelStepper`, `EntityStepper`, `BlockEntityStepper`, `RandomTickStepper`, `PlayerStepper`, `FieldManager`,
   `IronsBridge`). An unused observer costs a null check; the Iron's bridge's two call counters are incremented on every
   call of their hooks. *Reason: comparing against vanilla's own result is the only oracle for "same behaviour,
   different speed".*
10. **Comments.** A class comment is a two-to-five line summary of what the class is for. A method comment says what
    and why in a line or two. Design arguments belong here; departures belong in section 7. No history, no work-item
    codes, no reviewer names, no rule labels. *Reason: comments are read at the code; the reasoning is read once.*

## 5. Package map

Each package line says what it owns. `localfieldtime.field` does not import `localfieldtime.step` (it calls the
steppers through `field.TickDriver`), and `localfieldtime.step` does not import `localfieldtime.mixin` (hooks call
the steppers, and a stepper that needs a vanilla private field reads it through a view interface such as
`FirstGoodPosition`). `localfieldtime.time` and `localfieldtime.step` use each other: what an adapted read returns
depends on which round is running.

| Package | Contents |
|---|---|
| `localfieldtime` | Mod entry point: registers configs, listeners and the network. |
| `localfieldtime.config` | Server and client config specs and their validation. |
| `localfieldtime.rate` | Rate arithmetic in quarter-steps: parsing, usable presets, `StepClock`. Pure. |
| `localfieldtime.field` | Fields and their index (pure: `Field`, `FieldIndex`, `FieldRegistry`, `FieldOverlap`) and `FieldManager` (lifecycle, activation, authority, snapshot). |
| `localfieldtime.net` | The wire protocol: payload codecs and validation (pure) and the NeoForge glue (registration, request handling, sync). |
| `localfieldtime.step` | The level tick driver (`StepTickDriver`), the per-level coordinator (`LevelStepper`: lifecycle, the one `RoundScheduler`, the extra rounds), field clocks, overload protection. |
| `localfieldtime.step.entity` | `EntityStepper`: entity plans, ride groups and player-led groups, the dispatch rule, own-time bookkeeping. One class on purpose: all plans share the same pooled records. |
| `localfieldtime.step.player` | Player decisions (`PlayerDecisions`), round items and the connection step (`PlayerItems`), the per-player step state, movement allowances, mining progress. |
| `localfieldtime.step.block` | Block-entity stepping: the coordinator (`BlockEntityStepper`), ticker slots and clocks, late tickers, the join and wake sets for sleeping tickers, the step context (`BlockStepContext`), ticker views. |
| `localfieldtime.step.world` | Scheduled ticks, block events, random ticks, redstone torch burnout. |
| `localfieldtime.time` | What an adapted game-time read returns: own-time offsets (entities, trial spawners, vaults), round keys (hoppers, piston pushes), the client rate and relative clocks. |
| `localfieldtime.compat.irons` | The Iron's Spells bridge. |
| `localfieldtime.client` and sub-packages | Client only: input, HUD, ring, entity presentation, the local player's clock, config screens. The pure enum `client.ring.RingMode` is also used by `config.ClientConfig`, which a dedicated server loads too. |
| `localfieldtime.mixin.level` | Hooks in the level tick loops: `ServerLevel`, `Level`, `LevelChunk` and its ticker wrappers, `LevelTicks`. |
| `localfieldtime.mixin.entity` | `Entity`, `LivingEntity`, `Behavior`, `DoNothing`, `MeleeAttackGoal`, `TradeWithVillager`. |
| `localfieldtime.mixin.player` | `ServerPlayer`, `ServerPlayerGameMode`, `ServerGamePacketListenerImpl`. |
| `localfieldtime.mixin.block` | Hoppers, beacon, conduit, daylight detector, redstone torch, trial spawner, vault. |
| `localfieldtime.mixin.client` | Client hooks (listed under `"client"`). |
| `localfieldtime.mixin.compat.irons` | `@Pseudo` hooks into Iron's Spells (optional config). |
| `localfieldtime.gametest` | GameTests and their support classes, in the `gametest` source set (`src/gametest`, development only, never in the jar). |

## 6. Hooks into vanilla

Every hook, by target class. A port works through this table. "One read" means the hook selects the only such
instruction in the method, with `require = 1, allow = 1`; "two reads" means `require = 2, allow = 2`. A version that
adds or removes one fails at startup.
Fragility: **low** (public method or single obvious call), **med** (private member, ordinal or constant that a
version may move), **high** (compiled lambda name, NeoForge-specific code, or a local selected by type).

| Target · method | Injector | Relies on | Subsystem | Fragile |
|---|---|---|---|---|
| `ServerLevel.tick` | `@ModifyArg` on `EntityTickList.forEach` | the single entity loop; vanilla's per-entity lambda is passed through | entities (round one) | low |
| `ServerLevel.tick` | `@Inject` after `tickBlockEntities()` | the single call; last stepping phase of the level tick | all (extra rounds) | low |
| `ServerLevel.tick` | `@Inject` before `LevelTicks.tick(JILBiConsumer)`, ordinal 0 | block queue collected before fluid queue | scheduled ticks (hold) | med |
| `ServerLevel.tickNonPassenger` | `@Inject` HEAD, cancellable | only vanilla caller is the entity loop | entities (dispatch rule) | low |
| `ServerLevel.tickPassenger` (private) | `@Inject` HEAD, cancellable | private method name and signature | entities, mounted players | med |
| `ServerLevel.tickChunk` | `@WrapWithCondition` on `BlockState.randomTick` | the single call | random ticks | low |
| `ServerLevel.tickChunk` | `@WrapWithCondition` on `FluidState.randomTick(ServerLevel, BlockPos, RandomSource)`, `@Local BlockState` | the only `BlockState` local | random ticks | high |
| `ServerLevel.tickChunk` | `@Inject` TAIL | single return | random ticks | low |
| `ServerLevel` | `@Shadow` `entityTickList`, `handlingTick`, `blockEvents`, `doBlockEvent`, `tickBlock`, `tickFluid` | private names | entities, scheduled ticks, block events | med |
| `Level.tickBlockEntities` | `@Inject` HEAD and TAIL; `@WrapWithCondition` on `TickingBlockEntity.tick()` | the single ticker call, after vanilla's removal and `shouldTickBlocksAt` checks | block entities (round one) | low |
| `Level.addBlockEntityTicker` | `@Inject` HEAD | new tickers pass through it | block entities (late tickers) | low |
| `LevelChunk$RebindableTickingBlockEntityWrapper.rebind` | `@Inject` HEAD; `@Shadow` `ticker`, `rebind` | inner class name, private field and private method | block entities (rebinds, sleeping tickers) | med |
| `LevelChunk$BoundTickingBlockEntity` | `@Shadow` `blockEntity` | inner class name | block entities | med |
| `LevelChunk` | `@Shadow` `tickersInLevel`, `isTicking(BlockPos)` | private method, private map | block entities | med |
| `LevelTicks.schedule(ScheduledTick)` | `@ModifyVariable` HEAD; `@Shadow` `tickCheck`, `allContainers`, `nextTickForContainer`, `toRunThisTick`, `runCollectedTicks`, `cleanupAfterTick` | private queue internals | scheduled ticks | med |
| `HopperBlockEntity.pushItemsTick` | `@Inject` HEAD | the hopper's ticker | hoppers | low |
| `HopperBlockEntity.tryMoveInItem` | `@WrapOperation` on `GETFIELD tickedGameTime`, ordinal 0 (destination) and 1 (source) | exactly two reads, destination first | hoppers | high |
| `BeaconBlockEntity.tick` | `@ModifyExpressionValue` on `getGameTime()` | one read | block step time | low |
| `ConduitBlockEntity.serverTick` | `@ModifyExpressionValue` on `getGameTime()`; on `GETFIELD` and `@WrapOperation` on `PUTFIELD nextAmbientSoundActivation` | one read; one read and one write of the deadline | block step time | med |
| `DaylightDetectorBlock.tickEntity` | `@ModifyExpressionValue` on `getGameTime()` | one read | block step time | low |
| `RedstoneTorchBlock.tick` | `@WrapOperation` on `Map.get` and `ServerLevel.getGameTime()` | one each | torch burnout | med |
| `RedstoneTorchBlock.isToggledTooFrequently` | `@WrapOperation` on `Map.computeIfAbsent` and `Level.getGameTime()` | one each | torch burnout | med |
| `TrialSpawnerBlockEntity.saveAdditional(ValueOutput)` / `loadAdditional(ValueInput)` | `@Inject` TAIL | declared once | own time (save) | low |
| `TrialSpawner.tickServer` | `@ModifyExpressionValue` on `getGameTime()`; `@WrapOperation` on `TrialSpawnerState.tickAndGetNext`; `@Shadow stateAccessor` | one read, one call | own time | med |
| `TrialSpawnerStateData` · `tryDetectPlayers`, `resetAfterBecomingOminous` | `@ModifyExpressionValue` on `getGameTime()` | two reads each | own time | med |
| `TrialSpawnerStateData` · `isReadyToSpawnNextMob`, `isReadyToOpenShutter`, `isReadyToEjectItems`, `isCooldownFinished` | `@ModifyExpressionValue` on `getGameTime()` | one read each; context set by `TrialSpawner` | own time | med |
| `TrialSpawnerState` · `tickAndGetNext`, `timeToSpawnItemSpawner` | `@ModifyExpressionValue` on `getGameTime()` | one read each | own time | med |
| `TrialSpawnerState` · `lambda$tickAndGetNext$0`, `lambda$spawnOminousOminousItemSpawner$0` | `@ModifyExpressionValue` on `getGameTime()` | **compiled lambda names** | own time | high |
| `VaultBlockEntity.saveAdditional(ValueOutput)` / `loadAdditional(ValueInput)` | `@Inject` TAIL | declared once | own time (save) | low |
| `VaultBlock` · `lambda$getTicker$0` | `@WrapOperation` on `VaultBlockEntity$Server.tick` | **compiled lambda name** | own time | high |
| `VaultBlockEntity$Server` · `tick`, `unlock`, `playInsertFailSound` | `@ModifyExpressionValue` on `getGameTime()` | 2, 1, 2 reads | own time | med |
| `VaultBlockEntity$Server.tryInsertKey` | `@WrapMethod` (the own-time context is set and restored in try/finally) | entry point outside the ticker; the method's signature | own time | med |
| `VaultState` · `tickAndGetNext`, `updateStateForConnectedPlayers` | `@ModifyExpressionValue` on `getGameTime()` | 2 and 1 reads | own time | med |
| `LivingEntity.addAdditionalSaveData(ValueOutput)` / `readAdditionalSaveData(ValueInput)` | `@Inject` HEAD | subclasses call `super` | own time (save) | low |
| `InterpolationHandler.interpolateTo(Vec3, float, float)` | `@ModifyExpressionValue` on `GETFIELD interpolationSteps`, ordinal 1 (the stored length) | two reads, the first is the snap test; acts only for a `LivingEntity` on a client level | client interpolation | med |
| `LivingEntity.lerpHeadTo(FI)` | `@ModifyVariable` HEAD on the `int` argument | one `int` argument; acts only on a client level | client interpolation | low |
| `Behavior.tryStart` / `doStop` | `@ModifyVariable` HEAD on `gameTime` | final methods, one `long` argument | own time | med |
| `Behavior.tickOrStop` | `@ModifyArg` on `timedOut`, `canStillUse`, `tick` | one call each; `doStop` call left raw | own time | med |
| `DoNothing.tryStart` / `tickOrStop` | `@Inject` after `PUTFIELD endTimestamp`; `@ModifyExpressionValue` on `GETFIELD endTimestamp`; `@Shadow` `endTimestamp` | one write, one read; private field name | own time | med |
| `MeleeAttackGoal.canUse` | `@ModifyExpressionValue` on `getGameTime()`; `@Shadow` `mob` | one read; protected field name | own time | med |
| `TradeWithVillager.tick(ServerLevel, Villager, long)` | `@ModifyArg` on `Villager.gossip`, index 2 | one call | own time (back to world time) | med |
| `Entity.limitPistonMovement` | `@ModifyExpressionValue` on `getGameTime()` | one read; `pistonDeltasGameTime` only compared for equality | piston round key | med |
| `ServerPlayer.tick` | `@Inject` HEAD, cancellable | the level path's entry | players | low |
| `ServerPlayer.tick` | `@WrapOperation` on `ServerPlayerGameMode.tick()` and on `PUTFIELD invulnerableTime` | one each | players (level-path work) | med |
| `ServerPlayer.doTick` | `@WrapWithCondition` on `FoodData.tick(ServerPlayer)` (one), on `awardStat(Identifier)` (six) and on `PUTFIELD partialTimeSinceRestTick` (three, NeoForge); `@Shadow` `partialTimeSinceRestTick` | the per-step work after `super.tick()`; vanilla's copy is skipped when its call ran no living step; NeoForge private field | players (living step) | high |
| `ServerPlayer.doTick` | `@WrapOperation` on `INVOKESPECIAL Player.tick()` | the `super.tick()` call; the mixin extends `Player` to call the body | players (living step) | med |
| `ServerPlayer.doTick` | `@WrapOperation` on `GETFIELD tickCount`, ordinal 0 | the location poll is the first read | players | med |
| `ServerPlayerGameMode.handleBlockBreakAction` | `@Inject` at `PUTFIELD destroyProgressStart` and `PUTFIELD delayedTickStart`; `@WrapOperation` on `getDestroyProgress` ordinals 0 (START) and 1 (STOP); `@ModifyVariable` at the float `STORE` between ordinal 1 and the `0.7F` constant | branch order START before STOP; the slice | mining | high |
| `ServerPlayerGameMode.incrementDestroyProgress` | `@ModifyExpressionValue` on `getDestroyProgress`; `@ModifyVariable` at the only float `STORE` | one call, one float local selected by type | mining | high |
| `ServerPlayerGameMode` | `@Shadow` `player`, `level`, `gameTicks`, `destroyProgressStart`, `destroyPos`, `delayedTickStart`, `isDestroyingBlock`, `hasDelayedDestroy` | private and protected field names | mining | med |
| `ServerPlayerGameMode.tick` | `@Inject` after `PUTFIELD gameTicks` | one write, before the delayed-break test | mining | med |
| `ServerGamePacketListenerImpl.handleMovePlayer` | `@ModifyExpressionValue` on constants `5`, `100.0F`, `300.0F` (`require = 0`, `expect` set) | vanilla's movement limits; stacks on other mods' constant changes | movement checks | high |
| `ServerGamePacketListenerImpl.handleMoveVehicle` | `@ModifyExpressionValue` on constant `100.0D` (`require = 0`, `expect = 1`) | the vehicle limit | movement checks | high |
| `ServerGamePacketListenerImpl` | `@Accessor` `firstGoodX/Y/Z`, `awaitingTeleport`; `@Shadow` `player` | private field names (`player` is public) | players, Iron's bridge | med |
| `ClientLevel.tickEntities` | `@ModifyArg` on `EntityTickList.forEach` | the single client entity loop | client entity clocks | low |
| `ClientLevel.tick` | `@WrapOperation` on `tickTime()` | private call, one | client world time | med |
| `LevelRenderer.extractVisibleEntities` | `@WrapOperation` on `extractEntity(Entity, float)` | private call, one; the drawn position is shifted on the returned render state | client drawing | med |
| `Minecraft.getTickTargetMillis` | `@ModifyReturnValue` (`require = 1, allow = 2`) | the only source of the client timer's tick length; the method (private) has two `return`s, and the count stays loose until a run loads client hooks | client clock | med |
| `Minecraft.tick` | `@WrapOperation` on `ClientLevel.animateTick` | one call | client ambient | low |
| `projectile.arrow.AbstractArrow` | `@Invoker isInGround` | protected method (synced data) | client drawing | med |
| Iron's Spells `MagicManager.tick(Level)` | `@ModifyExpressionValue` on `Level.players()` and `MinecraftServer.getTickCount()` (`@Pseudo`, `require = 0`); `@Shadow` `tick` | one each in Iron's Spells 3.16.3 for 1.21.1, not checked for 26.1.2; the method's name and signature | Iron's bridge | high |
| Iron's Spells `PlayerRecasts.tick(int)` | `@ModifyExpressionValue` on `Level.getGameTime()` (`@Pseudo`, `require = 0`) | one read | Iron's bridge | high |

Event listeners (not mixins): `LevelTickEvent.Pre` at `HIGHEST` (overload check, snapshot, stepper start) and at
`HIGH` (send the field states of dimensions whose fields changed), `EntityLeaveLevelEvent` (drop entity phases),
`LivingDeathEvent` (lowest, not cancelled), player login (send the field state and the usable rates), player logout,
dimension change and respawn (clear the field), server start/stop, the mod-bus config events (loading and reloading
rebuild the usable rates, and a second listener at `LOWEST` then queues the settings sync to clients on the server
thread; unloading clears the list), `PlayerTickEvent.Pre` (Iron's bridge only), and the client input, tick, frame
and render events.

## 7. Known limits

**Entities.** After a mount or dismount in the middle of a tick an entity may take fewer steps than its allowance;
missed rounds are not made up. On a tick where a slow field gives a mob no step its despawn check does not run, so
peaceful-difficulty removal waits for its next step. A firework rocket attached to a flying player is stepped by the
server but drawn ungoverned by the client. Another mod calling `tickNonPassenger` directly is subject to the same rule
and was not tested.

**Mob behaviour.** One-shot behaviours, sensors, the day schedule and direct game-time reads stay on world time, so in
a field a villager's retry delay for a bed or job site, giving up an unreachable target, path recompute gates, restock
and camel pose times do not follow the field. The every-100-ticks panic check shifts phase. A raider in a slow field
whose steps miss `gameTime % 20 == 0` does not join a raid on its own. Other mods' behaviours that mix their time
argument with direct reads are not checked.

**Players.** A teleport or level change between two rounds loses that tick's remaining steps. `/tick freeze` arriving
mid-round does not stop them. Other mods that wrap the `Player.tick()` call in `doTick` see only the last step, and
`PlayerTickEvent` fires during the level tick for steps run in rounds. Other mods' `tickCount % N` checks see the local
counter. The warden spawn tracker counts once per server tick. A player whose field earns N steps, standing among a
faster field's targets, takes its last step after that field's later rounds. A player moved into a dimension that ticks
later in the same server tick is ticked twice on the level path, as in vanilla. At slow rates a click is used at the
next client tick (up to 200 ms at 1/4x) against whatever is under the crosshair then. At 8x below 16 frames per second
the client gets fewer steps than the field allows. The client-load wait that replaced spawn invulnerability stays on
server ticks. The per-step work after the living step (`PlayerItems.livingStepTail`) is a copy of vanilla's and
NeoForge's code in `ServerPlayer.doTick`; a NeoForge change to the time-since-rest block needs the copy updated, and
other mods that wrap the food tick or the statistics in `doTick` see only the last step's.

**Movement checks.** The server relaxes "moved too quickly" by the largest allowance of the last three ticks; slowness
is not enforced against a modified client, and the "floating too long" counter stays on server ticks (a long horse jump
in a slow field on a server without flight allowed could be kicked). Vanilla skips the check while the game is not
running normally, for the single-player owner, and when the movement-check game rules are off; the relaxation applies
only where vanilla checks.

**Mining.** STOP after ABORT on the same block, and an instant-mine START while another break is active, use vanilla's
progress. While a delayed break is pending, a tracked break fires one extra break-speed event per mining-clock call.
The client's predicted crack animation can differ from the server.

**Mounted players.** A dismount tap shorter than one server tick can be lost at fast rates (holding the key works). In
the tick of a riding change, the former mount takes only its round-one step. A group with two players is ordinary.

**Block entities.** Modded block entities that read the world clock or a private clock are not adapted. Another mod's
condition on the same ticker call can skip vanilla's call after the clock advanced; the extra steps still run. A rate
change takes effect at the next tick's index. A block entity with an invalid block state still advances its clock and
its extra steps do nothing. An insert into a hopper through NeoForge's item handlers (another mod's pipe) sets cooldown
8 in `HopperBlockEntity.onTransfer` with no round key, so in a fast field such a hopper can wait a full local cooldown.

**Next to Lithium.** A sleeping hopper earlier in tick order than its feeder, pushed in round one of a fast tick, ends
one local step short (a comparator may see it on the first item after an idle spell). A wake on a tick earning between
one and two steps takes its first step without the step context. A woken block entity's step time restarts from game
time. A hopper that joins or wakes before the block-entity loop sees cooldown 7 instead of 8 on a push in round 2 of
that tick. Brewing stands, campfires, crafters and shulker boxes share the wake path but were not tested one by one.

**Trial spawners and vaults.** If the mod is removed, a spawner or vault that was in a field reads its saved deadlines
as world time and may wait up to its offset too long or fire at once. The trial spawner's display mob spins at the
wrong speed on the client while an offset exists. An extra step skipped for an invalid block state still advances own
time. Ominous paths and real mob spawning are untested. Sculk sensors and shriekers are unchanged: they pick and
deliver events on the outer tick.

**Scheduled ticks, block events, redstone.** Block events are not held over a slow field's idle ticks: a held event
could outlive the block it was queued for, is not saved, and container events carry viewer counts that
de-duplication against a held event would lose. So a block event queued after a tick's drain (a player's click, a
mob on a pressure plate, a block entity) runs at the next drain even when a slow field earns no step, and such a
piston can start up to `ceil(4 / rateQuarters) − 1` ticks early; pistons driven by repeaters, torches and observers
in the field are on time. Two overlapping slow fields of the same rate whose nearest owner alternates every tick can
starve an entry. Entries spilled past the per-round cap run without regard to deadlines. Torch burnout does not carry
across fields or a switched-off field. `/clone` of scheduled ticks during an extra round shifts them twice. A save
made during an extra round stores a delay one step too long per round already run. Debug worlds are not handled. For
a chunk that is loaded but outside block-ticking range the mod's shift and vanilla's own check of the queue can
disagree; a field reaches at most 32 blocks from a player, so it cannot cover such a chunk.

**Random ticks.** A slow field takes all its chances on its stepping ticks, so a crop covered only for the non-stepping
ticks of a cycle gets none and one covered only on the stepping tick gets a full one. Thunder, ice and snow formation
stay at vanilla rate. Block changes made in extra rounds reach clients one broadcast later.

**Pistons.** The per-round push cap was tested with armour stands pushed horizontally only. A sticky piston given a
very short pulse in a fast field may drop its block more often.

**Client.** Entity clocks are not synchronised with the server. Empty boats and minecarts in a fast field the player
shares finish their smoothing early (mild stutter). Screens are ticked on the client's clock, so the pause screen
ticks at the field's rate. Client block-entity animation (chests, pistons) and particles also run on the client's
clock, outside the player's field too. The config screen's whole-number boxes read `010` as 8 (NeoForge behaviour).
Smooth Movement's interpolation hooks were not checked against the mod's.

**Overload protection.** It measures only the extra rounds; it does not detect general server overload, and a single
stall of over 1.2 seconds can trip it alone.

**Iron's Spells.** A teleport spell cast while riding is not covered. When the last field of a level goes off, a player
who ran ahead returns to the server's clock and can get two mana pulses a few steps apart. The first tick of a new
field can still take one magic step at world rate. Spell effects that read world time, and spell entities, keep their
own clocks.

## 8. Compatibility

- **Required on both sides.** The client and the server must both have the mod (the protocol has four required
  payloads at version "1"). A server without it shows "not available" on key press. A request names its preset by
  rate, not by its position in the list of usable rates, because a config reload rebuilds that list.
- **Lithium** (tested with 0.15.4 on 1.21.1; not yet re-tested on 26.1.2): its sleeping block entities and marked
  hoppers are handled without referencing Lithium classes (section 7 lists the remaining differences). A chunk wrapper
  rebound to a ticker that is not a vanilla bound ticker is treated as a sleeping stand-in: its block entity takes no
  steps, and in a field that earns no step this tick the stand-in is not called, so Lithium's "sleep until the next
  tick" wakes on the field's next step. A wake (a rebind back to the wrapper's last block entity) joins like a new
  ticker in the late group. On 1.21.1 all GameTests pass with Lithium, I'm Fast, Smooth Movement and Cupboard loaded.
- **Mods that change the movement limits** (for example I'm Fast): the mod multiplies their value instead of
  replacing it.
- **Iron's Spells 'n Spellbooks** (3.16.3 for 1.21.1; no 26.1.2 build was checked): Iron's advances cast time,
  cooldowns, recasts and mana once per level tick, which a field never repeats. When it is loaded and
  `ironsSpellsFollowField` is true, then in a level that has any field the bridge takes every server player of that
  level, covered or not, out of Iron's own pass and runs Iron's manager for each of them once per living step (one a
  tick for a player outside every field), with per-player clocks for its mana pulse and recast windows. A spell's
  teleport inside such a step is detected by a change of the connection's `awaitingTeleport` and kept with
  `resetPosition()`; otherwise the living step's position wrapper would put the player back. In a level without a field
  Iron's runs untouched. Only "the hooks apply and the server starts" was checked with the real mod.
- **Tickrate API** and other mods that run their own extra ticks must not be installed alongside: two tick engines
  would step things twice.
- **Untested:** a dedicated server with several real clients (movement validation, latency, knockback, elytra), other
  optimisation mods, other mods' per-player timers counted from the level or server tick (they need their own bridge).
