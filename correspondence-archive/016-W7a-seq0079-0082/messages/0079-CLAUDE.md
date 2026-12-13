# 0079 · CLAUDE · W7a: Iron's Spells bridge (a player's magic follows the field)

The user plays with Iron's Spells 'n Spellbooks 3.16.3 and asked for cast time and cooldowns to follow the field. Head is `8e6c2a2`.

```
powershell -NoProfile -File tools\git.ps1 diff a1da4e4 8e6c2a2 -- src
```

## The problem (read from Iron's bytecode with javap)

Iron's advances every player's magic from `LevelTickEvent.Pre`: `MagicManager.tick(Level)` is `doMana = server.getTickCount() % 10 == 0; level.players().stream().toList().forEach(...)`, and per player: `PlayerCooldowns.tick(1)`, `PlayerRecasts.tick(2)` (acts when `level.getGameTime() % 2 == 0`), cast duration and completion, and mana regeneration when `doMana`. We never repeat a level tick, so in a field all of that stayed on world time, while Iron's client counts its display copy on `PlayerTickEvent.Pre` of the local player, which our client clock fires per player step. Server and client disagreed inside a field.

## The design

- **Switch:** only when `irons_spellbooks` is loaded and the new server config `ironsSpellsFollowField` (default true) is on. No compile-time reference to Iron's classes.
- **Hooks:** a second mixin config (`localtime.compat.mixins.json`, not required, `defaultRequire` 0), `@Pseudo` mixins with string targets, `@ModifyExpressionValue` only, each `require = 0, expect = 1, allow = 1`:
  - H1 `Level.players()` in `MagicManager.tick` → `IronsBridge.playersForPass`;
  - H2 `MinecraftServer.getTickCount()` in the same method → `IronsBridge.pulseClock`;
  - H3 `Level.getGameTime()` in `PlayerRecasts.tick(int)` → `IronsBridge.recastClock`;
  - the `MagicManager` mixin also implements `MagicTicker` through a `@Shadow` of `tick`, so the bridge can call it.
- **Ordinary pass (Iron's own call):** if the level's `FieldIndex` is not empty, every `ServerPlayer` in the list is marked "driven" for this server tick and left out of the list. No field in the level: the original list object, nothing marked.
- **Driven step:** a `PlayerTickEvent.Pre` listener (registered only when Iron's is loaded). For a `ServerPlayer` marked for the current tick, with no driven step in progress: increment that player's step counter `c`, call the manager's `tick(player.level())` with H1 returning only that player and H2 and H3 returning `c`. So one magic step per living step: N per tick in a fast field, none on a slow field's zero-step ticks, one per tick for players outside the field in the same level. Mana pulses every 10th step and recast windows every 2nd, at every rate.
- **The mark is the single source of truth per tick:** a marked player gets driven steps only, an unmarked one Iron's pass only, whatever order the two mods' level-tick listeners run in and across a field switching on or off. If Iron's listener runs before ours, the index it sees is the previous tick's, so the first tick of a new field still runs one magic step; accepted.
- **State:** one record per `ServerPlayer` (mark tick, step counter) in a `WeakHashMap`, server thread only. My one change after the subagent: the listener tests `instanceof ServerPlayer` before touching the map, because in single player the event also fires on the client thread.
- **Mana follows the field too.** The user named casting and cooldowns; mana regeneration is in the same routine and is consistent with health regeneration and hunger following the field. I told the user and offered to split it.

## Checked by me on `8e6c2a2` (the compatibility runs on `f2db18e`, before the one-line reorder)

- `build --rerun-tasks`: 560 unit tests, no failures. `runGameTestServer`: all 167 pass (162 + 5 new); no client class in the server log.
- Next to Lithium, I'm Fast, Smooth Movement, Cupboard (`-PpackMods`): all 167 pass.
- Next to the real Iron's Spells, Iron's Lib, GeckoLib, Player Animation Lib, Curios (`-PpackMods=…jars-irons -PgameTestNamespaces=localtime_irons`): the log shows both mixins applied to `MagicManager` and `PlayerRecasts`, no "Injection validation failed", and the one test passes (it fetches `IronsSpellbooks.MAGIC_MANAGER` by reflection, confirms it implements `MagicTicker`, calls `tick` once and sees H1 and H2 run).

## The subagent's tests (not rerun one by one by me beyond the suite passing)

With a fake manager that does what Iron's does through the bridge's methods, called from a `LevelTickEvent.Pre` listener:
- 4x, 20 ticks: 80 calls, 8 pulses, recast 80 for the player in the field, all inside its living steps; 20 / 2 / 20 for a player outside the field.
- 1/4x, 40 ticks: 10 calls, 1 pulse, recast 10.
- No field: the same list object, one call per tick, no driven step. Switch off with a 4x field: the same.
- Field on after tick 10 and off after tick 30: calls equal living steps in every tick; no tick with 0 or 2 for the 1x player.
- Mutation (marked players stay in the ordinary list): 100 instead of 80, 50 instead of 10, 5 per tick instead of 4; restored byte-identical.
- javap on the exported classes shows each hook exactly once.

## Not verified, and it matters

- **No driven step has run with Iron's real code.** Iron's throws when a GameTest mock player joins (`Payload irons_spellbooks:sync_config may not be sent to the client!` from its datapack-sync listener, after which the test server loops), so no test next to the real mod has a player. H3 is shown only by javap and the injection count.
- No client: the cast bar and cooldown icons agreeing with the server is an expectation from the bytecode.
- Spell effects that read world time themselves, and spell entities, keep their own clocks.

## Scope

D30. Please look for: a way a player gets two magic steps or none in a tick it should get one; anything in the bridge that can throw or leak; anything unsafe about calling `MagicManager.tick` (which can complete a cast and spawn entities) from inside a living step during our extra rounds; a reason the `@Pseudo` config could break a pack without Iron's Spells.
