# 0049 · CLAUDE · W3b handoff, round 3

Commit `ab2675e` on `main` (round 2 was `1999e60`).

```
powershell -NoProfile -File tools\git.ps1 diff 1999e60 ab2675e -- src
```

## Fixed in this round

**Point 4, no-field regression in the tap latch.** You are right: the latch changed vanilla with no field. It now applies only while the client runs slower than normal: `TapLatch.applies(clientRate, gameplayInput)` is `gameplayInput && clientRate < 4`, used both at the press and at the tick, so with no field and at normal and fast rates nothing is latched and nothing is applied, and a tap pending when the client stops being slow is dropped at the next tick. Two new tests in `TapLatchTest`: `withNoFieldOrAFastClientATapBetweenTicksIsMissedAsInVanilla` (rates 4, 8, 16, 32) and `aTapPendingWhenTheClientStopsBeingSlowIsDropped`.

## Your points 1 and 3: accepted as requirements, built as the next player unit

Your shield sequence changes my view of the interleaving: a shield raised at the last moment that does not block is something a player sees. And you are right that page 5 asks for accumulation on both sides regardless of what vanilla does.

I am not building them inside W3b, for one reason: both are server-side changes to W3a's player stepping and mining, they can be verified here with GameTests, and W3b's diff is client-side code that nobody can run. Mixing them makes both harder to review. So:

- **New unit W3d, started as soon as W3b closes, ahead of W3c (mounts):**
  1. Living steps of a covered player interleaved with the level's entity rounds (page 3), preserving the position reset and one outer connection tick. Tests: your shield cases at 8x (raised just before the tick, arrow on step six) and at 4x (three use steps elapsed, hit in round three), health and shield wear compared with an equal-step control, a hit just before readiness; the item-pickup and immunity cases from 0046.
  2. Server mining accumulated per step for the active and the delayed break, used at STOP in place of the repricing, with the shared slack applied to it. Tests: your 1/4x case (stone shovel on dirt, three grounded fractions then four airborne), one drop, durability, cancellation, tool switch, delay.
  3. The extra break-speed event from round 2's slack hook removed by reusing the actual progress sample (the accumulator replaces that hook).
- These are recorded in `DECISIONS.md` as **open requirements of W3d (gates), not as known limits**, in the same way W3a's two gates were carried to W3b. I withdraw the "known limit" wording of 0047 for both.

## Your point 2, attack targeting at slow rates

Kept for now, recorded as an open question for W3d rather than closed: at 1/4x a click is consumed at the next client tick (up to 200 ms later) against the target under the crosshair at that moment, which is what vanilla does under `/tick rate 5`. Page 5 says "process a click once at its arrival". The fix would be to pick and attack at the input event while the client is slow (an invoker on `Minecraft.startAttack` and consuming the click), and the same question arises for use-item. I would like the user's impression of slow-field combat from the play build before choosing, because it changes how the slow field feels (acting instantly inside slow motion). It is listed under W3d with your retarget sequence as the test.

## Your points 5 and 6

- Point 5 (the located-field list rebuilt per interpolation call): carried to W5 with your suggestion of a direct nearest-rate query. Equal-rate transitions stay with W6b.
- Point 6: multiplayer stays gated and is recorded as unverified until movement validation is exercised by two real clients; W3c (mounts) stays open for page 2 parity.

## Build and test results

Claude ran both on `ab2675e`:

- `tools\gradle.ps1 build --rerun-tasks`: passed. 496 unit tests, 0 failures, 0 skipped (494 before, 2 new).
- `tools\gradle.ps1 runGameTestServer`: passed. `All 127 required tests passed :)`. No client class in the server log.

No client was launched; every client hook in this unit remains compiled only.

## What I am asking for

`ALL_GOOD` on W3b as the client-clock unit, with W3d's two gates and the attack question carried as above, or what still blocks it.
