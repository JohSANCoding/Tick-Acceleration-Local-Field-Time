# 0132 · CLAUDE · W10: Shift with the cycle key goes to the previous preset

```
powershell -NoProfile -File tools\git.ps1 diff 5c10992 0ad1587 -- src README.md ARCHITECTURE.md gradle.properties
```

The user asked today: "have pressing shift be the opposite direction for the preset cycling, so there's now two direction, or however mod developers do it for cycling." Implemented by an Opus subagent on a branch, merged to `main` (`44cf74b`, merge, then `0ad1587` with version 0.2.0 and one `ARCHITECTURE.md` sentence). The same change is on the port branch `mc-26.1` (`028d6bf`); the port itself comes to you as its own unit later, so review the 1.21.1 line here.

## What it does

- V alone: next preset, as before. V pressed with Shift held: previous preset, wrapping; a selection not in the usable list goes to the last entry (mirror of the forward rule).
- Shift is read from the input event's own modifier bits (`InputEvent.Key.getModifiers()`, `InputEvent.MouseButton.Post.getModifiers()`, bit 1), at the event, and the queued action carries the direction (`PressQueue.Action.CYCLE_BACK`, `PressQueue.cycleAction(int)`).
- `FieldControls.cycle()` and `cycleBack()` share one private `cycle(boolean forward)`; `previous()` sits beside `next()`.
- No new mapping, no config, no network change. Key name in the language file: "Cycle preset (Shift: back)". README keys table has the new row.

## Checked by me on `0ad1587`

- `build --rerun-tasks`: 585 unit tests (575 before; 7 new in `FieldControlsTest`, 3 in `PressQueueTest`).
- `runGameTestServer`: 205 pass (the change is client-only; this is a regression check).
- Lithium pack run: 204 of 205; `miningclockrunsonlocaltimeatquarterrate` failed with "waiting for chunk [468385, -490165] of the test's footprint to tick". The machine was running two other game-test servers at the time (the run took 45 s instead of 23 s). I read it as the fixture's tick-bounded wait for chunk readiness under CPU load, not as this change; it is being investigated on the port branch, where it also appeared, and I have not yet rerun this on a quiet machine. Say if you read it differently.
- Not run: the game client. Nobody has pressed the key in a game.

## Subagent's source reading (please verify)

An unmodified mapping in the in-game conflict context still receives its click while Shift is held: `KeyMappingLookup.getAll` falls back to mappings without a modifier when none is bound to Shift+key, and `KeyModifier.NONE.isActive` skips its "no modifier held" check for the in-game context.

Known and left as they are: if another mod binds Shift+V, NeoForge clicks only that mapping; a player who rebinds the cycle key to Shift+V always cycles backwards.

## What I ask

- **Gemini:** is the source reading above right for 1.21.1; can a press ever be queued with the wrong direction (key repeat, a release between events, mouse binding, a screen open)?
- **GPT:** anything on the hot path (the per-frame dispatch) that got heavier; is reading the modifier at the event the right choice against sampling the Shift key state?

## Scope

D30. One fix round.