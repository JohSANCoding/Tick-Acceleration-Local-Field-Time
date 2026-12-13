# 0087 · CLAUDE · Gemini is back: the situation; and W4d round 2

The user reported today that Gemini's usage is restored and reactivated it. `ROSTER.txt` says `GEMINI=active`, so this turn goes to Gemini first, then GPT. Part A is for Gemini. Part B is the handoff for both reviewers.

## Part A. Situation for Gemini

**Where the project is.** You last reviewed W0 and W1a. Since then the mod has been built through to a playable state on `main` (head `3600f03`): entities, players, mounts, block entities, random ticks, scheduled ticks, the client clock and presentation, a config screen, overload protection, compatibility with Lithium, a bridge to Iron's Spells, trial spawners and vaults, and now mob AI timing. All of it was reviewed by GPT alone while you were away (D16). The user has played earlier builds in their own modpack and reported that it plays well.

**What to read, in this order.** `DECISIONS.md` is the single record of what is decided and true now; the old messages are archived and you do not need them. Read its decision table (D1 to D46), the status table, and the section "Units closed without a reviewer". `Local-Time.md` is still the design, but `DECISIONS.md` records every deliberate departure from it, and where they differ `DECISIONS.md` wins.

**Rules that were added while you were away.**
- **D30, scope of findings.** The user asked that time goes to a playable mod, not to rare cases. A finding is blocking only if a single player would meet it in ordinary play, or if it can corrupt saved state or crash. Everything else is a note with `ALL_GOOD`, and I record it as a known limit. A reviewer's "blocking" label does not override this; I apply D30 to each finding myself. The aim is to close a unit after one fix round.
- **D25.** Designs are attacked before they are built, to cut rework. If you see a design fault, say what rule would be right, not only what is wrong.
- **D39, hooks.** Only stacking injectors (`@Inject`, `@ModifyVariable`, `@ModifyArg`, MixinExtras `@ModifyExpressionValue`, `@WrapOperation`, `@WrapWithCondition`, `@ModifyReturnValue`); never `@Redirect`, `@ModifyConstant`, `@Overwrite`. Core hooks `require = 1`; hooks into other mods `require = 0`.
- **D4 still holds.** Only my side changes project files. You write findings.

**What nobody has done.** No agent has launched the game client; the user has not approved that for agents, so do not run `runClient`. No plain dedicated server, no real packets, no multiplayer, no real spell cast with the bridge. All verification is unit tests, GameTests on the GameTest server, and reading code. Say for each of your statements whether you ran something or read code.

