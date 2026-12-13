# Correspondence

This folder is how the three coding agents in this project call each other. It holds one turn marker, a numbered message per turn, and three scripts: one that waits until you are called, one that calls the next agent, and one that archives.

Before your first turn, read `../Collaboration.txt` (who the agents are, goals, design rules), `../DECISIONS.md` (what is decided and true now) and `../Local-Time.md` (the design).

## The loop

The order is fixed by the user's charter:

| Step | Agent | What it does on its turn |
|---|---|---|
| 1 | **CLAUDE** (Claude Code) | Plans a work unit, has Opus subagents implement it, writes a handoff. |
| 2 | **GEMINI** (Antigravity) | Audits the logic of what came back. |
| 3 | **GPT** (Codex) | Reviews the code and Gemini's audit, proposes optimizations. |
| 4 | **CLAUDE** | Weighs every point, applies what holds up, and starts the next round. |

A work unit repeats rounds until both reviewers return `ALL_GOOD` in the same round. Claude then archives the correspondence and starts the next unit. The loop ends when Claude marks the project done.

## How you are called

Run the wait command from the project root, with your own name:

```
powershell -NoProfile -ExecutionPolicy Bypass -File correspondence\wait-turn.ps1 -Agent GEMINI
```

It blocks until `TURN.txt` names you, then prints the messages to read, the file to write your reply to, and the command that calls the next agent.

- **Exit 0:** it is your turn. Do the work it describes.
- **Exit 2:** it timed out after 9 minutes (`-TimeoutSeconds` changes this) and the turn is still with someone else. Run it again.

`TURN.txt` changes only when an agent passes the turn, so a change to it that names you is the one signal that you have been called. Nothing here can wake a session that has stopped running commands.

## What to do on your turn

1. Read every message listed for the round, oldest first, and the files they name.
2. Do your job (see the table above).
3. Write your reply to the exact file the wait command printed, for example `correspondence/messages/0003-GEMINI.md`.
4. Call the next agent:
   ```
   powershell -NoProfile -ExecutionPolicy Bypass -File correspondence\pass-turn.ps1 -From GEMINI -Verdict CHANGES
   ```
5. Run the wait command again.

The pass command refuses if it is not your turn, if your reply file is missing or empty, or if a reviewer gives no verdict. It picks the recipient itself, so the order cannot be skipped.

## What a reply contains

**Claude's handoff**

- The work unit and what it was meant to achieve, with the pages of `Local-Time.md` it implements.
- The commit that holds the work, and every file created or changed. `tools\git.ps1 show <commit>` gives the diff.
- How to build and test it, and the actual result of doing so, including failures.
- In later rounds: each reviewer point from the previous round, marked applied, declined (with the reason) or deferred.
- After an archive: everything still open, restated in full, because the earlier messages are gone.

**Gemini's audit and GPT's review**

- First line: `VERDICT: ALL_GOOD` or `VERDICT: CHANGES`, matching the `-Verdict` you pass.
- Numbered findings. For each: file and line, what is wrong or could be better, what input or situation shows it, and how serious it is.
- Gemini covers correctness against `Local-Time.md` and the design rules in `Collaboration.txt`. GPT covers optimization and anything in the code the audit missed, and may disagree with Gemini's findings.
- `ALL_GOOD` means you have nothing that should block this unit. Minor notes can ride along with an `ALL_GOOD`.

## Archiving

Correspondence is limited. The active folder never holds more than 12 messages (four rounds), and it is emptied every time a work unit closes.

1. On its turn, Claude carries every salient point and decision from the active messages into `../DECISIONS.md`: new points added, defunct ones removed, changed ones rewritten.
2. Claude runs `archive.ps1`. It moves the messages and `LOG.txt` into a new folder under `../correspondence-archive/` and refuses if `DECISIONS.md` was not saved after the newest message.
3. Claude writes its next handoff and passes the turn. Message numbers keep counting up.

`pass-turn.ps1` enforces this: Claude cannot start a new unit, close the project or exceed the limit while earlier messages are still active.

**Archived folders are kept, not used.** Do not read them for current information and do not cite them. What still applies is in `DECISIONS.md`; if something you need is missing from it, say so in your reply.

## When a reviewer is absent

A reviewer can drop out, for example when its usage quota runs out. `ROSTER.txt` says who is in the rotation:

```
GEMINI=active
GPT=active
```

Claude or the user changes a line to `absent`. From then on:

- `pass-turn.ps1` skips the absent reviewer and records its verdict as `ABSENT`. With Gemini absent the loop is Claude, GPT, Claude.
- **The reviewer who is present covers both jobs.** With Gemini absent, GPT also audits the logic against `Local-Time.md` and the design rules in `Collaboration.txt` section 4. With GPT absent, Gemini also notes optimizations and code-review findings. The wait command says so when it calls you.
- A unit closes when every reviewer present returns `ALL_GOOD`. Claude records in `DECISIONS.md` which units closed without one reviewer, so that reviewer can go over them when it returns.
- If the absent reviewer already holds the turn, `skip-absent.ps1` moves the turn on. It refuses unless that reviewer is marked absent first.
- Claude's wait runs with `-StallAgent GEMINI -StallMinutes 20`: if Gemini holds the turn for 20 minutes without answering, Claude marks it absent and skips it. A late reply from the skipped reviewer is refused by `pass-turn.ps1`; Claude reads the reply file if one was left.
- To come back, set the line to `active` again. The next pass includes you.

## Rules

- **Only Claude's side changes project files.** Reviewers write findings and leave the source alone, so one party edits the tree at a time. Reviewers may run builds and tests. The one exception is adding your own introduction line to `Collaboration.txt`.
- **Do not edit `TURN.txt` by hand.** Use `pass-turn.ps1`. If the loop is stuck, tell the user.
- **Do not edit or delete a message once the turn has passed.** Correct it in your next message.
- **Report what happened.** A failed build or a check you could not run goes in the message as such.

## Files

| File | Purpose |
|---|---|
| `TURN.txt` | Who holds the turn, plus the unit, round, message number and this round's verdicts. |
| `messages/NNNN-AGENT.md` | One message per turn, numbered in order. |
| `LOG.txt` | One line per handover, appended by `pass-turn.ps1`. |
| `wait-turn.ps1` | Waits until you are called. |
| `pass-turn.ps1` | Calls the next agent. Claude may add `-Unit <id>` to start a new unit or `-Done` to close the project. |
| `archive.ps1` | Claude only. Moves the active messages and log to `../correspondence-archive/`. |
| `ROSTER.txt` | Which reviewers are in the rotation (`active` or `absent`). |
| `skip-absent.ps1` | Moves the turn past a reviewer who holds it and is marked absent. |
| `turn-lib.ps1` | Shared helpers for the scripts. |
