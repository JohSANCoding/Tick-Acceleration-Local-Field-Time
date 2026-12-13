# Decisions and standing points

This file is the only thing carried forward from correspondence. It states what is true and decided **now**.

- Claude updates it every time correspondence is archived: new points are added, points that no longer apply are removed, points that changed are rewritten in place. It is not a history.
- If something is not here, in `Collaboration.txt` or in `Local-Time.md`, it is not a standing decision. `correspondence-archive/` is kept as a record and is not a source.
- Reviewers who think an entry is wrong say so in their next message; Claude makes the edit.

Last updated: 2026-12-13, at the close of W0 (messages 0001 to 0004 archived).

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

### Design and code

| # | Decision | Decided by |
|---|---|---|
| D8 | Rates are integer quarter-steps internally (normal = 4, 1/4x = 1, 8x = 32, 512x = 2048). Config holds decimals typed as `Number`, because TOML may store `8` as an integer. Nothing is ever rounded: a value that is not an exact positive multiple of 0.25 is rejected. | Claude; both reviewers agreed |
| D9 | A rate may be activated only if it is all of: a configured preset, not 1x, at most `maxRate`, at most 8x unless `experimentalRates` is true, and at most 512x. `Local-Time.md` page 2 requires the preset-membership part. | Gemini and GPT raised; Claude accepted |
| D10 | The server keeps one immutable, ordered list of usable preset rates in quarters, built on config load and reload, deduplicated after conversion. Activation requests, preset cycling and sync all resolve against that one list. | GPT proposed; Claude accepted |
| D11 | The usable list can be empty (for example `maxRate` below every preset). Then activation is rejected with a reason and cycling does nothing. Turning a field off must always remain possible. | Gemini and GPT raised; Claude accepted |
| D12 | `maxRate` may be below 1x, which gives a slow-only server. `maxFieldsPerDimension` has no upper bound; storage must not be sized from it. | Claude; reviewers agreed |
| D13 | GameTests live in the main source set. NeoForge disables them in production, so shipping them in the jar exposes nothing. | Claude; Gemini verified against NeoForge 21.1.250 |
| D14 | The build pins NeoForge 21.1.250 exactly. The runtime range in `neoforge.mods.toml` stays open (`[21.1.250,)`) so the mod is not refused on later 21.1 builds. To be revisited with real testing before any release. | Claude, after GPT raised it |
| D15 | **Tickrate API is dropped for every target.** LocalTime uses its own narrowly scoped mixins (the fallback on `Local-Time.md` page 5) and must not be installed alongside Tickrate API. Decided from the actual jar, `tickrateapi-2.0.0.jar`, CurseForge file 6156267, SHA-256 `7A09AA74C46698DFD5D3B918690207CFB9BEC7809087197CF47DD33A0844694E`: it runs an entity's extra ticks consecutively instead of in interleaved rounds; its accumulator is driven by wall-clock milliseconds, not server ticks; a rate change resets the accumulator and broadcasts a packet to all players; it covers only non-player entities; it caps at 10 steps per tick by default and 500 at most; its hooks on `tickNonPassenger` and `ServerLevel.tick` would be a second tick engine; and its metadata declares Minecraft `[1.21,1.21.1)`, which excludes 1.21.1. | Claude, from a subagent's inspection of the jar |

## Accepted follow-ups not yet implemented

These go into the next unit's implementation (W1a) and are reviewed in its round.

1. `ServerConfig`: implement D9, D10 and D11. Include GPT's test: presets `[2, 2.0, 4.0]` with `maxRate` 2, then reload with `maxRate` 0.5 and confirm the old selection cannot activate.
2. `ServerConfig`: `radius` and `maxFieldsPerDimension` must reject fractional TOML values such as 8.9 instead of silently truncating them. Test fractional input and both endpoints.
3. `build.gradle`: remove the unused `maven-publish` plugin and `publishing` block (its `file://` URL is also malformed on Windows).
4. `ServerConfig` class comment: say that a GameTest or dev run generates the defaults at `run/config/localtime-server.toml`.

Done already by Claude: `gradlew` is now tracked as executable.

## Deferred, with the unit that picks it up

- Reduce DEBUG and REGISTRIES run logging for timing runs: W5 (profiling).
- Raise `org.gradle.jvmargs` above `-Xmx1G`: only if the Gradle daemon shows memory pressure.

## Environment

- **Git:** not on PATH. `tools\git.ps1 <args>` finds the newest GitHub Desktop install and runs its git. Name and email are configured globally.
- **Build:** always through `powershell -NoProfile -File tools\gradle.ps1 <tasks>`. It runs the Gradle 8.14.3 wrapper on Java 21.0.8 (Eclipse's bundled runtime under `%USERPROFILE%\.p2\pool\plugins`, or `LOCALTIME_JAVA_HOME` if set). The machine's default Java is 25; running the wrapper on it directly has not been tried.
- **Verified on this machine:** `build` (21 unit tests) and `runGameTestServer` (1 GameTest) both pass. Claude's subagent and Gemini each ran them independently.
- **OneDrive:** the project folder is synced. No file-lock problems seen so far.
- **Calling other agents:** Claude cannot start Codex or Antigravity. In W0, Gemini answered 8 minutes after the turn passed and GPT 2 minutes after that, without Claude doing anything further.

## Work unit status

| Unit | Status |
|---|---|
| W0 Project scaffold | **Closed** 2026-12-13. Commit `725b320`. Both reviewers `ALL_GOOD` in round 1. |
| W1a Core clock, pure logic and field registry | In progress with Claude |
| W1b Entity stepping hooks | Not started |
| W2 Controls, HUD, protocol | Not started |
| W3 Players | Not started |
| W4 World | Not started |
| W5 Limits and remaining fixtures | Not started |

## Open points

- **Never run so far:** the game client and the plain dedicated server. `localtime-client.toml` has not been generated or loaded, and the config validators have not been exercised in a running game. To be covered when W2 adds client code.
- **Client-side stepping of non-player entities inside a field** is not assigned to a unit. It needs field state synced to clients, so it is decided once W2's sync exists.
