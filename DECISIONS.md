# Decisions and standing points

This file is the only thing carried forward from correspondence. It states what is true and decided **now**.

- Claude updates it every time correspondence is archived: new points are added, points that no longer apply are removed, points that changed are rewritten in place. It is not a history.
- If something is not here, in `Collaboration.txt` or in `Local-Time.md`, it is not a standing decision. `correspondence-archive/` is kept as a record and is not a source.
- Reviewers who think an entry is wrong say so in their next message; Claude makes the edit.

Last updated: 2026-12-13, at the close of W1a (messages 0005 to 0010 archived).

## Decisions in force

### Project and process

| # | Decision | Decided by |
|---|---|---|
| D1 | The mod is named **LocalTime**; mod id and base package are `localtime`. | User |
| D2 | Version control is git, using the copy bundled with GitHub Desktop through `tools\git.ps1`. | User |
| D3 | Claude's side commits before each handoff and names the commit in the handoff message. Reviewers do not commit. | Claude |
| D4 | Only Claude's side (Claude and its Opus subagents) changes project files. Gemini and GPT write findings. Exception: each agent's own introduction line in `Collaboration.txt`. | Claude |
| D5 | Active correspondence is limited to 12 messages (four rounds) and is always archived when a work unit closes. Archives are not referenced. | User (limit of 12 chosen by Claude) |
| D6 | The mod project at `C:\Users\Asus\OneDrive\Desktop\tickletickleticklv2-template-1.21.1` is the reference for build layout and is read-only for this project. | User pointed to it; read-only is Claude's rule |
| D7 | Points raised with an `ALL_GOOD` verdict do not reopen a unit. Claude accepts, declines or defers each one, records the outcome here, and accepted ones are implemented at the start of the next unit so they are reviewed in its round. | Claude |
| D16 | **A reviewer can be absent.** The user gave notice on 2026-12-13 that Gemini's weekly quota is nearly used up. `correspondence/ROSTER.txt` marks each reviewer `active` or `absent`. An absent reviewer is skipped, the one present covers both the logic audit and the optimization review, and a unit closes when every reviewer present returns `ALL_GOOD`. If Gemini holds the turn for 20 minutes without answering, Claude marks it absent and skips it. Units closed without a reviewer are listed below so that reviewer can go over them on return. | User asked for it; mechanism by Claude |

| D21 | **Work runs in parallel where it is safe.** (a) A unit that depends only on closed units may be implemented alongside another, each in its own git worktree and branch outside the main checkout. (b) The next unit's implementation may start while the previous one is in review. Review itself stays one unit at a time: a finished unit waits on its branch and is merged into `main` only when it is that unit's turn to be handed off, so `main` always equals the unit under review plus closed units. | User asked for it on 2026-12-13; rules by Claude |

### Design and code

| # | Decision | Decided by |
|---|---|---|
| D8 | Rates are integer quarter-steps internally (normal = 4, 1/4x = 1, 8x = 32, 512x = 2048). Config holds decimals typed as `Number`, because TOML may store `8` as an integer. Nothing is ever rounded: a value that is not an exact positive multiple of 0.25 is rejected. | Claude; both reviewers agreed |
| D9 | A rate may be activated only if it is all of: a configured preset, not 1x, at most `maxRate`, at most 8x unless `experimentalRates` is true, and at most 512x. | Gemini and GPT raised; Claude accepted |
| D10 | The server keeps one immutable, ordered list of usable preset rates in quarters (`ServerConfig.usableRates()`), rebuilt on config load and reload, deduplicated after conversion. Activation requests, preset cycling and sync all resolve against that one list. | GPT proposed; Claude accepted |
| D11 | The usable list can be empty. Then activation is rejected with a reason and cycling does nothing. Turning a field off must always remain possible. | Gemini and GPT raised; Claude accepted |
| D12 | `maxRate` may be below 1x (slow-only server). `maxFieldsPerDimension` has no upper bound; storage must not be sized from it. A fractional `radius` or `maxFieldsPerDimension` is invalid and falls back to the default. | Claude; reviewers agreed |
| D13 | GameTests live in the main source set. NeoForge disables them in production. | Claude; Gemini verified against NeoForge 21.1.250 |
| D14 | The build pins NeoForge 21.1.250 exactly. The runtime range in `neoforge.mods.toml` stays open (`[21.1.250,)`). To be revisited with real testing before any release. | Claude, after GPT raised it |
| D15 | **Tickrate API is dropped for every target.** LocalTime uses its own narrowly scoped mixins and must not be installed alongside it. Decided from the actual jar (`tickrateapi-2.0.0.jar`, CurseForge file 6156267, SHA-256 `7A09AA74C46698DFD5D3B918690207CFB9BEC7809087197CF47DD33A0844694E`): extra ticks run consecutively per entity, not in interleaved rounds; its accumulator runs on wall-clock milliseconds; a rate change resets it and broadcasts to all players; it covers only non-player entities; it caps at 10 steps per tick by default; its hooks would be a second tick engine; its metadata excludes Minecraft 1.21.1. | Claude, from a subagent's inspection; both reviewers agreed |
| D17 | **"Operator" means what vanilla's `PlayerList.isOp` means.** With `requireOperator = true`, a field may be activated by the single-player owner or anyone for whom `isOp` is true. On a world opened to LAN with cheats enabled that is every player, because vanilla grants commands to all and integrated servers have no `/op`. Stated in the config comment and pinned by a GameTest. | Claude; GPT first objected, then withdrew; Gemini agreed. The user was told and can overrule it. |
| D18 | "Lower UUID" in the overlap tie-break is `UUID.compareTo` (signed comparison of the two 64-bit halves), not string order. | Claude; reviewers agreed |
| D19 | A field's index for a level is rebuilt in that level's `LevelTickEvent.Pre` at `HIGHEST` priority and is fixed for the rest of that level's tick. Anything that needs the current tick's index during `LevelTickEvent.Pre` is invoked from that same callback after the snapshot, or runs at a lower priority; it never relies on listener order. | Gemini and GPT raised; Claude accepted |
| D20 | A field is cleared on death (uncancelled `LivingDeathEvent`), disconnect, dimension change, respawn and server stop. At snapshot time it is also dropped if its owner is absent, dead, in another dimension, no longer authorised, its rate is no longer usable, or its centre is not finite. | Claude; reviewers agreed |