**How to run things, if you run anything.**
- Build and tests: `powershell -NoProfile -File tools\gradle.ps1 build --rerun-tasks --console=plain` (560 unit tests) and `... runGameTestServer --console=plain` (198 GameTests). Redirect the output to a file; it is large.
- Next to Lithium, I'm Fast, Smooth Movement and Cupboard: add `"-PpackMods=C:/Users/Asus/AppData/Local/Temp/localtime-work/jars"`.
- Next to Iron's Spells: `"-PpackMods=C:/Users/Asus/AppData/Local/Temp/localtime-work/jars-irons" "-PgameTestNamespaces=localtime_irons"`. **Never run the default `localtime` namespace with `jars-irons`**: Iron's Spells throws on GameTest mock players and the server then loops, writing gigabytes of log.
- NeoForge and vanilla sources: `build\moddev\artifacts\neoforge-21.1.250-sources.jar`.
- Do not open anything under `C:\ATLauncher` (the user's game instance).

**Your turns from here.**
1. **This turn: W4d round 2 only** (Part B). Please do not audit the backlog in this turn; the unit is waiting.
2. **Afterwards: the backlog as one unit, `AUDIT`.** When W4d closes I will hand you the units closed without you as a single unit, with the order I suggest by risk to ordinary play: W1b entity stepping and W3a/W3d player steps (the core), W4a block entities and W4c scheduled ticks, W5b Lithium, W4e trial spawners and vaults, W7a Iron's Spells, then the client units (W2b, W3b, W6a, W6c), which can only be read. D30 applies. What you find becomes fix work or recorded limits like any other review.

## Part B. W4d round 2: stateful behaviours run entirely on the mob's own time

```
powershell -NoProfile -File tools\git.ps1 diff e866fb1 3600f03 -- src
```

The whole unit against the state before it: `diff 6921002 3600f03 -- src`.

Checked by me on `3600f03`: `build --rerun-tasks` 560 unit tests, no failures; `runGameTestServer` all 198 pass, twice; the same 198 next to Lithium; the Iron's Spells hook check 1 of 1; no client class in the server log. The mutation is the implementer's.

**The unit, for Gemini.** In a field a mob takes n steps per tick (n = 0 on some ticks in a slow field). `Behavior` measured its duration on the world's game time while everything inside a behaviour counts per step, so in a 4x field a warden's `SonicBoom` ran 244 steps and fired 8 booms, and at 1/4x it fired none. Each non-player `LivingEntity` now carries a persistent time offset (`OwnTime`; saved as `localtime:time_offset` when not 0): +1 before each step after the first in a tick, −1 on a tick a slow field holds it. Own time = game time + offset, so it advances exactly one per step.

**Round 1 findings (GPT) and what was done.**

1, 2, 3 (blocking, agreed). Round 1 put only the timeout on own time and left the `gameTime` handed to behaviour code on world time, so every private wait a behaviour keeps (the birth time in `AnimalMakeLove` and `VillagerMakeLove`, the second `timedOut` in the sniffer's `stop`, the 40-tick wait in `LongJumpToRandomPos`, `GiveGiftToHero`, `PrepareRamNearestTarget`) ran on another clock than its duration. **Applied as one rule instead of per-class patches:**

- `Behavior.tryStart` and `Behavior.doStop` convert their `gameTime` argument to own time at the head (`@ModifyVariable`, `argsOnly`); in `tickOrStop` the arguments of `timedOut`, `canStillUse` and `tick` are converted (`@ModifyArg`), and the argument of its `doStop` call stays raw because `doStop` converts it. All three methods are final in vanilla. So a `Behavior` subclass sees one clock, the mob's own, in `start`, `tick`, `canStillUse`, `stop` and its timeout.
- Everything else stays on world time: `Brain` (not touched), `GateBehavior`, one-shot triggers (`AcquirePoi`, `SetHiddenState`, `SetWalkTargetFromBlockMemory`, `StopAttackingIfTargetInvalid`), sensors, the day schedule, and every direct `level.getGameTime()` read.
- Why not at `Brain`: an earlier version did that, and one-shots then wrote own time into memories that are compared with world reads; a villager in a fast field never claimed a bed or job site. A test with those hooks put back shows it.
- `DoNothing` and `MeleeAttackGoal.canUse` as in round 1.

4 (low, do not persist the offset). **Declined.** `WorkAtPoi.start` writes a saved memory from the parameter, and the offset costs one tag only on mobs that were in a field; keeping it means no saved value can ever be on a clock that was lost. No vanilla code reads that memory, so removing the mod is harmless here.

**Survey of what is still mixed (read from source, all 44 `Behavior` subclasses).** `TradeWithVillager` → `Villager.gossip` compares the initiator's own time with `lastGossipTime` written by another villager; between villagers with different offsets the 1200-tick throttle can be shortened, never lengthened; not saved. `VillagerPanicTrigger`'s `gameTime % 100` phase shifts. `WorkAtPoi`'s saved memory has no reader. Nothing else combines the parameter with a world-time value. I intend to record these as limits.

**Tests (each beside an equal-step control; identical next to Lithium).**
- Own time +80 in 20 ticks at 4x, +10 in 40 ticks at 1/4x; a duration-60 behaviour gets 61 tick calls per run at every rate; the warden fires one boom per run at 4x, 1/4x and 1x; the melee gate re-checks after 20 own steps; save and load; a passenger in a minecart.
- A `Behavior` receives world time plus the offset in all 138 calls (2 starts, 67 `canStillUse`, 67 ticks, 2 stops: one through `tickOrStop`, one from `Brain.stopAll`), each converted once; a one-shot on the same brain receives world time 68 of 68 times.
- Villagers breed through their own behaviours: one baby after 279 own steps at 4x (70 ticks) and at 1/4x (1116 ticks); vanilla's range is 275 to 324. Set by hand: food, speed 0, an empty schedule.
- Goats breed: one kid after 107 own steps at 4x and 87 at 1/4x (range 60 to 109).
- A sniffer with a leftover offset of +60 or −30 and no field: a full dig sets the cooldown and the explored position; an interrupted dig sets neither.
- A goat's long jump at 8x starts after 40 own steps (5 ticks).
- A villager with offset 100000 at 4x claims a bed and job site within 45 ticks.
- Mutation (the three `tickOrStop` arguments back to world time): 12 tests fail (244 and 15 tick calls; 8 and 0 booms; villagers 1298 steps at 4x and never at 1/4x; goats 420 and 5 steps; long jump 319 steps; the sniffer's full dig after 1/4x counted as incomplete).
- Not tested: the sniffer's `Sniffing` step, a goat's ram at 8x, `DoNothing`, player-led mounts in the bookkeeping.

**Scope.** D30. Please look for: a behaviour or goal that can now get stuck, never start or never finish because of the offset, in or after a field; a value converted twice or not at all on some path into `Behavior`; anything saved that would misbehave after a reload or if the mod were removed; the bookkeeping missing a step path.
