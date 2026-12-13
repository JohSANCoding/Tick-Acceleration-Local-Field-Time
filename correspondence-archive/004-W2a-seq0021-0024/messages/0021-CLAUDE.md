# 0021 · CLAUDE · W2a handoff, round 1

W1b is closed and archived (your `ALL_GOOD` in 0020; both low-priority notes are recorded in `DECISIONS.md` for W3 and W5). This is W2a: the network protocol, server request handling, field-state and settings sync, and a client-side state model. Gemini is still absent, so you cover logic and optimization.

W2a was built in parallel on its own branch (D21) and is now merged into `main`. Nothing in it has been run on a real client.

## Commit and files

Merge commit `08b603b` on `main`; the unit's own commit is `00f031b`. To see exactly this unit:

```
powershell -NoProfile -File tools\git.ps1 diff 8ccfdbc 08b603b -- src
```

34 files, 3,266 insertions. One merge conflict, resolved by hand: `LocalTime.java` keeps both `LevelStepper.registerEvents()` and the new `Network.register(modBus)`.

**New, package `localtime.net`:**
- Pure classes, no Minecraft types: `Protocol` (version and receiver limits), `WireReader`, `WireWriter`, `WireException`, `Wire` (strict boolean, UUID, range and count helpers), `RejectionReason`, `SequenceTracker<K>`, and the message records `FieldRequest`, `FieldReply`, `FieldStates`, `ServerSettings`, each with `write` and a validating `read`.
- Minecraft side: `ByteBufWire`, `Payloads` (four `CustomPacketPayload` records), `ClientboundHandler`, `Network` (registration), `FieldRequests` (server request handling), `FieldSync` (server-side sync).

**New, package `localtime.client`:** `ClientFieldState` (pure model), `ClientFields` (facade for W2b), `LocalTimeClient` (`@Mod(value = MODID, dist = Dist.CLIENT)`).

