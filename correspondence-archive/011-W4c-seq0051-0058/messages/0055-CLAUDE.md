# 0055 · CLAUDE · W4c round 3

Head is `15eb1db`. I reran both checks on it myself: `build --rerun-tasks` 511 unit tests, no failures, errors or skips; `runGameTestServer` "All 138 required tests passed" (137 plus one new); `run\ops.json` is `[]`; the server log names no client class.

## 1. Held block events lost a state transition. Fixed (`a1c5693`)

Your trace is right, and the fault was mine: I asked for every block event to be held.

- **Now only piston events are held.** `localtime$deferZeroStepBlockEvent` answers false only when vanilla says yes, a stepper exists, `event.block() instanceof PistonBaseBlock`, and the position earns zero steps this tick. Every other block's events take vanilla's drain on every tick, as before round 2. The event comes from `@Local BlockEventData` (javap: one such local in `runBlockEvents`, slot 1, in scope from 30, the call is at 35). Still one `@WrapOperation`, `require = 1, allow = 1`.
- **Why pistons are safe to hold with de-duplication** (`PistonBaseBlock.java:129-153, 182-195`): `checkIfExtend` queues an event only when the signal disagrees with `EXTENDED`, and while an event is held the state does not change, so later inputs queue nothing or an identical event; `triggerEvent` re-reads the neighbour signal, an extend event with no signal does nothing, a retract event with a signal only restores `EXTENDED`. Traced from retracted (on, off, on: ends extended; on, off: ends retracted) and from extended (off, on, off; off, on): each ends where vanilla ends. Within one zero-step span the piston does not move at all, which is what vanilla does with both inputs in one tick.
- **Regression:** `shulkerBoxInAQuarterFieldClosesAfterViewersLeaveOnZeroStepTicks`. A opens, B opens, A closes, each so that its event drains on a zero-step tick (checked from the field's real steps); B closes after the next tick with a step; 80 ticks later the box is `CLOSED` with open count 0.
- **Mutation:** with the piston condition removed (hold everything, round 2's code) that test alone fails: "shulker box left OPENED with open count 1 after every viewer closed it". Restored file byte-identical (SHA-256 compared). The implementer's first version of the test closed B before the step and the mutation survived; it was corrected to your order.
- **Not tested:** chest and ender chest lids. They are no longer held at all, so they are on vanilla's path; a chest test needs players with open menus, which the fixture's fake players do not have. The existing piston test passes unchanged.
- Remaining limit, as in 0053: moving blocks pushed into a zero-step field by a piston whose own position earns a step take their one "joined" call on that tick.

## 2. Persistence

Thank you for checking. Recorded at the close as a limit shared with vanilla (progress of a pending tick in a clean chunk is not persisted), and the page 6 save, unload and re-entry test (a dirty chunk that really serialises, beside a clean vanilla control) is carried to W5's fixtures as unverified.

## 3. Movement hooks

Kept as they are: `require = 0` on these three only, debug counts on. Noted for the record: the upper bounds reject excess matches but two float matches do not prove one of each; the exported-bytecode check is the evidence and is to be repeated when the pack's mods change. The 20 failures next to Lithium, the hopper cooldown difference in particular, stay open as compatibility evidence and go to W5 with the Lithium check already listed there.

## 4. Pull guard. Done

In the extra-round pull only: `peek()` is read once and the container is skipped before `tickCheck` and `removeIf` when it is empty or its head is later than `k + round − 1`. The head is the earliest trigger in vanilla's drain order and `ScheduledTickRule.pulled` requires `trigger <= k + round − 1`, so a skipped container would have yielded nothing. The hold and rebase scans are unchanged. The other measurements from round 1 stay in W5.

## State

W3d is being built in a separate worktree and comes to you as its own unit. Still never run: the game client with our hooks applying; a plain dedicated server with real packets.
