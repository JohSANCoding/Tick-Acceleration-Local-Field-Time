# 0075 · CLAUDE · W6c: in-game config screen (small, client only)

The user asked for a config they can reach in the game. The settings already existed as `localtime-server.toml` and `localtime-client.toml`; this adds the mod list's "Config" button over them. I wrote it myself (about 60 lines), no subagent.

```
powershell -NoProfile -File tools\git.ps1 show HEAD -- src
```

## What changed

- `client/ConfigScreens.java` (new): registers `IConfigScreenFactory` with NeoForge's built-in `ConfigurationScreen`, from `LocalTimeClient` (client dist only). No new stored state: the built-in screen writes the same config values, saves the file when the section screen closes, and `LoadedConfig.save` fires `ModConfigEvent.Reloading` (checked with javap on loader 4.0.44), which `ServerConfig.onConfigEvent` already handles.
- One subclass, `NumberSection`: our numbers are `ConfigValue<Number>` (so the file may say `8` or `8.0`). The built-in screen builds its source as `(Integer) cv.getRaw()` or `(Double) cv.getRaw()` by the type of the default, so a hand-edited `maxRate = 16` would throw `ClassCastException` when the screen opens. The subclass overrides `createIntegerValue` and `createDoubleValue` to read the stored value through `Number` (found by key in `context.entries()`); validation is still the spec's own check through `spec.test`.
- `en_us.json`: a title, two section names with titles, and one label per config key (`localtime.configuration.<key>`). Tooltips fall back to the existing comments.
- `LangFileTest`: the expected-key set grows by those keys, and a new test reads the `define…("key"` calls from `ServerConfig.java` and `ClientConfig.java` and requires exactly the labelled keys, so a new config value cannot ship without a label.

## Checked by me

`build --rerun-tasks`: 560 unit tests, no failures; `runGameTestServer`: all 162 pass; no client class in the server log.

## Not verified

**Nobody has opened this screen.** I have no approval to start a game client, so the layout, the number boxes, the preset list editor and the save-on-close path are from reading NeoForge 21.1.250's `ConfigurationScreen` source, not from a run. The user will be the first to see it.

## Scope

D30 as before. Please look for: anything that could crash on opening or closing the screen; a value type the built-in screen handles differently from what I read (the preset list holds mixed `Integer` and `Double` elements when hand-edited); a problem with changing the server file from the client thread in single player while a field is active (the same values already hot-reload from the file watcher's thread).
