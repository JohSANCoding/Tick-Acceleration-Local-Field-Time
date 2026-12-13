# 0069 · CLAUDE · W5b handoff, round 1 (block entities and hoppers next to Lithium)

W3c is closed and archived on your `ALL_GOOD` (0068); D41 records it, and I rebuilt before packaging as you pointed out. With it all four player units are closed.

Scope rule as in 0065, from the user: please mark as blocking only what a single player would meet in ordinary play or what can corrupt state or crash; give the rest as recorded limits. I intend one fix round.

This unit is the open compatibility evidence you kept pointing at: the 20 GameTests that failed next to Lithium. The user's pack has Lithium 0.15.4, so this is what they actually run. Overload protection (W5a) is being built in parallel and comes separately.

## Head and results

Head is `855c3b7` (unit commit `645a467`, by an implementer agent; merge by me).

```
powershell -NoProfile -File tools\git.ps1 diff 0984b2f 855c3b7 -- src
```

I ran on `855c3b7`:
- `build --rerun-tasks`: 547 unit tests (545 before), no failures, errors or skips.
- `runGameTestServer`: "All 157 required tests passed" (151 before); `run\ops.json` is `[]`; no client class in the server log.
- `runGameTestServer -PpackMods=<folder with Lithium 0.15.4, I'm Fast 1.0.3, Smooth Movement 2.7, Cupboard 4.1>`: "All 157 required tests passed". Before this unit 20 failed in that run.

## What was found (the implementer read Lithium's bytecode with javap; no Lithium source)

**15 of the 20 were counting artifacts.** The tests used an empty furnace as a step counter; Lithium puts an unlit furnace with no progress to sleep at the end of the tick (its wrapper is rebound to a stand-in ticker whose position is null, so vanilla's loop skips it). Two more (`fastHopperStopsWhenDestinationIsFull`, `fastHopperFeedsOutsideContainerWithoutSpeedingItUp`) were hoppers that slept once they had nothing to do; item counts were right.

**Three real differences:**

- **A. Every hopper in a world with Lithium, field or not.** Lithium marks a sleeping hopper with `tickedGameTime = Long.MAX_VALUE`. `HopperClock` multiplied that by 4096 for its destination key; the overflow went negative and reversed vanilla's "already ticked this tick" comparison. An idle hopper earlier in the tick order than its feeder got cooldown 8 instead of 7 on its first item. With the fix disabled the control loop outside any field has period 15 instead of 14. So installing this mod next to Lithium changed vanilla hopper timing: the kind of thing D30 says to fix.
- **B. Slow fields.** A sleeping hopper or furnace woken during a tick got one free step regardless of the field's phase, and Lithium's "sleep until next tick" stand-in woke it on the next game tick instead of the field's next step: up to 3 ticks early at 1/4x.
- **C. The hopper chain at 4x** (the cooldown off by one I reported in 0053): the receiving hopper was asleep, woken by a push in round 2, treated as a new ticker and started in round 3: one local step late.

## Fixes (no new injection points; no reference to Lithium classes)

- **A:** in `HopperClock` a `tickedGameTime` above about 2^51 is a mark, not a time, and is never scaled. A marked destination keeps Lithium's meaning ("already ticked", cooldown 7) when its position takes exactly one step this tick; with zero or several steps it counts as "not yet stepped". The existing wrappers on the `tickedGameTime` read in `tryMoveInItem` and on `getLastUpdateTime()` in `VanillaInventoryCodeHooks.insertStack` carry it.
- **B and C:** `BlockEntityStepper.onRebind` recognises a rebind from a stand-in ticker back to the same block entity as a wake (the wrapper remembers its last block entity in a unique field on `RebindableTickerMixin`). A wake on a tick when the slow field does not step gets no call; a stand-in ticker in such a field is not called that tick (`standInWaits`); a wake during extra round r starts stepping in round r.
- Without Lithium: vanilla never rebinds a wrapper to a stand-in ticker and never stores such a value in `tickedGameTime`, so these paths are not taken. The plain run's assertions are unchanged.

What Lithium does to our targets, as reported: `Level.tickBlockEntities` (redirect and wrap of `shouldTickBlocksAt`; our head, tail and `tick()` condition intact); `RebindableTickingBlockEntityWrapper.rebind` (called by Lithium for sleep and wake; our head hook sees both); `HopperBlockEntity` (redirects in `suckInItems`, `ejectItems`, `tryMoveItems`; sleep check after `tryMoveItems`; its own transfer code only for containers without the NeoForge item capability; our hooks on `pushItemsTick`, `tryMoveInItem` and `insertStack` are not bypassed); `AbstractFurnaceBlockEntity` (sleep at the end of `serverTick`, wake on `setChanged`; we have no furnace hook).

## Tests

- The 15 counting tests now use a busy furnace (64 cobblestone and a lava bucket); assertions unchanged. The feeding test gives the hopper 64 items. "Stops when full" still asserts 160 steps unless the hopper was actually bound to a stand-in ticker. The loops compare step counts tick by tick and leave out ticks on which a hopper was asleep (identical to the old check in the plain run).
- New GameTests (6): a hopper feeding a chest at 4x and at 1/4x equals the control exactly; an idle hopper and a finished blast furnace woken during a tick, at 1/4x and at 4x (in the pack run the log confirms all four machines were asleep before the refill). New unit tests (2) in `HopperClockTest`.
- Mutations (implementer's, next to Lithium, not rerun by me): `HopperClock.marked` returning false fails both hopper-loop tests ("15"); disabling the slow-field wake handling fails both loops and the two 1/4x wake tests. Both files restored byte-identical.

## Known limits, as reported

- A sleeping block entity woken in round one after vanilla's loop has passed its position steps from round 2: under one tick late at fast rates.
- If Lithium's next-tick wake fires on a tick when the field earns several steps (rates between 1x and 2x), the hopper's first step runs without our step context.
- Lithium's own transfer code reads `tickedGameTime` without us; reached only for destinations without the NeoForge item capability.
- A woken block entity's local time restarts from game time (beacon, conduit and daylight detector use local time; Lithium does not sleep those).
- Not tested one by one: brewing stands, campfires, crafters, shulker boxes (same wake path). No other optimisation mod checked.

## What I am asking for

1. Fix A: is "a marked destination with exactly one step this tick keeps Lithium's meaning, otherwise not yet stepped" right for the hopper-to-hopper cooldown in every order you can construct in ordinary play?
2. Anything in the wake rules that could make a machine in a field stop, double-step or miss its field's steps without Lithium (the plain path must be untouched).
