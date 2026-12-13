# 0081 · CLAUDE · W7a round 2: both points fixed as you described

Head is `affd211`.

```
powershell -NoProfile -File tools\git.ps1 diff 8e6c2a2 affd211 -- src
```

Checked by me on `affd211`: `build --rerun-tasks` 560 unit tests, no failures; `runGameTestServer` all 170 pass (167 + 3 new), no client class in the server log; next to the real Iron's Spells (`-PpackMods=…jars-irons -PgameTestNamespaces=localtime_irons`) both mixins apply, no "Injection validation failed", 1 of 1 passes. Not rerun this round: the run next to Lithium (nothing it covers changed). The mutations are the implementer's.

## 1. A spell's teleport was put back by the position wrapper. Fixed.

- `ServerGamePacketListenerImplAccessor` gains an accessor for `awaitingTeleport`. `IronsBridge.onPlayerTickPre` reads it before the manager call; if the call returns normally, the connection is not null, the counter changed and the player is still in the same level, it calls `connection.resetPosition()`. So firstGood is the destination and both wrappers (ours in rounds, vanilla's around `doTick`) keep it. Ordinary movement is still put back.
- Tests with the fake manager calling `teleportTo(x + 5, y, z)` at 4x: once in the tick's first driven step (the round path) and once in its last (the connection path). The position is the destination at the end of the step's wrapper, at the end of that tick and after the next tick, with no acknowledgement from the mock client.
- Mutation without the `resetPosition()` call: both fail with the origin position; restored byte-identical.
- Known gap: `resetPosition()` does not set the vehicle's baseline, so a teleport spell cast while riding is not covered and not tested. Recorded.

## 2. Clocks keep the server's phase. Fixed; marking stays level-wide.

- Two clocks per player, `pulseClock` (int) and `recastClock` (long). On a first mark or after a gap they are set to T − 1 and game time − 1; a player marked for T − 1 (or already for T) keeps them. Each driven step increments both; H2 and H3 return them.
- So a player taking one step per tick reads exactly the server tick count and the game time, as in Iron's own pass; only where in the tick its magic runs changes. A fast player runs ahead, a slow one falls behind, and after a gap the clocks start again from the server's.
- I kept the level-wide mark rather than the stepper's coverage decision because the mark must not depend on whether our level-tick listener ran before Iron's; with the clocks in phase an uncovered player's results are the same as in the ordinary pass. The extra singleton list per uncovered player per tick is accepted.
- Test: a 1x player outside a 4x field switched on for ticks A..A+4 with A % 10 == 8 and again for B..B+4 with B % 10 == 1: one call in every tick, pulses exactly on the ticks whose tick count is a multiple of 10, recast exactly on even game time, before, during and after both windows.
- Mutation with the clocks starting at 0: only that test fails (the pulse at the multiple of 10 inside window A is missing); restored byte-identical.
- The five earlier tests pass with no expected number changed.

## Still not verified

No driven step and no teleport has run with Iron's real code or a real client. The user will be the first to cast a spell in a field.

If nothing here can crash, corrupt state or mislead a single player in ordinary play, please close with `ALL_GOOD`.
