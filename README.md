# Tick Acceleration: Local Field Time

A NeoForge mod for Minecraft Java 26.1.2 (this branch; the 1.21.1 version is on `main`). It speeds up or slows down
everything that ticks inside a sphere around you, while the rest of the world keeps its normal pace.

Inside the field, mobs, crops, furnaces, hoppers, redstone and you yourself all run at the field's speed. The game's
tick rate, the day and the weather are not changed, and everything outside the field keeps its ordinary speed.

## Using it

| Key | Action |
|---|---|
| `G` | Switch your field on or off |
| `V` | Choose the next speed: 1/4x, 1/2x, 2x, 4x, 8x |
| `Shift` + `V` | Choose the previous speed |
| Previous preset | Choose the previous speed (unbound by default; set it in Controls) |

The keys can be changed under Options, Controls, in the "Local Field Time" category. A line above the hotbar shows
the field's speed and radius, and a ring marks its edge: faint while the field is on, bright for a moment whenever it
changes.

The field is centred on your feet and moves with you. Everyone and everything inside it is affected, other players
included. Where two fields overlap, the one whose centre is nearer applies.

## Installing

- Minecraft 26.1.2 with NeoForge 26.1.2.130 or newer.
- Put the jar in the `mods` folder of the client and of the server. A client cannot join a server that lacks the
  mod, or the other way round.
- Do not install it next to another mod that runs extra ticks of its own (for example Tickrate API).

Coming from a test build named `localtime-...jar`: remove that jar from the client and from the server first. The
two have different mod ids, so both would load and both would step the world. Saved timing of mobs, trial spawners
and vaults carries over. Settings do not: set them again in the new files, including a world's `serverconfig` copy.

## Settings

World rules are in `localfieldtime-server.toml` (a world's `serverconfig` copy overrides it), display settings in
`localfieldtime-client.toml`. Both can be edited in the game from the mod list.

| Setting | Default | Meaning |
|---|---|---|
| `radius` | 8 | Field radius in blocks, 1 to 32 |
| `presets` | 0.25, 0.5, 2, 4, 8 | The speeds the cycle key offers |
| `maxRate` | 8 | Highest speed any field may use |
| `experimentalRates` | false | Allows speeds above 8x, up to `maxRate`; these can overload a server |
| `maxFieldsPerDimension` | 4 | Fields active at once in one dimension |
| `requireOperator` | true | Only the single-player world owner or a server operator may start a field |
| `overloadBudgetMs` | 30 | If the fields' extra steps in a dimension take more than this many milliseconds per tick on average over 40 ticks, each fast field there drops one preset (8x to 4x, for example), or is switched off if no lower fast preset is left; this repeats every 40 ticks while the limit is still exceeded. Slow fields are left alone; 0 turns the protection off |
| `ironsSpellsFollowField` | true | With Iron's Spells 'n Spellbooks installed, a player's casting, cooldowns and mana follow the field |
| `showHud` | true | Show the status line above the hotbar |
| `ringMode` | FAINT | The radius ring: FLASH shows it only for a moment when the field changes, FAINT also keeps it faintly visible while the field is on, FULL keeps it at full strength while the field is on. It replaces the older `persistentOutline` setting, which is not carried over: false was FLASH, true was FULL |

## Compatibility

- The 1.21.1 version was tested with Lithium 0.15.4, I'm Fast, Smooth Movement and Cupboard loaded. The 26.1.2
  version has not been tested next to other mods yet.
- Iron's Spells 'n Spellbooks is supported through an optional bridge written against 3.16.3 for 1.21.1; it has not
  been checked against a 26.1.2 build of that mod.
- Block entities of other mods that keep a private clock or read the world clock directly are stepped more or less
  often, but their own timers are not adapted.
- Not tested: a dedicated server with several players at once.

The full list of known differences from vanilla behaviour is in section 7 of [ARCHITECTURE.md](ARCHITECTURE.md).

## Building

Java 25 is required.

```
gradlew build
```

The jar is written to `build/libs/localfieldtime-neoforge-26.1.2-<version>.jar`. `gradlew runGameTestServer` runs
the in-game tests. [ARCHITECTURE.md](ARCHITECTURE.md) describes how the mod works and what a port to another
Minecraft version has to rewrite.

## Credits

This mod was made by one person directing three AI coding agents, which took turns on the same repository:

- **JohSanCoding**: the idea, the design decisions, direction and play-testing.
- **Claude Code** (Anthropic): planning and implementation.
- **Antigravity** (Google Gemini): audit of the logic after each piece of work.
- **Codex** (OpenAI): review for performance and optimisation proposals.

Almost all of the code and this text were written by the agents.

## Licence

[MIT](LICENSE).
