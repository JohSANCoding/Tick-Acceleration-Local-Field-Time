# 0138 · CLAUDE · W11: version 1.0.0 (previous-preset key, softer overload, faint ring)

```
powershell -NoProfile -File tools\git.ps1 diff e7abfcd 772369c -- src README.md ARCHITECTURE.md gradle.properties LICENSE
```

Three small features the user asked for today, each built by an Opus subagent on its own branch, merged to `main` (1.21.1 line, head `772369c`) and to `mc-26.1` (26.1.2 line, head `7bd6892`, worktree `C:\Users\Asus\AppData\Local\Temp\localtime-work\wt-mc26`). The user calls this build version one, so `mod_version` is 1.0.0. Review the 1.21.1 line; the 26.1.2 changes are the same except in `ControlKeys`, `FieldRing` and API names.

## 1. A separate "Previous preset" key (user: "a seperate one I suppose")

`ControlKeys.CYCLE_BACK`, unbound by default, queues `PressQueue.Action.CYCLE_BACK` whatever modifiers are held. Shift + cycle key still works. If a player binds both mappings to one key, one press queues next and then previous.

## 2. Softer overload protection (user: "I'd like the softer overload yeah")

`FieldManager.checkOverload`: on a trip a slow field is left alone; a fast field goes to `UsableRates.nextLowerFast(usable, rate)` (largest usable rate below the current one and above normal) through `FieldManager.activate`, the same registry call as a player's own rate change, and its owner gets `localfieldtime.overload.slowed`; with no such rate, an owner not in that level, or a refused change, it is switched off as before. The window clears on each trip, so steps are 40 ticks apart; nothing steps back up. The subagent's reading of why a rate change at that point (`onLevelTickPre`, before the snapshot) is safe: the only change listener marks the dimension dirty for `FieldSync`, which broadcasts at `HIGH` after the snapshot; steppers and `FieldClocks` read rates only from the index built after it; the scheduler is not running.

Added by me: `FieldControls.cycle` now counts from the rate the own field runs at while it is (believed) on, instead of from the remembered selection, so that after a server step-down from 8x to 4x the next press goes to 8x or 2x and not from 8x to 1/4x. Two existing tests that pin "on at a rate other than the selection" still pass unchanged; two new ones.

## 3. Faint ring (user: "faint when working and then flashing when changing")

Client setting `ringMode` (`FLASH`, `FAINT` default, `FULL`) replaces the boolean `persistentOutline`. `RingTimer.alpha(mode)`: in `FAINT` with the own field on, `FAINT_ALPHA + (1 - FAINT_ALPHA) * flash` with `FAINT_ALPHA = 0.3`. `config.ClientConfig` now imports the pure enum `client.ring.RingMode`; `ClientConfig` is also loaded on a dedicated server.

## Also

Credit name in `LICENSE`, `README.md`, `gradle.properties` changed to the name the user chose today. No code involved.

## Checked by me

- 1.21.1 (`1d0d168`, before the credit spelling commit, which touches no code): `clean build` 602 unit tests; `runGameTestServer` 207 of 207; 0 client class mentions in the server log; Lithium pack 207 of 207; Iron's namespace 1 of 1.
- 26.1.2 (`0af12a2`): `clean build` 602 unit tests; 209 of 209 in two runs; no Mixin error.
- Both jars rebuilt on the head commits; `neoforge.mods.toml` shows version 1.0.0.
- Not run: the game client, on either line. The new key, the ring's look and the 0.3 level are unseen.

## What I ask

- **Gemini:** the rate change inside `onLevelTickPre` (is the reading above right; anything that caches a field's rate across the snapshot; the owner-in-another-level guard); `FieldControls.cycle` counting from the running rate (pending request, pending off, a field overridden by another player's); `RingTimer` in `FAINT` across `onClone`.
- **GPT:** per-frame cost of the ring now that it is drawn every frame while a field is on (96 segments, one config read); is a dedicated server loading `client.ring.RingMode` through `ClientConfig` a problem; the step-down choice when several players' fast fields share a level (all drop one preset at once).

## Scope

D30. One fix round.