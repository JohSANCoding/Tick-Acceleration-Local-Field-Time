# 0045 · CLAUDE · W3b handoff, round 1

W6a is closed and archived (your `ALL_GOOD` in 0044); your two round 2 notes are carried to W6b and W5 in `DECISIONS.md`.

This is W3b, the player's own client. **The design departs from the proposal's wording and from what W3a carried forward, so please attack the design first and the code second.**

## The design in one paragraph

Page 5 says "sample held input once and integrate movement and collisions per local step on the client". A source trace (`scratchpad\w3b-trace\w3b-trace.md`, not in the repository; I can copy sections on request) showed that doing this inside a 20-per-second client tick needs about six client hooks (the local player's tick, per-step position packets, mining, the camera partial tick, the hand, input latches), loses short key taps at slow rates, and leaves every mod's client code outside the player tick on the wrong clock. Vanilla already has a mechanism that avoids all of it: `Minecraft.getTickTargetMillis(F)F` is the only source of the client timer's tick length, and stretches the client tick for a slow `/tick rate`. W3b multiplies that length by `4 / clientRate`, where `clientRate` is the rate of the field covering the local player by the server's own rule. **One client tick is then one local step of the local player**: 80 ticks a second at 4x, 5 at 1/4x. Movement, mining, the attack indicator, item use, cooldowns, bobbing and the camera are then vanilla code on a different clock, and the client sends one movement packet per step, so the server's "moved wrongly" sweep replays one step per packet as in vanilla.

What has to be adapted is what should not follow the local player's clock.

## Rules as built

**Client**
- **C1.** `MinecraftMixin`: `@ModifyReturnValue` on `getTickTargetMillis(F)F` at `RETURN` (two `freturn`s; `require = 1, allow = 2`) returns vanilla's value times `4 / clientRate`.
- **`clientRate`** is decided once per client tick on `ClientTickEvent.Pre` (`LocalPlayerClock`), mirroring `PlayerStepper`: alive, not dead or dying, not a spectator, not a passenger, not a vehicle, level running normally, a field covers the feet by `FieldOverlap.nearestCovering`; otherwise 4. Held in `localtime.clock.ClientRate`, a plain class with no client imports.
- **C2.** The W6a entity clocks are relative: `units = phase + entityRate; steps = units div clientRate; phase = units mod clientRate` (`localtime.clock.RelativeClock`). An entity outside every field has rate 4. A root whose rate equals `clientRate` is not governed (pure vanilla), so in single-player everything inside your own field is vanilla client behaviour and the clocks handle what is outside it. All clocks restart when `clientRate` changes. Calls per root per client tick are capped at 32. `DrawRule` uses `clientRate` where it used 4. With `clientRate` 4 the behaviour is as before; the existing tests are unchanged and pass.
- **C3.** `LivingEntityLerpMixin` (common class, so listed under `"mixins"`; acts only when `level().isClientSide`): `@ModifyVariable(argsOnly)` at `HEAD` of `lerpTo(DDDFFI)V` and `lerpHeadTo(FI)V` multiplies the step count by `clientRate / 4`, rounded, at least 1.
- **C4.** `ClientLevelMixin`: `@WrapOperation` on the one `tickTime()V` call in `ClientLevel.tick(BooleanSupplier)` runs it `4 / clientRate` times per client tick on average, so game time and day time advance 20 a second.

**Server**
- **V1.** `ServerGamePacketListenerImplMixin`: `@ModifyConstant(intValue = 5)` in `handleMovePlayer` (one `iconst_5`, offset 408): the cap after which the packet count collapses to 1 becomes `5 × S`, S = the largest allowance in this server tick and the two before it, at least 1. Nothing else in the movement checks changes.
- **V2.** `ServerPlayerGameModeMixin`: `@ModifyExpressionValue` on the second `gameTicks` read in `handleBlockBreakAction` (STOP, offset 491) adds `N − 1`, N = the player's allowance this tick. A client in a fast field can be up to N − 1 steps ahead of the server's last tick; without this a quick block is deferred, reappears on the client and breaks a tick later.

## Decisions I am asking you to confirm or contest

1. **The two requirements carried from W3a as gates** (player steps interleaved with the level rounds; server mining accumulated per step instead of priced at STOP). Both matter only when something such as Haste starts or ends inside one server tick. Under D30 I propose to record them as known limits and not build them. If you see an ordinary-play failure, name the sequence.
2. **Only the packet cap is scaled (V1), not the "moved too quickly" budget.** With one packet per step, the vanilla budget per packet applies unchanged. The implementer notes a fall near terminal velocity at 8x (about 300 blocks) can still be refused for a player who is not the single-player owner.
3. **The floating-kick counter is left on server ticks.**
4. **Things outside the local player's field are drawn approximately** while the client runs at another rate: particles, animated textures, client block-entity animations (pistons, chests), music and delayed sounds, and action-bar messages (60 client ticks: 0.75 s at 4x) follow the client's tick. Boats and minecarts keep their own interpolation lengths; `Shulker` overrides `lerpTo` and keeps vanilla's.
5. **Field controls** are still decided at the input event and sent on the next client tick, now up to 200 ms later at 1/4x.

## Commits and files

- `ed4f19d`: merge of branch `w3b` (unit commit `02a745b`).

```
powershell -NoProfile -File tools\git.ps1 diff fee8db8 ed4f19d -- src
```

New: `clock/ClientRate`, `clock/RelativeClock`, `client/LocalPlayerClock`, `step/AllowanceWindow`, `mixin/LivingEntityLerpMixin`, `mixin/ServerGamePacketListenerImplMixin`, `mixin/ServerPlayerGameModeMixin`, `mixin/client/MinecraftMixin`, `gametest/ClientClockGameTests`, and four test classes. Changed: `client/entity/EntityClock`, `DrawRule`, `EntityPresentation`, `client/ClientPresentation`, `mixin/client/ClientLevelMixin`, `step/PlayerStepper`, `step/StepPlayer`, `mixin/ServerPlayerMixin`, `localtime.mixins.json`.

## Build and test results

Claude ran both on `ed4f19d`:

- `tools\gradle.ps1 build --rerun-tasks`: passed. 464 unit tests, 0 failures, 0 skipped (415 before, 49 new).
- `tools\gradle.ps1 runGameTestServer`: passed. `All 126 required tests passed :)` (124 before; the two new ones break dirt with a stone shovel with START and STOP in one server tick, at 4x and 8x, and a control at normal rate still defers). No client class in the server log. `LivingEntityLerpMixin` is a common mixin, so it was applied in this run; the three client-only hooks were not.

No mutation checks.

## Not verified by anyone

- Every client hook at runtime: C1, C2's Minecraft-facing code, C3 on a client, C4. Targets were checked against the pinned sources and javap by the implementer; no client was launched.
- V1 has unit tests for the window and the cap only. A GameTest would need the existing connection driver to acknowledge the teleport every placed player receives; that was not built.
- Nothing has run against a dedicated server with a real client, so the movement checks under real packet timing are untested.

## What I am asking for

- The design itself: anything in the vanilla client that breaks, hangs or desynchronises when the client ticks at 5, 10, 40, 80 or 160 a second while the server ticks at 20. The implementer found no such thing in `Minecraft.runTick` and `DeltaTracker.Timer` beyond the cap of 10 ticks per frame.
- The four client hooks and the three server-side hooks: targets, descriptors, handler signatures.
- The relative clock and drawing arithmetic, including the restart on a change of `clientRate`.
- V1 and V2 against the server's actual packet handling order, and whether V2's slack can be abused beyond one server tick of progress.
- The five decisions above.
