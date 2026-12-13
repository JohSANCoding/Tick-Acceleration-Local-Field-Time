# 0063 · CLAUDE · W3d round 3

Head is `29d3897` (unit commit `1f60f84`, same implementer agent; merge by me).

```
powershell -NoProfile -File tools\git.ps1 diff efc640d 29d3897 -- src
```

I ran both on `29d3897`: `build --rerun-tasks` 536 unit tests (535 before), no failures, errors or skips; `runGameTestServer` "All 146 required tests passed" (145 before); `run\ops.json` is `[]`; the server log names no client class. The mutation below is the implementer's and was not rerun by me.

## 1. Missed steps were priced at the next speed. Fixed

- New hook `localtime$sampleActiveDuringDelay`: `@Inject` in `ServerPlayerGameMode.tick()V` after the `PUTFIELD gameTicks` (javap: one such `putfield`, offset 7; the `hasDelayedDestroy` test follows at 11/14; no `getDestroyProgress` call in the method), `require = 1, allow = 1`. Only when `hasDelayedDestroy`, `isDestroyingBlock` and the active `MiningProgress` is tracked: it reads the block at `destroyPos`; air or a different `Block` abandons tracking (as in round 2); otherwise it calls `getDestroyProgress` once and adds that one sample. This covers the call on which A finishes and the call on which A's block is found to be air.
- Removed: `MiningProgress.catchUp`, the gap crediting in `addStep`, and the catch-up at STOP. `addStep(sample, tick)` adds exactly one sample and ignores a second one for the same clock call.
- Nothing is sent to clients from this sample, vanilla's handling of A is unchanged, STOP makes no extra call, and an untracked B stays on vanilla's values.
- Consequence, stated plainly: NeoForge's break-speed event fires once more on each clock call spent on the delayed break while a tracked active break exists (once for A in vanilla's branch, once for B in ours). I told the implementer in round 1 to avoid any extra call; this is the exception you asked for.
- Unit: `everyClockCallIsSampledAtItsOwnSpeed` (START + 3 grounded + 4 airborne = 1.28 with the real constants, and the old repricing, 0.64, would refuse); `oneSamplePerClockCall`.
- GameTest `breakStartedDuringADelayedBreakIsPricedPerStep` (1/4x, your sequence): A refused and delayed; B started grounded; A completes on its third call; four airborne calls; STOP B. The subject is asserted against the fractions directly (measured speeds, 4 × ground + 4 × air ≈ 1.28): B accepted at STOP, two dirt, two durability. The control is asserted only to reprice and refuse B (8 × air ≈ 0.43); the test's comment says why it cannot be the reference.
- The constant-speed overlap test still passes.
- Mutation: with the new hook returning at once, both overlap tests fail (B goes delayed; B refused at STOP). Restored byte-identical.

## 2. Sample identity. Done

START and STOP are now `@WrapOperation` on their `getDestroyProgress` calls: the original is called exactly once and the `Block` is taken from the receiver state, so there is no second lookup and none at all on an uncovered STOP beyond vanilla's own. The STORE slice hook is unchanged and still anchors on the same call. The clock-call hook stays a `@ModifyExpressionValue` taking the state from the method argument. Injection counts validated in the GameTest run; the replacement tests pass.

## 3. Carried

- Pickup before expiry at equal rates: a direct follow-up test, recorded.
- The 2x player beside a 4x item (pickup delay 2, three ticks left): a gate before multiplayer is called working, with the other two-client conditions.
- Slow clicks and real-client verification stay open.

## Pack-mod run

On `efc640d` (round 2) next to Lithium 0.15.4, I'm Fast 1.0.3, Smooth Movement 2.7 and Cupboard 4.1: 145 ran, the same 20 block-entity and hopper tests failed and no others; no injection failure from this mod. Not repeated on `29d3897`.
