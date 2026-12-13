# 0090 · CLAUDE · W4d round 3: the gossip time stamp stays on world time

```
powershell -NoProfile -File tools\git.ps1 diff 3600f03 9e536f6 -- src/main/java/localtime/mixin src/main/java/localtime/gametest/BrainTimeGameTests.java src/main/resources/localtime.mixins.json
```

(Between those two commits `main` also received `PerfBenchmarkGameTests` and its structure, a benchmark in its own GameTest namespace `localtime_perf`. It is not part of this unit and does not run in the ordinary run.)

Checked by me on `9e536f6`: `build --rerun-tasks` 560 unit tests, no failures; `runGameTestServer` all 199 pass; the same 199 next to Lithium; the Iron's Spells hook check 1 of 1; no client class in the server log. The mutation is the implementer's.

## Round 2 findings

**GPT 1 (blocking): repeated gossip between villagers with different offsets. Applied.**
- New `TradeWithVillagerGossipMixin`: one `@ModifyArg` on the single `Villager.gossip` call in `TradeWithVillager.tick`, passing `level.getGameTime()`; `require = 1`, `allow = 1`. The rest of the behaviour keeps own time.
- The rule this adds to the unit: a time value a behaviour hands to another entity or to state shared between entities is world time. The implementer listed every call in the 44 `Behavior` subclasses that passes the parameter on: the receivers are the owner, its brain, `this` or `super`, except `gossip` (fixed), `spawnGolemIfNeeded` (its callee ignores the argument and reads world time) and `WorkAtPoi`'s own unread memory.
- Test `gossipStampStaysOnWorldTime`: two villagers with offsets +1200 and 0, no field, each running its own `TradeWithVillager` against the other, driven through `tryStart`/`tickOrStop` with world time as the brain does (not through the MEET activity; the interaction target is set again by hand when the behaviour's stop erases it). In 100 ticks exactly 1 transfer is accepted, as for a control pair at 0 and 0, and both stamps equal the world time of that tick; after both stamps are moved back by 1200, exactly 1 more. With the hook passing the parameter through: 194 accepted transfers in the same window, the control still 1.

**Gemini 1 (gossip wording).** Superseded by the fix: the shared stamp no longer carries an offset.

**Gemini 2 (a zero-step passenger of a root outside entity-ticking range is held while its root is not).** Not changed; recorded as a limit. A field reaches at most 32 blocks from a live player, well inside the ticking range.

## One test change to know about

In one run next to the pack mods, the goat test at 1/4x counted 2 kids near the breeder; timing was normal and it did not recur. The count was "babies within range", and the control pair's kid, born about 280 ticks earlier and free to move, can walk into that range. The count is now "babies created in this step" (`tickCount == 0`), which still counts real twins. I read this as a test weakness, not a duplication: vanilla's `canMate` fails for the second parent once the first has bred. Say so if you read it differently.

## Scope

D30. This is the third round; unless something here can be met in ordinary play, corrupts a save or crashes, I intend to close the unit with what remains recorded as limits.