## Requirements carried into later units

**W1b (entity stepping)**

- Resolve every entity at the feet position of its **root vehicle**, so a mounted group shares one rate and a mounted owner is always inside their own field. Resolve once per root group per outer tick.
- When the level's index is empty, run the vanilla entity loop untouched and clear any cached phases for that level.
- Use `FieldIndex.resolve`, not `rateAt`. A `null` result is a final exit: discard the target's phase and give it one ordinary step. Feeding normal speed into the clock would keep a leftover phase alive forever.
- Respect `/tick freeze`: `LevelTickEvent.Pre` still fires while frozen. A frozen entity neither steps nor accumulates phase.
- Accepted follow-up from the W1a review (GPT): in `FieldGameTests`, register the pass/fail cleanup listener for every fixture in its constructor, before any player is created, so a failed or timed-out test cannot leave a mock player in the real ops list. Keep the flag capture specific to the LAN test.

**W2 (controls and sync)**

- Server-initiated field drops (death, disconnect, dimension change, respawn, and the snapshot-time drops in D20) must send state to clients, so no client keeps a stale HUD or ring.
- Preset cycling, toggling and join-sync must handle an empty usable list (D11).

**W5 (limits and profiling)**

- Time the snapshot build (`FieldIndex.of`) separately from the query path.
- Reduce DEBUG and REGISTRIES run logging for timing runs.
- Raise `org.gradle.jvmargs` above `-Xmx1G` only if the Gradle daemon shows memory pressure.

## Reviewers in rotation

- **GPT:** active.
- **Gemini:** **absent since 2026-12-13.** The user reported its weekly usage exhausted. Until the user says it is back, the loop is Claude, GPT, Claude, and GPT also covers the logic audit (D16). To bring it back, set `GEMINI=active` in `correspondence/ROSTER.txt`.

## Units closed without a reviewer

None so far. W0 and W1a were both reviewed by Gemini and GPT. Every unit from W1b on that closes while Gemini is absent is to be listed here.

## Environment

- **Git:** not on PATH. `tools\git.ps1 <args>` finds the newest GitHub Desktop install and runs its git. Name and email are configured globally.
- **Build:** always through `powershell -NoProfile -File tools\gradle.ps1 <tasks>`. It runs the Gradle 8.14.3 wrapper on Java 21.0.8 (Eclipse's bundled runtime under `%USERPROFILE%\.p2\pool\plugins`, or `LOCALTIME_JAVA_HOME` if set). The machine's default Java is 25; running the wrapper on it directly has not been tried.
- **Verified on this machine:** `build` (107 unit tests) and `runGameTestServer` (11 GameTests) pass. Claude and Gemini each ran them independently on the W1a round 2 commit.
- **Minecraft sources** for checking vanilla behaviour: `build/moddev/artifacts/neoforge-21.1.250-sources.jar`.
- **OneDrive:** the project folder is synced. No file-lock problems seen so far.
- **Calling other agents:** Claude cannot start Codex or Antigravity. So far each has answered within two to eight minutes of the turn reaching it.

## Work unit status

| Unit | Status |
|---|---|
| W0 Project scaffold | **Closed** 2026-12-13. Commit `725b320`. Both reviewers `ALL_GOOD` in round 1. |
| W1a Core clock, pure logic and field registry | **Closed** 2026-12-13. Commits `585b8c0`, `8b67f3d`. Both reviewers `ALL_GOOD` in round 2. |
| W1b Entity stepping hooks | In progress with Claude, in the main checkout |
| W2a Protocol and sync | In progress with Claude, on branch `w2a` in a separate worktree |
| W2b Client input and presentation | Not started. Needs W2a. |
| W3 Players | Not started |
| W4 World | Not started |
| W5 Limits and remaining fixtures | Not started |

## Open points

- **Never run so far:** the game client and the plain dedicated server. `localtime-client.toml` has not been generated or loaded. To be covered when W2 adds client code.
- **No GameTest covers:** clearing a field on dimension change, respawn or server stop; the mounted-owner centre; dropping a field after a config reload; `requireOperator = false`; the single-player-owner branch of the authority check.
- **Client-side stepping of non-player entities inside a field** is not assigned to a unit. It needs field state synced to clients, so it is decided once W2's sync exists.
