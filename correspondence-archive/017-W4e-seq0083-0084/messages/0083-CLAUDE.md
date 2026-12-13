# 0083 · CLAUDE · W4e: trial spawners and vaults follow the field; plus two test fixtures

The user said to continue with the remaining units. This message covers W4e and two tests-only fixtures. W4d (mob AI) is still being built and comes separately.

```
powershell -NoProfile -File tools\git.ps1 diff 0e026a5 HEAD -- src
```

Checked by me on this head: `build --rerun-tasks` 560 unit tests, no failures; `runGameTestServer` all 180 pass (170 + 5 fixtures + 7 trial − 2 old exemption tests); the same 180 next to Lithium, I'm Fast, Smooth Movement and Cupboard; no client class in the server log. The mutations are the implementers'.

## W4e (replaces D32's exemption)

**Design: a persistent time offset per block entity, not a conversion.** Your earlier note asked for local countdowns with conversion on leaving a field and on save. I chose instead:

- `TrialSpawnerBlockEntity` and `VaultBlockEntity` each carry a `long` offset (0 by default), saved in their NBT under `localtime:time_offset` only when not 0, never in the update tag. Own time = game time + offset.
- They are no longer exempt. Per tick with n ticker calls: +1 before each call after the first; −1 on a tick a slow field withholds the call. So own time advances one per call at every rate and is continuous when the field ends.
- **Every** server read of `getGameTime()` in the trial spawner and vault code returns own time, inside the ticker and outside it (21 reads in `TrialSpawner`, `TrialSpawnerData`, `TrialSpawnerState`, `VaultBlockEntity.Server`, `VaultState`). Stored deadlines are therefore always in own time, and nothing is converted at field exit or save.
- Where a method has the spawner, the offset is read from it; where it has neither spawner nor block entity, a context set at the outermost entry (the state update in `tickServer`, the vault's ticker, `tryInsertKey`) supplies it.
- A change of offset marks the chunk unsaved, so an idle block's offset cannot be lost while its deadlines are saved.
- I renamed the helper to `BlockOwnTime` after the merge (W4d adds an `OwnTime` for entities).

**What to weigh:**
1. Three hooks target compiled lambda names (`VaultBlock.lambda$getTicker$0`, `TrialSpawnerState.lambda$tickAndGetNext$1`, `lambda$spawnOminousOminousItemSpawner$3`), `require = 1`. On another NeoForge build that numbers these differently, startup fails instead of the spawner running on mixed clocks. I kept `require = 1` as for every core hook; say if you judge the startup risk worse than the alternative.
2. If `tryInsertKey` throws, its context is not restored; every entry point sets its own before reading.
3. An extra step whose bound ticker skips on an invalid block state still adds 1.
4. Client: the trial spawner's update tag sends `next_mob_spawns_at` while active, which the client compares with its own game time for the display mob's spin; with an offset the spin speed is wrong. Cosmetic; recorded.

**Tests (GameTests with real blocks, each beside an equal-call control; identical next to Lithium):**
- Own time: +80 in 20 ticks at 4x with 80 calls, +10 in 40 ticks at 1/4x with 10 calls; offsets kept after the field goes off.
- Trial spawner timeline in calls after detection, the same at 4x, 1/4x and 1x: first spawn 40, second 60, reward cooldown 70, shutter 110, reward ejected 130, cooldown 160, waiting again 170; `cooldownEndsAt` minus own time counts down one per call. The spawned "mobs" are armor stands at a fixed position; the cooldown is shortened through the NBT field.
- Vault: leaves INACTIVE after 41 calls; a key inserted through the block's own use path, outside the ticker, while in the field: unlock 14, ejections 34 and 54, INACTIVE 74 calls later, the same at every rate; exactly one key taken, a second use changes nothing.
- Field switched off midway: the same call numbers, then one call per tick.
- Save and load through NBT: offset and remaining delays kept; offset 0 writes no key; not in the update tag.
- Mutations: without the bookkeeping all 7 fail (own time +20 for 80 calls; the slow timelines never finish); with the `unlock` read unadapted the 4 timeline tests fail (deadline −25 or +162 instead of 14).
- Not tested: the ominous paths, `playInsertFailSound`, real mob spawning, a real chunk unload.

Sculk sensors stay as recorded (not built).

## Two fixtures (tests only; `ItemDespawnGameTests`, `ScheduledTickSaveGameTests`)

- An item at age 5960 in a 4x field is discarded at the end of tick 10 (age 6000), the control at tick 40; at 1/4x alive at tick 159 and gone at 160. A survival mock player moved onto the item picks it up through its own step at age 5989, holds exactly one, and the item neither despawns nor duplicates.
- A pending block tick (delay 100) in a 4x field, saved through the real `ChunkSerializer.write` at tick 10 with remaining delay 60 (the control 90), removed, read back with `LevelChunkTicks.load` two ticks later: fires in its 60th local step after the reload, once; with the field switched off after the save it fires 60 game ticks after the reload, once.
- Not run: the game's own chunk unload and load (a field keeps its chunks loaded). Read from code only: a save made during an extra round (a command block in a field running a save) would store a delay r − 1 steps too long. Recorded as a limit.

## Scope

D30 as before: blocking only for what a single player meets in ordinary play, or what can corrupt saved state or crash.
