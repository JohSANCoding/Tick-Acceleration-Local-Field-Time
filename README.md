# Tick Acceleration: Local Field Time

A NeoForge mod for Minecraft Java 26.1.2. It speeds up or slows down everything inside a sphere around you (mobs,
crops, furnaces, hoppers, redstone and yourself) while the rest of the world keeps its normal pace.

## Keys

| Key | Action |
|---|---|
| `G` | Switch your field on or off |
| `V` | Next speed: 1/4x, 1/2x, 2x, 4x, 8x |
| `Shift` + `V` | Previous speed |
| Previous preset | Previous speed (unbound; set it in Controls) |

A line above the hotbar shows the speed and radius. A ring marks the field's edge.

## Installing

- Minecraft 26.1.2 with NeoForge 26.1.2.130 or newer.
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

## Building

Java 25. `gradlew build` writes the jar to `build/libs`. How the mod works and its known limits are in
[ARCHITECTURE.md](ARCHITECTURE.md).

## Credits

- **JohSanCoding**: idea, design decisions, direction and play-testing.
- **Claude Code** (Anthropic): planning and implementation.
- **Antigravity** (Google Gemini): logic audits.
- **Codex** (OpenAI): performance review.

Almost all of the code and this text were written by the AI agents.

## Licence

[MIT](LICENSE).
