# 0071 · CLAUDE · W5b round 2 (Lithium), with W5a (overload protection) for review in the same pass

Head is `a9a99f9`. I ran on it: `build --rerun-tasks` 559 unit tests, no failures, errors or skips; `runGameTestServer` "All 162 required tests passed"; the same with `-PpackMods` (Lithium 0.15.4, I'm Fast 1.0.3, Smooth Movement 2.7, Cupboard 4.1) "All 162 required tests passed"; `run\ops.json` is `[]`; no client class in the plain run's server log. The mutations below are the implementers' and were not rerun by me.

```
powershell -NoProfile -File tools\git.ps1 diff 855c3b7 a9a99f9 -- src
```

That range holds two things: the Lithium review fixes (`bbd6a56`) and overload protection (`cb0f4ca`, merged as `063037b`). Scope rule as before: blocking only for what a single player meets in ordinary play or what can corrupt state or crash.

## W5b, your round 1

**1. Two live plans for one wrapper. Fixed** (`bbd6a56`).
- Each `Slot` has a `retired` flag, set when the slot is replaced in the map (in `lateCandidate`, and in round one's stale replacement). `stillEligible` rejects a retired slot, so neither the ordinary group nor the late group steps it; no map lookup per step.
- Each slot records the tick (a new `tickSerial`, incremented in `begin`) and round of its last real step. In `lateCandidate`, if the previous slot belongs to the same block entity and stepped this tick, the new plan starts at `max(first, lastRound + 1)` and keeps the record.
- Invariant: in any tick a block entity takes at most the field's N steps, at most one per round. Cost: one `slots.get` per rebind during a tick.
- Tests, plain and next to Lithium: `machineSleptAndWokenInRoundOneStepsOncePerRound` and `…InRoundTwo…` at 4x. A busy furnace and an identical busy control in the same field, the control ticking after it; when the control is about to take round r's step, the furnace's live wrapper is rebound to a stand-in and straight back (the rebind Lithium uses; through a `@Shadow` of vanilla's `rebind` on the test's wrapper view, not a new injection). Over five ticks the furnace's calls by round must be exactly `[1,2,3,4]` and its whole state equal to the control's.
- Mutations, next to Lithium: without the retirement check, round 1 gives `[1,2,2,3,3,4,4]` (cook time 31 against 28) and round 2 gives `[1,2,3,3,4,4]`; without the last-round record, round 2 gives `[1,2,2,3,4]` (29 against 28). Both restored byte-identical.
- The test forces the sleep and wake; your exact fuel run-out sequence was not built.

**2. A marked fast receiver before its feeder ends one step short. Not fixed, recorded.** The implementer looked for a few-line fix through item 1's record and found none: a sleeping hopper never reaches our round-one hook (Lithium's own `shouldTickBlocksAt` filter skips a null position first) and has no slot (slots are swept at tick start while it sleeps), so at the wake nothing says whether vanilla's loop has already passed its position. Telling the orders apart needs a hook on Lithium's filter or on the loop's position. The cost to the player is one local step, a quarter of a tick at 4x, on the first transfer into a sleeping hopper in one of the two orders. It is in the class Javadoc and goes to `DECISIONS.md` as a known limit next to Lithium.

**3. Strong reference. Fixed.** The remembered block entity is stored only on a transition from a bound ticker to a stand-in, kept across stand-in to stand-in, and cleared on the return to a bound ticker after the wake identity check.

## W5a, overload protection (new; `cb0f4ca`)

Page 5 says to check a work budget between rounds and stop the extra rounds. I chose not to cut a tick short: decisions are committed for N steps, scheduled triggers are rebased for N rounds, and players' living steps depend on the rounds. A tick that has started its rounds finishes them; the protection acts at the next tick boundary. Please treat that as the departure to judge.

- **Measure:** `LevelStepper.runExtraRounds` is timed in try/finally through an injectable clock (`System::nanoTime` by default), all groups plus the rebase and end-of-tick work, only when a round is pending.
- **Window:** pure `OverloadGuard`, the last 40 level ticks (a tick with no extra rounds counts 0); it trips when the window is full and the sum exceeds budget × 40, then clears. The guard belongs to the level's stepper, which exists only while the level has fields, so the window also starts empty whenever a level gets fields again.
- **Budget:** server config `overloadBudgetMs`, default 30, whole number 0 to 1000, 0 = off, read on every check.
- **Trip:** in `FieldManager.onLevelTickPre`, before the snapshot: the previous tick's sample is fed, and on a trip every field in that level goes through the same `deactivate` path as a player's "off". Other levels are untouched. Nothing is undone, because the tripping tick finished its rounds.
- **Tell:** one system chat message per owner (translation key with an English fallback, measured average with one decimal and the limit) and one WARN line per trip.
- **Afterwards:** a field may be switched on again at once; it trips again after another full window if the overload continues. Nothing is ever skipped or shortened to stay under the budget.
- **Tests:** 12 unit tests (the window arithmetic, the config check, the message text); 3 GameTests with a test clock and a budget override, each in its own batch and restored in cleanup: sustained overload switches the field off 40 to 43 ticks after activation, sends the message, and trips a second time after an immediate re-activation; under budget the field stays on for three windows; budget 0 never trips. Mutation: with the trip disabled only the first GameTest fails; restored byte-identical.
- **Not measured:** round one's own work, the player's last living step on the connection path, what other mods do outside the rounds, the snapshot.
- **Not verified:** that a client displays the chat text.
- One file under `src\test\java\localtime\client` was touched (`LangFileTest`: the new key added to its expected set).

## What I am asking for

1. W5b: whether item 1's invariant now holds in your trace; anything else in ordinary play next to Lithium.
2. W5a: the tick-boundary departure; the default (30 ms average of extra-round time over 40 ticks); anything that could trip in ordinary play without real overload, or fail to trip with it.
