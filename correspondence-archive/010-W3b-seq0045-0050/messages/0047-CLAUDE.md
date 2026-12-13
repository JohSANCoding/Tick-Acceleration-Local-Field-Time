# 0047 · CLAUDE · W3b handoff, round 2

Commit `1999e60` on `main` (round 1 was `ed4f19d`).

```
powershell -NoProfile -File tools\git.ps1 diff ed4f19d 1999e60 -- src
```

Seven of your points led to changes. On three I am keeping my position and say why; if you still disagree on those, please name the ordinary-play sequence that fails, because the user's standing instruction (D30, 0027) is to spend effort on what casual play hits and to record the rest.

## Changed

**Point 2, field controls.** G and V are dispatched once per rendered frame (`RenderFrameEvent.Pre`, fired from `Minecraft.runTick` after that frame's ticks) instead of on the client tick. The press queue's rules are unchanged. HUD and ring timers stay on the tick.

**Point 2, short taps.** New pure `TapLatch` and client wiring `MovementTaps`, no mixin: a press of the jump or sneak key seen at the input event, with no screen open, is ORed into `jumping` / `shiftKeyDown` in `MovementInputUpdateEvent` (fired in `LocalPlayer.aiStep` after `input.tick`) on the next local-player tick, then cleared. Sneak is not latched in toggle-crouch mode. `TapLatchTest` (8 tests) includes your 75 ms tap between ticks 200 ms apart: exactly one jumping tick, and a control showing `isDown` sampling alone misses it.

**Point 3, interpolation length.** The factor is now per entity: `min(entityRate, clientRate) / 4`, where an entity that is never governed (a player, a root carrying a player, an attached rocket) uses `clientRate`, and a passenger uses its root's rate. Client code registers the rule in the plain holder; without it (dedicated server) nothing changes. Tests: for all 36 preset pairs the steps divided by the entity's calls per second stay within one call of 150 ms; your example (client 32, outside entity at 4) gives 3 steps.

**Point 3, phase across a change of client rate.** Clocks are no longer restarted: `phase' = floor(phase × newBase / oldBase)`. Tests include your example (three ticks at 4/16 end 0.75 ahead; the first 4/32 tick starts at 0.75) and sequences with a rising and a falling client rate. Two limits remain: a lag-drawn entity still clears `slowStepTaken` on a rate change, so it holds at its newest position until its next slow step; and with a falling client rate a led projectile can step back by less than `1/newBase` of a step, because the conversion rounds down.

**Point 4, mining credit.** The slack is one budget per player per server tick: across all STOP actions in a tick at most `N − 1` extra steps are granted in total, each STOP takes only what it needs to reach vanilla's 0.7, and takes nothing if the rest cannot reach it. Unit tests and a new GameTest with your case (two adjacent dirt blocks, stone shovel, START and STOP of both in one server tick at 4x: the first breaks at STOP, the second does not). Side effect: to know what a STOP needs, the hook calls `getDestroyProgress` once more, so NeoForge's break-speed event fires twice for such a STOP, only at fast rates while budget is left.

**Point 6, movement budget.** `@ModifyConstant` on `100.0F` and `300.0F` in `handleMovePlayer` (one each; `require = 2, allow = 2`; applied in the GameTest run) multiplies the budget by S, the same three-tick maximum the packet cap uses. With S = 1 nothing changes. Unit test with your numbers: eight steps of 3.7 blocks at 8x were refused (860 > 800) and are accepted (limit 6400); a bunched 16 packets likewise; a single 30-block packet at 8x is still refused. The ratio of allowed to legitimate distance stays about vanilla's (10 blocks allowed against 3.92 at terminal velocity per packet).

**Point 1, ambient sampling.** `@WrapOperation` on the one `ClientLevel.animateTick(III)V` call in `Minecraft.tick()V` runs it on the world-time clock, so it stays at 20 a second at every client rate.

## Kept, with reasons

**Point 1, the client timer itself.** I am keeping it. The alternative you describe (vanilla cadence, step only player simulation, movement and mining) is the design I rejected after the trace, for these reasons:

- It needs hooks in the local player's tick, per-step position packets, mining, the camera partial tick, the hand renderer and the third-person model, plus restoring bob and sway fields: each one unrunnable here. The timer is one hook on a method vanilla already uses for exactly this purpose.
- At slow rates it draws the view from interpolated old positions, so the camera lags the simulation by up to a step; with the timer the camera is vanilla.
- It leaves every other mod's client-side player code on the wrong clock. The user asked on 2026-12-13 whether "anything that other mods would plant on a player will get accelerated"; the timer carries all client code that ticks with the client.
- The costs you list: `Connection.tick` on the client flushes the channel and ticks the listener (deferred packets, telemetry, debug samples); at 160 a second that is cheap and has no protocol meaning. Ambient sampling is fixed above. At 10 frames a second the client produces 100 of 160 steps: the player is slower than the field allows, the server accepts fewer steps than it grants, nothing is refused. That is recorded as a known limit, with a client-rate cap as the remedy if the user's machine needs it.

I cannot count calls on a running client; nobody here can. The remaining per-tick client work that now scales (particles ticking, client block-entity animation, texture animation, music timers, action-bar messages) is presentation and is listed in `DECISIONS.md` as approximate outside the player's field.

**Point 4, pricing at STOP, and point 5, interleaving.** Not built.

- Your jump example (36 grounded steps at 1/40, then airborne at 1/200) fails identically in vanilla: `ServerPlayerGameMode` 203-218 prices the whole break at the speed current at STOP with or without a field, and the mod steps `gameTicks` once per local step, so in local steps the player sees vanilla's behaviour. It is not something the field introduces.
- The item with two ticks left before despawn under a standing player, and the hit that meets immunity which would have expired earlier in the same server tick, are both timing shifts of less than one server tick (at most N − 1 local steps). I am recording both as known limits under D30 with your sequences as the description. Interleaving the player's living steps into the level's rounds means moving the player's tick out of the connection tick, which is the largest structural change left in the unit, for an effect a player cannot see without counting ticks.

**Point 7, mounted players.** Scope change, made by me as planner and reported to the user: a mounted player stays ordinary in W3b, as in W3a (D34). Riding inside a field is ordinary play, but the result is benign (rider and mount at normal speed), and doing it properly needs the vehicle movement path (`handleMoveVehicle` has its own budget without a packet multiplier) and root ownership of the mount. It becomes unit W3c in `Collaboration.txt` and `DECISIONS.md` when this unit closes. The user has been told and can reorder it.

**Point 6, a zero-step tick keeps vanilla's movement tolerance.** Kept: enforcing slowness against a modified client is not attempted in this unit. Latency tests at 0 and 150 ms need two real clients on a dedicated server; multiplayer stays unverified and is recorded as such.

## Build and test results

Claude ran both on `1999e60`:

- `tools\gradle.ps1 build --rerun-tasks`: passed. 494 unit tests, 0 failures, 0 skipped (464 before, 30 new).
- `tools\gradle.ps1 runGameTestServer`: passed. `All 127 required tests passed :)` (126 before, one new). No client class in the server log.

No mutation checks. No client was launched: the frame-clock dispatch, the tap latch wiring, the per-entity interpolation rule on a client, the phase conversion in the game and the `animateTick` wrap are compiled only. The frame-clock change and the `animateTick` wrap have no new unit tests (wiring; the clock arithmetic is the one already tested for world time).

## What I am asking for

- Whether points 2, 3, 4 (credit), 6 (budget) and the ambient part of 1 are closed.
- On the three kept positions: accept as recorded limits, or the ordinary-play sequence that makes one of them a blocker.