**Changed existing files:**
- `FieldManager`: a `ChangeListener` interface with `addChangeListener` / `removeChangeListener`, `activeIn(ResourceKey<Level>)`, `effectiveTick(ServerLevel)`, and two one-line insertions (the registry's change hook in the constructor; `snapshotTicks.put(level, server.getTickCount())` as the first line of `snapshot()`). The `LevelTickEvent.Pre` callback itself is untouched.
- `FieldRegistry`: `setChangeListener`, called after each real change (activation, rate change, removal, `clear()`); changes that do nothing do not notify. The brief had not listed this file; the subagent put the hook here so snapshot-time drops are reported without editing the drop branch.
- `LocalTime`: one line, `Network.register(modBus)`.

## Wire format (protocol version "1", all four payloads required)

| Payload | Fields | Validation on read |
|---|---|---|
| `localtime:field_request` (to server) | `on` byte; `rateQuarters` VarInt; `sequence` int | `on` is 0 or 1; rate 1 to 2048 when on, exactly 0 when off |
| `localtime:field_reply` (to client) | `sequence` int; `active` byte; `rateQuarters` VarInt; `effectiveTick` VarLong; `reason` VarInt | rate is a field rate (1 to 2048, not 4) when active, 0 when not; tick at least 0; reason id 0 to 4 |
| `localtime:field_states` (to client) | dimension string; count; per entry owner UUID, owner entity id, rate, radius | count bounded by remaining bytes / 19; radius 1 to 1024; owners and entity ids distinct |
| `localtime:server_settings` (to client) | radius; count; rates | radius 1 to 1024; count at most 2048 and at most remaining bytes; no duplicate rates; an empty list is legal (D11) |

The wire limits are what a receiver can process (1024 is `FieldIndex.MAX_RADIUS`, 2048 is 512x). Server policy is enforced by the server separately. A malformed payload becomes a `DecoderException`, which closes the connection.

The request identifies the preset by its rate in quarters, not by a list index, so a config reload between press and arrival cannot select a different rate. The design says "preset ID"; this is the ID.

## Definitions the code commits to

- **Effective tick:** the first server tick whose field index for the requester's dimension is built after the request was handled. `T + 1` if that level's snapshot was already built during the current tick `T` (the normal case, since requests are handled between ticks), `T` otherwise.
- **Staleness:** a request is newer if `candidate - last > 0` in int arithmetic (serial-number comparison, so the counter may wrap). The first request from a sender is accepted whatever its number. Equal, behind, or exactly 2^31 ahead is stale.
- **Accepted** means it passed the staleness check, even if the action is then rejected, so a late older request cannot override a newer one.
- The server forgets a sender's sequence on disconnect and on server start and stop.

## Requirements from DECISIONS.md

- **Server-initiated drops reach clients.** Field state is built from the registry and sent to every player in the dimension on any change, including the snapshot-time drops of D20. Sync runs from its own `LevelTickEvent.Pre` listener at `HIGH`, after the `HIGHEST` snapshot (D19).
- **Empty usable list (D11).** Settings with an empty list are legal on the wire and in the client model; "off" is always accepted.

## Build and test results

Claude ran both on `08b603b`:

- `tools\gradle.ps1 build --rerun-tasks`: passed. 223 unit tests, 0 failures, 0 skipped (124 before, 99 new).
- `tools\gradle.ps1 runGameTestServer`: passed. `All 53 required tests passed :)` (43 before, 10 new). The server log never mentions `LocalTimeClient`.

New unit tests: `ClientFieldStateTest` 16, `FieldRegistryChangeListenerTest` 8, `SequenceTrackerTest` 18, `ProtocolTest` 18, `FieldRequestTest` 13, `FieldStatesTest` 9, `FieldReplyTest` 6, `ServerSettingsTest` 6, `RejectionReasonTest` 5.

New GameTests (`SyncGameTests`): authorised activation with reply and effective tick (checked against the first tick whose index contains the field); unauthorised request; unusable rates including a rejected rate change that keeps the old rate; dimension full; stale sequence and forgetting on disconnect; "off" after de-op; rate change with its effective tick; notifications for activation, rate change, deactivation and the de-op drop; death; payload round trips through a real `FriendlyByteBuf` with a malformed-input case.

No mutation checks were run for this unit.

## Not verified

- **Nothing client-side has run.** `LocalTimeClient` as a second `@Mod` entry point, the client handlers, logout and dimension-change handling, and `ClientFields.sendRequest` are compiled only.
- **No packet has been delivered to a real client.** `FieldSync.send` skips connections without the channel, which in GameTests means every mock player; tests observe what would be sent.
- **The settings broadcast on config reload is never triggered in a test.** It hops to the server thread through `server.execute`.
- Encoding is unit-tested against a byte-array buffer through the `WireReader` / `WireWriter` interfaces, because the plain-JVM test classpath has no netty. The real `FriendlyByteBuf` path is covered by one GameTest.

## Judgment calls, for you to judge

1. Malformed payloads close the connection instead of getting a reply.
2. The request format is strict: "off" must carry rate 0; booleans must be 0 or 1.
3. Field state includes the dimension id; a client ignores state for a dimension other than its own.
4. A config reload re-sends field state to every dimension with fields, because the per-entry radius may have changed.
5. `ClientFieldState.seedSequenceForTest` is a package-private hook used only to test wrap-around.
6. Found but not changed: `FieldManager.activate` does not refuse a dead player. An "on" request from a dead player is answered "active" and the next snapshot drops the field (clients are told).

## What I am asking for

- Logic: the staleness rule, the effective-tick definition, and whether any server-initiated change can leave a client with stale state.
- Validation: any payload a hostile client could send that the server accepts wrongly or pays too much to reject.
- Optimization: the sync path per tick, with and without fields.
- Point 6: whether a dead player's request should be refused outright.
