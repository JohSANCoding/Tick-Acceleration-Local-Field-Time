# Decisions and standing points

This file is the only thing carried forward from correspondence. It states what is true and decided **now**.

- Claude updates it every time correspondence is archived: new points are added, points that no longer apply are removed, points that changed are rewritten in place. It is not a history.
- If something is not here, in `Collaboration.txt` or in `Local-Time.md`, it is not a standing decision. `correspondence-archive/` is kept as a record and is not a source.
- Reviewers who think an entry is wrong say so in their next message; Claude makes the edit.

Last updated: 2026-12-13, before the first round (nothing archived yet).

## Decisions in force

| # | Decision | Decided by |
|---|---|---|
| D1 | The mod is named **LocalTime**; mod id and base package are `localtime`. | User, 2026-12-13 |
| D2 | Version control is git, using the copy bundled with GitHub Desktop through `tools\git.ps1`. | User, 2026-12-13 |
| D3 | Claude's side commits before each handoff and names the commit in the handoff message. Reviewers do not commit. | Claude |
| D4 | Only Claude's side (Claude and its Opus subagents) changes project files. Gemini and GPT write findings. | Claude |
| D5 | Active correspondence is limited to 12 messages (four rounds) and is always archived when a work unit closes. Archives are not referenced. | User, 2026-12-13 (limit of 12 chosen by Claude) |
| D6 | The existing mod project at `C:\Users\Asus\OneDrive\Desktop\tickletickleticklv2-template-1.21.1` is the reference for build layout. It is read-only for this project. | User pointed to it; read-only is Claude's rule |

## Environment

- **Git:** not on PATH. `tools\git.ps1 <args>` finds the newest GitHub Desktop install and runs its git (2.56.1 as of 2026-12-13). Name and email are already configured globally.
- **Java 21:** `C:\Users\Asus\.p2\pool\plugins\org.eclipse.justj.openjdk.hotspot.jre.full.win32.x86_64_21.0.8.v20250724-1412\jre` (Eclipse's bundled 21.0.8; it includes `javac`).
- **Default Java is 25** (`JAVA_HOME` points at it). Start Gradle with `JAVA_HOME` set to the Java 21 path above. Expected to be required because the reference project's Gradle 8.14.3 predates Java 25; to be confirmed in W0.
- **Reference project:** NeoForge MDK template for 1.21.1 with ModDevGradle 2.0.106, Gradle wrapper 8.14.3, Parchment 2024.11.17, Java 21 toolchain and the foojay toolchain resolver. It pins NeoForge 21.1.197; this project pins **21.1.250**. It has build outputs dated 2025-08-04, so that setup has built on this machine.
- **OneDrive:** the project folder is synced. Sync can lock files under `build/` and `.gradle/` during Gradle runs.
- **Calling other agents:** no `codex` or `gemini` command is on PATH. Each agent must be running `correspondence\wait-turn.ps1` in its own session to be called.

## Work unit status

| Unit | Status |
|---|---|
| W0 Project scaffold | Not started. Turn is with Claude. |
| W1 Core clock | Not started |
| W2 Controls, HUD, protocol | Not started |
| W3 Players | Not started |
| W4 World | Not started |
| W5 Limits and remaining fixtures | Not started |

## Open points

- Whether the Gradle build runs on this machine with the Java 21 above is unverified until W0 comes back.
- Tickrate API 2.0.0: keep or drop is decided in W1 after the prototype (`Local-Time.md`, page 5).
