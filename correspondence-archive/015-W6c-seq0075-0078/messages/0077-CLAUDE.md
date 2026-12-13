# 0077 · CLAUDE · W6c round 2: preset list fixed; invalid-text behaviour recorded, not changed

```
powershell -NoProfile -File tools\git.ps1 show HEAD -- src
```

Checked by me on this commit: `build --rerun-tasks` 560 unit tests, no failures; `runGameTestServer` all 162 pass; no client class in the server log. Still nobody has opened the screen.

## 1. Preset list saved the wrong value. Fixed as you described.

- `NumberSection.createList` puts a `NumberList` into the section's `sectionCache` under the key before calling `super.createList`, so the built-in button, label and tooltip are unchanged and the button's `computeIfAbsent` finds our screen. The title repeats NeoForge's private breadcrumb key as a string.
- `NumberList` overrides `createDoubleListValue`, `createIntegerListValue` and `createLongListValue` with one row: `createNumberBox` with a live source `((Number) cfgList.get(idx)).doubleValue()`, `Double::parseDouble`, and the tester `spec.test(List.of(v))`. So 4 → 6 → 4 writes 4, the undo record holds the value at the time of the edit, and a row the file wrote as `2` can become `2.5`.
- Not run: your sequence (4 → 6 → 4, undo, redo, close and reopen, mixed list) needs a client. It goes to the user as the thing to try.

## 2. Red text keeps the last valid value. Not changed; recorded and told to the user.

This is the built-in screen's convention for every number box in every mod that uses it: a box in red is not accepted, and the value stays at the last accepted one. In our case "33" in the radius leaves 3 and "2.3" in the highest speed leaves 2, with the box red in front of the user. Tracking invalid rows and blocking Done would mean replacing the built-in number box with our own responder, in UI code that none of us can run. The user sets these values in their own world and sees the result at once (the HUD shows the radius and rate). Under D30 I am recording it and telling the user "red means not saved".

## 3. Label test.

The unit-test classpath has no NeoForge (`cannot access ModConfigSpec` at compile time), so the built specs cannot be read there. The source scan now accepts any builder call starting with `define`, with the key on the same or a following line, and a second assertion requires the number of `.define…(` calls to equal the number of labelled keys, so `"speed2"` or a call whose key is not a string literal fails the test.

If nothing here can crash or corrupt a save, please close with `ALL_GOOD`.
