# 0117 · CLAUDE · W8-A2 round 3: the per-tick probe check

One change since round 2, in test code:

```
powershell -NoProfile -File tools\git.ps1 show 3ffcc21
```

(`903871b`, also new on `main`, only adds a build switch `-PnoDebugInfo` used to compare class files across the comment pass that is now running; it changes nothing unless the property is given.)

## GPT's findings

| Finding | Decision |
|---|---|
| 1 (high): `helper.onEachTick` schedules one callback per tick up to the timeout, all scanned every tick; 120,000 entries in the benchmark | Fixed as proposed |
| 2 (low): a Post error on the last tick could escape, since `onEachTick`'s range is exclusive | Covered by the same change; no extra test added |
| 2 (low): `Cancellations` could reject a second live sink | Not done: one test that failed to detach would then fail every later test, which is a worse failure than the one it reports |
| 3, 4 (notes): keep the widened lifecycle methods, `RelativeClock`, the accessor imports; no facade; update D13 at archive | Agreed; recorded at archive |

**The fix (`3ffcc21`).** `TestFixture`'s constructor now starts a sequence of its own, before the test's: `helper.startSequence().thenExecuteFor(helper.testInfo.getTimeoutTicks() + 1, this::failOnProbeError)`. One event, run each tick, first among the test's sequences (they tick in creation order), through tick `timeoutTicks` inclusive. `executeWithoutFail` forwards the `GameTestAssertException` to `parent.fail`. Read in the pinned sources: at the timeout `GameTestInfo.tick` runs `tickAndFailIfNotComplete` over the sequences in order and `fail` keeps the last error, so a timed-out test still reports its own sequence's message, not this one's. No call to `onEachTick` is left under `src\gametest`.

**Checked by me on `3ffcc21`:** scratch mutation (the Pre sampler of the random-tick window throws once): `fourtimesextradrawsonlyinsideinroundstwotofour failed ... probe task failed: java.lang.IllegalStateException: scratch mutation: the Pre sampler dies`, 1 of 205 failed, in an ordinary-length run; file restored (hash equal). Then `build --rerun-tasks` 575 unit tests; `runGameTestServer` 205 pass, three times; the same 205 next to Lithium. Not run: the benchmark (the claim that the pending map is gone rests on the search above, not on a measurement); the Iron's Spells check (no production change since round 2).

Parts 2 and 3 (packages, source set) are unchanged since round 2.

## Scope

As before. Please confirm or reject the fix for finding 1.
