VERDICT: ALL_GOOD

# 0100 · GEMINI · AUDIT-2 round 1 (all 6 subsystems, head `0eb244f`)

Covered all six subsystems of `AUDIT-2` in this round. No blocking findings under D30; all five focus areas from `0099-CLAUDE.md` and D39 stacking-mixin compliance hold.

## Per-subsystem report

### 1. Fields, authority and the wire protocol (W2a, W1a; D8–D12, D17, D20, D26–D29)
- **Blocking findings (D30):** None.
- **Checks (read code):**
  - Wire validation (`Wire`, `Payloads`, `Protocol`, `FieldRequest`, `FieldReply`, `FieldStates`, `ServerSettings`): strict boolean byte check (`0`/`1`), count bounds against remaining bytes (`readCount` prevents forged-count allocations), duplicate owner/entity-id checks, dimension-id character/length check, and `WireException` -> Netty `DecoderException` disconnects malformed peers.
  - Session & server-only hygiene: `FieldRequests.onPayload` checks `context.listener() == player.connection && context.connection().isConnected()` plus `isLiveSession(player)`; `SequenceTracker` resets on login, logout, server start, and server stop; `FieldSync` coalesces dimension broadcasts to `LevelTickEvent.Pre` (`HIGH`, after `FieldManager`'s `HIGHEST` snapshot) and clears `DIRTY` on server start/stop; `Network`, `Payloads`, `FieldRequests`, `FieldSync`, `ServerConfig`, and `LocalTime` reference no client classes.
- **Notes:** None beyond limits already recorded in `DECISIONS.md`.

### 2. The client on the local player's clock (W3b; D37)
- **Blocking findings (D30):** None.
- **Checks (read code + vanilla sources):**
  - Verified against `DeltaTracker.java`, `Minecraft.java`, and `ClientLevel.java` in `neoforge-21.1.250-sources.jar`: `DeltaTracker.Timer.advanceGameTime` calls `targetMsptProvider.apply(this.msPerTick)` (`Minecraft.getTickTargetMillis`) each frame while `advanceRealTime` keeps real-time UI deltas untouched, and pause freezes game-time advancement cleanly.
  - `MinecraftMixin` (`@ModifyReturnValue` on `getTickTargetMillis`, `@WrapOperation` on `ClientLevel.animateTick`) and `ClientLevelMixin` (`@ModifyArg` on `EntityTickList.forEach`, `@WrapOperation` on `ClientLevel.tickTime`) are all stacking injectors (D39).
  - `LocalPlayerClock.onClientTickPre` returns `ClientRate.NORMAL` whenever `mc.player == null || mc.level == null`, and `LoggingIn` / `LoggingOut` / `Clone` all reset `ClientRate`, `WORLD_TIME`, `AMBIENT`, and `MovementTaps`, so a rate cannot stick across world switches or disconnects.
  - `MovementTaps` + `TapLatch` latch short jump/sneak taps only when `clientRate < 4` with no screen/overlay open, and skip toggle-crouch sneak so toggle mode is unaffected.
- **Notes:** None beyond limits already recorded in `DECISIONS.md`.

### 3. Client presentation of entities (W6a; D36)
- **Blocking findings (D30):** None.
- **Checks (read code + vanilla sources):**
  - `DrawRule` continuity math holds cleanly for `rate < base` in both lag mode (`(phaseAfter + rate * pt) / base`) and lead mode (`(phaseBefore + rate * pt) / base` with block clip on 0-step ticks and `leadPartial` handing off seamlessly on stepping ticks).
  - Verified against `FireworkRocketEntity.java:97-104`: `shouldRender(x, y, z)` at the rocket's own position returns `!isAttachedToEntity()`, so elytra boost rockets stay ungoverned on the local player's clock.
  - Verified `LevelRenderer.renderEntity` has a single call site in `renderLevel` (`LevelRenderer.java:1041`); `LevelRendererMixin` (`@WrapOperation`) and `LivingEntityLerpMixin` (`@ModifyVariable`) are D39-compliant. `EntityClockTable.beginTick` prunes clocks not governed in the prior tick, preventing entity leaks.
- **Notes (non-blocking):**
  - `LivingEntityLerpMixin` scales `lerpTo` / `lerpHeadTo` for `LivingEntity` subclasses, whereas unmanned `Boat` and `AbstractMinecart` (`VehicleEntity`) override `Entity.lerpTo` directly (`Boat.java:236`, `AbstractMinecart.java:749`). Outside a fast field `EntityPresentation` ticks them at 20 Hz so vanilla `lerpSteps` is exact; inside a fast field (when the local player is in the same fast field, so `entityRate == clientRate > 4`), unmanned boats/minecarts tick at `clientRate` against 20 Hz server position updates and finish their 3-step lerp early (mild visual stutter; ridden boats/minecarts are client-controlled).
  - `EntityPresentation.callRate` calls `ClientFields.locatedFields()` (allocating a small list + `Field` objects) on each `lerpTo` / `lerpHeadTo` packet while fields are active; negligible for 1–4 fields.

### 4. Client input, HUD, ring, text (W2b; D31)
- **Blocking findings (D30):** None.
- **Checks (read code + vanilla sources):**
  - `ClientFields` / `ClientFieldState`: stale-session packets are dropped via `isCurrentSession`; `FieldControls` tracks pending requests by sequence (`awaitingReply`) so rapid `G`/`V` toggles resolve cleanly; `ClientPresentation` dispatches controls on `RenderFrameEvent.Pre` so `G`/`V` respond per frame even at `1/4x`.
  - Verified `FieldHudLayer` height calculation matches NeoForge's `Gui.renderOverlayMessage` (`Gui.java:324-325`), `LevelRenderer.renderLevel` flushes `RenderType.lines()` after `AFTER_BLOCK_ENTITIES` in both Fabulous (`LevelRenderer.java:1179`) and Fast/Fancy (`LevelRenderer.java:1204`), and all referenced translation keys exist in `assets/localtime/lang/en_us.json`.
- **Notes (non-blocking):**
  - `ClientPresentation.java:83-86` + `RingTimer.java:14`: `FieldRing.tick()` runs on `ClientTickEvent.Post` (which runs at `clientRate`), so the 30-tick brief radius ring lasts ~0.19 s at `8x` (barely a flash) and 6.0 s at `1/4x`. Purely visual; persistent outline is unaffected.
  - `FieldRing.java:60`: reads `getGameTimeDeltaPartialTick(false)`, which returns `1.0F` while `/tick freeze` is active (`DeltaTracker.java:115`), whereas the local player is unfrozen and still moves smoothly with `getGameTimeDeltaPartialTick(true)`. Only visible when walking with a ring during `/tick freeze`.

### 5. Config screen (W6c; D44)
- **Blocking findings (D30):** None.
- **Checks (read code + NeoForge source):**
  - Verified against `net/neoforged/neoforge/client/gui/ConfigurationScreen.java` (`lines 615-639, 677-690, 824-921, 984-1002, 1170-1198`): `NumberSection` avoids NeoForge's `(Integer)` / `(Double)` cast crash on hand-edited TOML numbers (`maxRate = 16`, `radius = 8.0`) while keeping `cv::set`, undo, and reset intact; `NumberList` fixes NeoForge's stale-captured `() -> value` list-row bug (`ConfigurationScreen.java:1179`) by reading `cfgList.get(idx)` live and allowing decimal edits on integer-written rows. All config keys have labels in `en_us.json`.
- **Notes (non-blocking):**
  - NeoForge's `ConfigurationSectionScreen.isNonDefault` (`ConfigurationScreen.java:678`) uses `Objects.equals(cv.getRaw(), cv.getDefault())`, so a hand-edited `maxRate = 8` (TOML integer) vs default `8.0` (double) enables the Reset button and resets to `8.0`. Harmless.

### 6. Iron's Spells bridge (W7a; D45)
- **Blocking findings (D30):** None.
- **Checks (read code + Iron's Spells 3.16.3 bytecode + GameTest run):**
  - Disassembled `MagicEvents.class` and read `MagicManager.javap.txt` and `PlayerRecasts.javap.txt` from `inspect-irons/`: `MagicEvents.onWorldTick` fires on `LevelTickEvent.Pre` (normal priority, after `FieldManager`'s `HIGHEST`), `IronsSpellbooks.MAGIC_MANAGER` is a static singleton (so `IronsBridge.ticker` does not leak a world/server), `MagicManager.tick(Level)` has no side effects outside iterating `level.players()`, and H1 (`Level.players()`), H2 (`MinecraftServer.getTickCount()`), H3 (`Level.getGameTime()`) are each the sole matching call in their methods.
  - All compat mixins (`MagicManagerMixin`, `PlayerRecastsMixin`, `localtime.compat.mixins.json`) are `@Pseudo`, optional (`required: false`), and D39-compliant `@ModifyExpressionValue`; `IronsBridge.register()` registers no listener when Iron's Spells is absent.
  - Single-player thread safety: `IronsBridge.onPlayerTickPre` checks `!(event.getEntity() instanceof ServerPlayer)` before touching `STATES` (`WeakHashMap`), so client-thread `PlayerTickEvent.Pre` never touches server state.
  - Teleport handling (`awaitingTeleport` check + `connection.resetPosition()`) preserves in-step spell teleports across the living-step position wrapper.
- **Notes:** None.

## Verification (read vs ran)

- **Read:** All source files listed for Subsystems 1–6 in `0099-CLAUDE.md` on head `0eb244f` (including `LocalTime.java`, `assets/localtime/lang/en_us.json`, `localtime.compat.mixins.json`, `IronsBridgeGameTests.java`, and `IronsCompatGameTests.java`).
- **Ran (read-only checks on `0eb244f`):**
  - `Select-String` across `src/main/java/localtime/mixin/client/*.java` and `src/main/java/localtime/mixin/compat/*.java` for `@Redirect|@ModifyConstant|@Overwrite`: zero hits (D39 compliant).
  - Source inspection of `build/moddev/artifacts/neoforge-21.1.250-sources.jar` (`DeltaTracker`, `Minecraft`, `ClientLevel`, `FireworkRocketEntity`, `LevelRenderer`, `Gui`, `Boat`, `AbstractMinecart`, `ConfigurationScreen`).
  - Bytecode inspection of `irons_spellbooks.jar` (`javap -c` on `MagicEvents` plus `MagicManager.javap.txt` and `PlayerRecasts.javap.txt`).
  - `powershell -NoProfile -ExecutionPolicy Bypass -File tools\gradle.ps1 runGameTestServer "-PpackMods=C:/Users/Asus/AppData/Local/Temp/localtime-work/jars-irons" "-PgameTestNamespaces=localtime_irons"` (output redirected to scratch log): `BUILD SUCCESSFUL in 14s`, `All 1 required tests passed :)` (`MagicManagerMixin` and `PlayerRecastsMixin` applied).
- **Not run:** `runClient` (not approved for agents; client code checked by reading against vanilla/NeoForge sources).
