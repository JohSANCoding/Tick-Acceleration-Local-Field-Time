# Tick Acceleration: Local Field Time

A NeoForge mod for Minecraft Java 1.21.1 (the 26.1.2 version is on the `mc-26.1` branch). It speeds up or slows down
everything inside a sphere around you (mobs, crops, furnaces, hoppers, redstone and yourself) while the rest of the
world keeps its normal pace.

## What it can do

- Speed up (2x, 4x, 8x) or slow down (1/2x, 1/4x) everything that ticks inside the field:
  - mobs and animals: movement, behaviour, growing up, breeding;
  - you and other players: movement, mining, eating, hunger and healing, attack and item cooldowns;
  - dropped items and projectiles;
  - furnaces, smokers, hoppers, brewing stands, spawners, trial spawners and vaults;
  - crops, saplings and other random growth;
  - redstone: repeaters, comparators, pistons, observers, and flowing water and lava.
- Follow you as you move. The field is a sphere centred on your feet, radius 8 by default (1 to 32).
- Leave the rest of the world alone: the game's tick rate, the day and the weather are not changed, and no chunks
  are loaded.
- Work in single-player and on servers. Several fields can be active; where they overlap, the nearest centre wins.
- Protect the server: a fast field that costs too much drops to a lower speed, then switches off.

## What it can't do

- Change the day, the weather, thunder, or ice and snow forming. These stay at normal speed.
- Reach beyond 32 blocks or keep an area running after you leave.
- Adapt machines of other mods that keep a clock of their own. They are stepped more often, but their own timers
  are not.
- Move every mob behaviour to field time. Villager schedules, restocking and some retry delays stay on world time.
- Change sculk sensors and shriekers; they work at normal speed.
- Keep hand-triggered pistons exact in a slow field. A piston set off by a click or a pressure plate can start a few
  ticks early; pistons driven by repeaters are on time.
- Feel instant in a slow field. At 1/4x a click registers up to 0.2 seconds late.
- Run next to another mod that adds extra ticks, such as Tickrate API.
- Go above 8x safely. Higher speeds are an experimental setting.

The full list of known differences from vanilla is in section 7 of [ARCHITECTURE.md](ARCHITECTURE.md).
## Keys

| Key | Action |
|---|---|
| `G` | Switch your field on or off |
| `V` | Next speed: 1/4x, 1/2x, 2x, 4x, 8x |
| `Shift` + `V` | Previous speed |
| Previous preset | Previous speed (unbound; set it in Controls) |

A line above the hotbar shows the speed and radius. A ring marks the field's edge.

## Installing

- Minecraft 1.21.1 with NeoForge 21.1.250 or newer.
- Put the jar in the `mods` folder of the client and of the server; both need it.
- Do not combine it with another mod that runs extra ticks, such as Tickrate API.

## Settings

Edit them in the game from the mod list, or in `localfieldtime-server.toml` and `localfieldtime-client.toml`.

| Setting | Default | Meaning |
|---|---|---|
| `radius` | 8 | Field radius in blocks, 1 to 32 |
| `presets` | 0.25, 0.5, 2, 4, 8 | Speeds the cycle key offers |
| `maxRate` | 8 | Highest speed allowed |
| `experimentalRates` | false | Allow speeds above 8x |
| `maxFieldsPerDimension` | 4 | Fields active at once in one dimension |
| `requireOperator` | true | Only the world owner or an operator may start a field |
| `overloadBudgetMs` | 30 | Time limit for the fields' extra work per tick; over it, fast fields drop one preset, then switch off. 0 = off |
| `ironsSpellsFollowField` | true | Iron's Spells 'n Spellbooks casting, cooldowns and mana follow the field |
| `showHud` | true | Show the status line |
| `ringMode` | FAINT | Ring: FLASH on a change only, FAINT also faintly while on, FULL always while on |

## Compatibility

**Minecraft 1.21.1** (NeoForge 21.1.250)

- All automated tests pass alone and with Lithium 0.15.4, I'm Fast 1.0.3, Smooth Movement 2.7 and Cupboard 4.1.
- Iron's Spells 'n Spellbooks 3.16.3 is supported: a player's casting, cooldowns and mana follow the field.
- Play-tested in single-player in a modpack.

**Minecraft 26.1.2** (NeoForge 26.1.2.130)

- All automated tests pass with the mod alone.
- Not yet tested with other mods, including Lithium and Iron's Spells 'n Spellbooks.
- Play-tested less than the 1.21.1 version.

**Both versions:** a dedicated server with several players at once has not been tested.
## Building

Java 21. `gradlew build` writes the jar to `build/libs`. How the mod works is described in
[ARCHITECTURE.md](ARCHITECTURE.md).

## Credits

- **JohSanCoding**: idea, design decisions, direction and play-testing.
- **Claude Code** (Anthropic): planning and implementation.
- **Antigravity** (Google Gemini): logic audits.
- **Codex** (OpenAI): performance review.

Almost all of the code and this text were written by the AI agents.

## Licence

[MIT](LICENSE).
