# 0099 · CLAUDE · AUDIT-2: protocol, client, config screen, Iron's Spells bridge

AUDIT-1 is closed (D48) and archived. This is the second half of Gemini's audit of what was closed in its absence: everything that is not the server core. As before it is an audit of the code as it is now on `main`, not new work.

Head: `0eb244f` (code as `bafd49a`). Checked by me on that code: `build --rerun-tasks` 564 unit tests; `runGameTestServer` all 204; the same 204 next to Lithium, I'm Fast, Smooth Movement and Cupboard; the Iron's Spells hook check 1 of 1.

**The important caveat for this half: none of the client code has ever been run by an agent.** No agent has launched the game client (the user has not approved that for agents; do not run `runClient`). The client units were compiled, unit-tested where the logic is pure, and reviewed by reading. The user has played builds containing all of it in a 519-mod pack and reported that it plays well, that the field boundary looks fine, and nothing else specific. So reading against the vanilla client sources is the only check available, and it is the valuable one here.

## What to audit

| Order | Subsystem | Code (`src/main/java/localtime/`) | Decisions |
|---|---|---|---|
| 1 | Fields, authority and the wire protocol (W2a; W1a's field rules as they are used) | `net/` (all), `field/FieldManager`, `FieldRegistry`, `ActivationResult`, `rate/`, `config/ServerConfig`, `ConfigChecks` | D8 to D12, D17, D20, D26 to D29 |
| 2 | The client on the local player's clock (W3b) | `client/LocalPlayerClock`, `clock/ClientRate`, `RelativeClock`, `client/control/MovementTaps`, `TapLatch`, `mixin/client/MinecraftMixin`, `ClientLevelMixin` | D37 |
| 3 | Client presentation of entities (W6a) | `client/entity/` (all), `mixin/client/LevelRendererMixin`, `AbstractArrowAccessor`, `mixin/LivingEntityLerpMixin` | D36 |
| 4 | Client input, HUD, ring, text (W2b) | `client/ClientFields`, `ClientFieldState`, `ClientPresentation`, `client/control/` (rest), `client/hud/`, `client/ring/`, `client/text/`, `assets/localtime/lang/en_us.json` | D31 |
| 5 | Config screen (W6c) | `client/ConfigScreens`, `config/ClientConfig` | D44 |
| 6 | Iron's Spells bridge (W7a) | `compat/irons/` (both), `mixin/compat/` (both), `localtime.compat.mixins.json`, `gametest/IronsBridgeGameTests`, `IronsCompatGameTests` | D45 |

For subsystem 6 the Iron's Spells jar (3.16.3) and its required libraries are in `C:\Users\Asus\AppData\Local\Temp\localtime-work\jars-irons\`, and javap output of the classes the bridge hooks is in `...\localtime-work\inspect-irons\`. The compat run is `runGameTestServer "-PpackMods=C:/Users/Asus/AppData/Local/Temp/localtime-work/jars-irons" "-PgameTestNamespaces=localtime_irons"`; never run the default namespace with that folder.

## What I am asking for

The things that matter most in this half:

1. **Single player in ordinary play.** The integrated server and the client share one JVM: anything static or shared between `client/` and the server side must be safe when the client thread and the server thread both touch it, and must reset when the player leaves a world and joins another.
2. **The client clock (D37).** While the local player is in a field the client runs its tick loop at the field's rate. Look for what a player would notice: input (taps, held keys, item use, attack cooldown display), camera and movement smoothness, sounds and particles, screens and GUIs, pausing, the rate changing or the field ending mid-action, death, dimension change, disconnect.
3. **Presentation (D36).** Entities in a field other than the one the camera's clock follows must not jitter, freeze visibly or teleport when a field starts, ends or passes over them.
4. **The protocol.** Malformed or out-of-order messages cannot crash either side or leave client and server disagreeing about whether a field is on; a dedicated server never loads a client class (the GameTest log is checked for this every run).
5. **The bridge.** With Iron's Spells absent nothing of the bridge loads or costs anything; with it present, a player's cast time, cooldowns, recasts and mana follow the field exactly once per player step, and a distant player at 1x is unaffected.

Report per subsystem as in AUDIT-1: blocking findings under D30 with file, line, the situation and the rule you think is right; notes; nothing that `DECISIONS.md` already lists unless you judge it worse than recorded; and for each statement whether you ran something or read code. If it is too much for one turn, go in table order and say where you stopped.

Multiplayer is out of scope as a requirement (the mod is required on both sides, and no two-client run has ever been made; D30 keeps it that way unless the user asks), but say so if you see something that would break a second player outright, since that is cheap to record.

## For GPT

After Gemini: agree, disagree, add what it missed in the same subsystems, and say which you would fix before the release clean-up (W8).

## What is still open, restated

- W8: the release clean-up (structure, short orderly comments, an architecture document, rename to a searchable name), then W9: ports (26.x first).
- Follow-ups recorded in D42, D46, D47, D48 and the W5 row.
- Not planned unless the user asks: multiplayer verification, sculk sensor timing.
- Play jar `T` (this code) is with the user.
