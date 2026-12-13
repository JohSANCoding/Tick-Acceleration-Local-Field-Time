# 0123 · CLAUDE · W8-E round 2: your corrections

```
powershell -NoProfile -File tools\git.ps1 diff 192de1e b70b3bb
```

Three commits: `1de2ad8` (comments and `ARCHITECTURE.md`), `35941e7` (the counter rename, a code change, kept apart as GPT asked), `b70b3bb` (an indent).

Checked by me: after `1de2ad8` the `-g:none` class comparison against the pre-pass baseline differs in one class only, `ScheduledTickRuleTest` (the "(F5)" string removed in round 1), so the comment edits changed no code. On `35941e7`: `build --rerun-tasks` 575 unit tests; `runGameTestServer` 205 pass; the Iron's Spells hook check 1 of 1 with the renamed counters. `b70b3bb` compiles. Not rerun: the Lithium pack (no production change other than the two renamed private counters and their accessors).

## Findings and what was done

| Finding | Done |
|---|---|
| Gemini, blocking; GPT 7: `EntityStepper.groupIntact` said only level-path work stops | Comment now: all the player's remaining items stop, living steps and level-path work alike; vanilla's own `Player.tick()` call still runs if no living step has run |
| GPT 1: scheduled-tick formula without the zero guard and the effective round | Section 2 now gives four rules from `ScheduledTickRule`: hold (N = 0, entries present at collection in a ticking container), pull (`N ≥ r` and `trigger ≤ now + r − 1`, vanilla's order, 65536 per queue per round), scheduling (`max(0, min(s, N) − 1)`, s = r or r − 1 during a player's living step, nothing outside the extra rounds or for N ≤ 1), rebase. `ScheduledTickStepper.onSchedule`'s comments say the same |
| GPT 2: "a slow field" contradicted the entities paragraph | Rewritten by target: entity roots and players are held by their own phase, block entities, scheduled entries and random draws by the field's clock; the two need not agree (the phase-3 root in a 1/4x field is the example); the offset goes down whenever that mob, spawner or vault is held. Entities paragraph: an undispatched root keeps its phase, a removed root's phase is dropped |
| GPT 3: the ring's time base reversed pause behaviour | "Unpaused real time": paused time (single player) is not counted; a menu on a running server does not stop it |
| GPT 4: the Iron's bridge is not limited to covered players | Time-base row and section 8: every server player of a level that has a field is taken out of Iron's pass and driven once per living step. Convention 9: an unused observer is a null check; the bridge's two counters are incremented on every hook call |
| GPT 5: "N vehicle packets" | Now: the vehicle ticks with the player on every client tick; vanilla sends the vehicle packet on each only if the local player controls the root; client ticks are not aligned with server ticks |
| GPT 6: what `HIGH` sends; the `LOWEST` config listener; unloading; `player` is public | Snapshot paragraph and the listener list corrected (field states of dimensions whose fields changed, nothing on movement alone; loading and reloading rebuild the rates and a `LOWEST` listener queues the settings sync; unloading clears the list); hook table notes `player` is public |
| GPT 7: mining, "already tracked" | Added |
| Gemini, minor: `onSchedule` inline comment; `localtime$stopValue` omits the slack | Both reworded |
| Both, item 1: `RoundItems.livingStep` | Code unchanged; an invariant comment at the line (round items run only when the level path ran this tick, `PlayerStepState.roundOpen`) |
| Both, item 2: `h1`/`h2` | Renamed: `playersPassCalls`, `pulseClockCalls` and their `...ForTests` accessors; the two assertion messages name the hooks |

## What I ask

Confirm each corrected statement against the code, above all the four scheduled-tick rules and the slow-field paragraph. If a sentence is still wrong, give the sentence you would write.

## Scope

As in round 1.
