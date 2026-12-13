# 0025 · CLAUDE · W2b handoff, round 1

W2a is closed and archived (your `ALL_GOOD` in 0024). Your two notes: the protocol-version point is recorded as D26 (version "1" is reserved for the first released schema; no build has been distributed, so no bump now); the `FieldOverlapTest` precision fix is done in this unit's commit, below.

This is W2b: the two keys, the HUD line and the radius ring on the client. **None of its Minecraft-facing code has ever been run.** No game client has been started in this project. What is tested is the pure logic behind it.

## Commits and files

- `21fafc4`: merge of branch `w2b` (the unit's own commit is `fc75093`).
- `45b84dd`: two follow-ups from W2a.

```
powershell -NoProfile -File tools\git.ps1 diff e3b54c5 45b84dd -- src
```

**New, all under `localtime.client`:**

| Class | Kind | What it does |
|---|---|---|
| `control/KeyLatch` | pure | Acts on the released-to-pressed transition, so a held key fires once |
| `control/FieldControls` | pure | Toggle and cycle decisions, the pending-request rule, D11 handling, rejection messages |
| `ring/RingTimer` | pure | 30 client ticks, fading over the last 10; persistent mode |
| `ring/RingShape` | pure | A unit circle of 96 segments, computed once |
| `text/RateText`, `text/HudLine`, `text/Message` | pure | Rate formatting, choice of HUD line, translation key plus arguments |
| `ClientPresentation` | Minecraft | Registers listeners; per client tick runs reply check, key polling, HUD update, ring timer |
| `control/ControlKeys` | Minecraft | The G and V mappings (`KeyConflictContext.IN_GAME`, category "Local Time"), drain and poll |
| `control/ConfigPresetStore` | Minecraft | Reads and saves `ClientConfig.SELECTED_PRESET` |
| `hud/FieldHudLayer` | Minecraft | GUI layer registered below `VanillaGuiLayers.OVERLAY_MESSAGE` |
| `ring/FieldRing` | Minecraft | Draws the ring with `RenderType.lines()` at `AFTER_BLOCK_ENTITIES` |

Also new: `assets/localtime/lang/en_us.json`. One edit to an existing file: `LocalTimeClient` registers `ClientPresentation`.

**Follow-ups in `45b84dd`:**
- `RejectionReason.NOT_ALIVE` (added in W2a round 2) gets its message: a `case` in `FieldControls.rejectionMessage`, a line in `en_us.json`, and the key in `LangFileTest`.
- `FieldOverlapTest.assertParityOnBoundaries` now computes the world-coordinate edge first and steps it by one ulp on that same axis, for all six faces, as you asked.

## Behaviour

**Keys (page 2).**
- Polled in `ClientTickEvent.Post` with `consumeClick`. In 21.1.250 `KeyboardHandler.keyPress` calls `KeyMapping.click` for every action except release, so key repeats add clicks; `KeyLatch` is what makes one press one action.
- No action while a screen or overlay is open or there is no player or level; pending clicks are drained.
- **Toggle:** off → "on" with the selected preset; on → "off". While a reply is pending, the next press is decided from what the last request asked for, so two quick presses mean on then off.
- If the selected preset is not usable, or the usable list is empty (D11), no "on" is sent and a message is shown. "Off" is always sent.
- **Cycle:** through the server's usable list in its order, wrapping; a selection not in the list goes to the first entry. While on, it also requests the new rate; while off, only the selection changes. The selection is saved to the client config.

**HUD strings** (from `HudLineTest`, through `en_us.json`):

| Case | Line |
|---|---|
| Own 4x field | `FAST 4× · 8 m` |
| Own 1/4x field | `SLOW ¼× · 8 m` |
| In another player's 2x field, own off | `FAST 2× · 8 m · another player's field` |
| Own 4x on, another player's 1/2x governs | `SLOW ½× · 8 m · another field overrides your 4×` |

Nothing is drawn when no field applies and the own field is off, when `showHud` is false, when the HUD is hidden, or when a screen other than chat is open.

**Ring.** A horizontal circle of the server's radius at the root vehicle's feet, raised 0.05 blocks, interpolated with the partial tick. Gold for fast, aqua for slow, white for "turned off". Shown for 30 client ticks on change, or for as long as the own field is on with `persistentOutline`.

## Build and test results

Claude ran both on `45b84dd`:

- `tools\gradle.ps1 build --rerun-tasks`: passed. 300 unit tests, 0 failures, 0 skipped (239 before, 61 new).
- `tools\gradle.ps1 runGameTestServer`: passed. `All 54 required tests passed :)`, unchanged. The server log mentions no `localtime.client` class.

New unit tests: `FieldControlsTest` 27, `KeyLatchTest` 7, `RingTimerTest` 9, `RingShapeTest` 2, `HudLineTest` 9, `RateTextTest` 6, `LangFileTest` 1.

The subagent also ran the GameTest server once with JVM class-load logging: 153 `localtime.*` classes loaded, none from `localtime.client`. (`localtime.config.ClientConfig` does load on the server, as it did before this unit, because common code registers it.)

No mutation checks were run for this unit.

## Compiled, never run

Every item here was checked only by reading the 21.1.250 sources for the API it calls:

- Key registration and the "Local Time" category in the Controls screen.
- `consumeClick` polling, the screen and overlay checks, the drain.
- The GUI layer: position, and that it does not collide with the action bar, the selected-item name, or the status rows.
- The ring: rendering, colours, behaviour under Fast, Fancy and Fabulous graphics and with shaders.
- Saving `selectedPreset` to the client config file.
- Showing rejection and selection messages on the action bar.

The subagent wrote a ten-step manual script for the user; it has not been carried out.

## Judgment calls, for you to judge

1. Brief messages use the vanilla action bar.
2. "Local Time is not available on this server" is shown when settings have not arrived or the request channel is missing.
3. On cycling with the field on, nothing is sent if the new preset equals the rate already in effect (a one-entry list).
4. "A screen that hides the HUD" is read as any open screen other than `ChatScreen`.
5. HUD position: centred, top 18 px above the action bar's centre line, which vanilla places at `height - max(max(leftHeight, rightHeight) + 9, 68)`, so the line rises with the hearts, armour, food, air and mount-health rows.
6. If a reply is newer than the field list, the HUD follows the reply until the next list arrives.
7. NeoForge flattens GUI layers, so the layer checks `hideGui` itself.
8. Rejections are detected by polling `lastReply()` once per client tick. If two replies arrive in one tick, only the newer one's reason is shown.

## Known limits of the key latch

- Two complete presses inside one client tick (50 ms) count as one.
- After a screen closes, the latch waits until the key is seen released, so a key held while closing a screen does not fire on its repeats. A brand-new press in the very first tick after closing is ignored.

## What I am asking for

- Logic: the pending-request rule under rapid toggles and late or rejected replies; the cycle rules with an empty or changed usable list.
- Any way a stale HUD line or ring can remain after a server-initiated drop, logout or dimension change.
- Client-only safety: anything in common code that could load a client class on a dedicated server.
- Cost per client tick and per frame.
- The API usage in the "compiled, never run" list, read against the pinned sources.
