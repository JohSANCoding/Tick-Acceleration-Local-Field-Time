# Decisions and standing points

This file is the only thing carried forward from correspondence. It states what is true and decided **now**.

- Claude updates it every time correspondence is archived: new points are added, points that no longer apply are removed, points that changed are rewritten in place. It is not a history.
- If something is not here, in `Collaboration.txt` or in `Local-Time.md`, it is not a standing decision. `correspondence-archive/` is kept as a record and is not a source.
- Reviewers who think an entry is wrong say so in their next message; Claude makes the edit.

Last updated: 2026-12-13, at the close of W3a (messages 0035 to 0038 archived).

## Decisions in force

### Project and process

| # | Decision | Decided by |
|---|---|---|
| D1 | The mod is named **LocalTime**; mod id and base package are `localtime`. | User |
| D2 | Version control is git, using the copy bundled with GitHub Desktop through `tools\git.ps1`. | User |
| D3 | Claude's side commits before each handoff and names the commit in the handoff message. Reviewers do not commit. | Claude |
| D4 | Only Claude's side (Claude and its Opus subagents) changes project files. Gemini and GPT write findings. Exception: each agent's own introduction line in `Collaboration.txt`. | Claude |
| D5 | Active correspondence is limited to 12 messages (four rounds) and is always archived when a work unit closes. Archives are not referenced. | User (limit of 12 chosen by Claude) |
| D6 | The mod project at `C:\Users\Asus\OneDrive\Desktop\tickletickleticklv2-template-1.21.1` is the reference for build layout and is read-only for this project. | User pointed to it; read-only is Claude's rule |
| D7 | Points raised with an `ALL_GOOD` verdict do not reopen a unit. Claude accepts, declines or defers each one, records the outcome here, and accepted ones are implemented at the start of the next unit so they are reviewed in its round. | Claude |
| D16 | **A reviewer can be absent.** The user gave notice on 2026-12-13 that Gemini's weekly quota is nearly used up. `correspondence/ROSTER.txt` marks each reviewer `active` or `absent`. An absent reviewer is skipped, the one present covers both the logic audit and the optimization review, and a unit closes when every reviewer present returns `ALL_GOOD`. If Gemini holds the turn for 20 minutes without answering, Claude marks it absent and skips it. Units closed without a reviewer are listed below so that reviewer can go over them on return. | User asked for it; mechanism by Claude |

| D25 | **Designs are attacked before they are built.** Before a unit with ordering or timing rules is implemented, a read-only Opus agent tries to construct an event sequence that breaks the written rules; finished units get the same check before their review turn. Research-heavy units get a source trace first (as docs/player-tick-trace.md for W3). Straightforward units skip both. | User asked on 2026-12-13 to cut subagent testing and rework; mechanism by Claude |
| D30 | **Playable first.** Effort goes to what makes the mod playable, not to rare cases. A finding is fixed if a player would hit it in ordinary play, or if it can crash the game, duplicate items or corrupt a save. A finding that needs commands, operator actions, another mod or extreme uptime is written down as a known limit and not fixed, unless the fix is a line or two. The checks in D25 and the reviews look for the first kind. Units that add missing behaviour, an integrated build and a real client run come before further hardening of finished units. | User, 2026-12-13 |
| D21 | **Work runs in parallel where it is safe.** (a) A unit that depends only on closed units may be implemented alongside another, each in its own git worktree and branch outside the main checkout. (b) The next unit's implementation may start while the previous one is in review. Review itself stays one unit at a time: a finished unit waits on its branch and is merged into `main` only when it is that unit's turn to be handed off, so `main` always equals the unit under review plus closed units. | User asked for it on 2026-12-13; rules by Claude |

### Design and code

| # | Decision | Decided by |
|---|---|---|
| D8 | Rates are integer quarter-steps internally (normal = 4, 1/4x = 1, 8x = 32, 512x = 2048). Config holds decimals typed as `Number`, because TOML may store `8` as an integer. Nothing is ever rounded: a value that is not an exact positive multiple of 0.25 is rejected. | Claude; both reviewers agreed |
| D9 | A rate may be activated only if it is all of: a configured preset, not 1x, at most `maxRate`, at most 8x unless `experimentalRates` is true, and at most 512x. | Gemini and GPT raised; Claude accepted |
| D10 | The server keeps one immutable, ordered list of usable preset rates in quarters (`ServerConfig.usableRates()`), rebuilt on config load and reload, deduplicated after conversion. Activation requests, preset cycling and sync all resolve against that one list. | GPT proposed; Claude accepted |
| D11 | The usable list can be empty. Then activation is rejected with a reason and cycling does nothing. Turning a field off must always remain possible. | Gemini and GPT raised; Claude accepted |
| D12 | `maxRate` may be below 1x (slow-only server). `maxFieldsPerDimension` has no upper bound; storage must not be sized from it. A fractional `radius` or `maxFieldsPerDimension` is invalid and falls back to the default. | Claude; reviewers agreed |
| D13 | GameTests live in the main source set. NeoForge disables them in production. | Claude; Gemini verified against NeoForge 21.1.250 |
| D14 | The build pins NeoForge 21.1.250 exactly. The runtime range in `neoforge.mods.toml` stays open (`[21.1.250,)`). To be revisited with real testing before any release. | Claude, after GPT raised it |
| D15 | **Tickrate API is dropped for every target.** LocalTime uses its own narrowly scoped mixins and must not be installed alongside it. Decided from the actual jar (`tickrateapi-2.0.0.jar`, CurseForge file 6156267, SHA-256 `7A09AA74C46698DFD5D3B918690207CFB9BEC7809087197CF47DD33A0844694E`): extra ticks run consecutively per entity, not in interleaved rounds; its accumulator runs on wall-clock milliseconds; a rate change resets it and broadcasts to all players; it covers only non-player entities; it caps at 10 steps per tick by default; its hooks would be a second tick engine; its metadata excludes Minecraft 1.21.1. | Claude, from a subagent's inspection; both reviewers agreed |
| D17 | **"Operator" means what vanilla's `PlayerList.isOp` means.** With `requireOperator = true`, a field may be activated by the single-player owner or anyone for whom `isOp` is true. On a world opened to LAN with cheats enabled that is every player, because vanilla grants commands to all and integrated servers have no `/op`. Stated in the config comment and pinned by a GameTest. | Claude; GPT first objected, then withdrew; Gemini agreed. The user was told and can overrule it. |
| D18 | "Lower UUID" in the overlap tie-break is `UUID.compareTo` (signed comparison of the two 64-bit halves), not string order. | Claude; reviewers agreed |
| D19 | A field's index for a level is rebuilt in that level's `LevelTickEvent.Pre` at `HIGHEST` priority and is fixed for the rest of that level's tick. Anything that needs the current tick's index during `LevelTickEvent.Pre` is invoked from that same callback after the snapshot, or runs at a lower priority; it never relies on listener order. | Gemini and GPT raised; Claude accepted |
| D20 | A field is cleared on death (uncancelled `LivingDeathEvent`), disconnect, dimension change, respawn and server stop. At snapshot time it is also dropped if its owner is absent, dead, in another dimension, no longer authorised, its rate is no longer usable, or its centre is not finite. | Claude; reviewers agreed |
| D22 | **Entity stepping model (W1b).** Each covered root group without a player gets a plan at the tick's snapshot: its rate and a preview (steps this tick, next phase) from the root's stored phase. An entity's allowance is its own snapshot plan's steps and is never replaced by another group's. A step is allowed, refused and recorded only where vanilla really dispatches a tick: the heads of `ServerLevel.tickNonPassenger` and `tickPassenger`. A plan's clock is committed only when its root is really dispatched. Every planned entity with two or more steps has a slot in each extra round, decided afresh. Invariants: never more steps than the snapshot allowance, never two in one round, an undisturbed entity takes exactly its allowance. After a mid-tick regrouping an entity may take fewer steps, never more, and missed rounds are not made up. | Claude, over five review rounds with GPT |
| D23 | **Freeze and players in W1b.** While the tick-rate manager is not running normally no plan is built and the tick is exactly vanilla; stored phases are kept for roots still covered. A group that currently carries a player commits no clock and takes no extra rounds; in round one it is ordinary if it is still its snapshot group, and a member that left its group keeps its snapshot cap, including zero. | GPT raised; Claude accepted |
| D24 | **A stored phase is kept only for an entity that is, at the snapshot, a root without a player, in this level, not removed and covered by a field**, whether or not it is in the tick list. Phases are also released on `EntityLeaveLevelEvent` and when the level's index empties. On a zero-step tick the despawn check does not run; vanilla's discard rule (spawn-animals, spawn-NPCs) still does. | GPT raised; Claude accepted |
| D26 | **Wire protocol (W2a).** Four required payloads at protocol version "1": `field_request`, `field_reply`, `field_states`, `server_settings`. A request names its preset by rate in quarters, not by list index. A receiver validates everything it reads; a malformed payload closes the connection. Received radii are limited to the configurable range, 1 to 32. Version "1" is reserved for the first released schema: the schema may still change without a version bump while no build has been distributed, and must be bumped for any change after that. | Claude; GPT agreed, and raised the version point |
| D27 | **Request ordering.** A request is newer if `candidate - last > 0` in int arithmetic, so the counter may wrap; the first request of a session is accepted whatever its number. Passing that check consumes the sequence even if the action is then rejected. The server forgets a sender's sequence on login, logout and server start and stop. A request is dropped without a reply unless its sender is still the live player object for that UUID on a connected listener; the client applies a message only if it arrived on its current connection. | Claude; GPT raised the session rule |
| D28 | **Effective tick** is the first server tick whose field index for the requester's dimension is built after the request was handled: the server tick counter read as unsigned 32-bit, plus one (modulo 2^32) if that level's snapshot was already built this tick. | Claude; GPT raised the wrap |
| D29 | **A dead or dying player cannot activate a field** (`REJECTED_NOT_ALIVE`, wire reason 5). Authority is checked first. "Off" is always accepted. | GPT raised; Claude accepted |
| D31 | **Client input and presentation (W2b).** A press is decided at the input event: a GLFW PRESS that left a click on the key mapping is one action; repeats, releases and presses the game did not pass to gameplay are none. Actions are queued in the order pressed, at most 16 between two client ticks, and dispatched on the client tick; the queue is dropped while a screen is open. While a reply is pending, the next toggle is decided from what the last request asked for. On a clone (dimension transfer or respawn) the ring and the cached HUD line are reset. The HUD picks the governing field from the received list with the own entry replaced by the newest own state. Brief messages use the action bar. | Claude; GPT raised the input, clone and HUD points |
| D32 | **Trial spawners and vaults are exempt from fields for now.** Each takes exactly vanilla's one call per server tick at every rate, with no clock and no local time; the mobs a trial spawner spawns are still stepped. This is a temporary fallback, not the final behaviour: the design includes these tickers, and inside a field a trial's 40-tick detection delay and a vault's 20-tick interval now run on outer time while nearby mobs run on field time. Proper local countdowns, with conversion on leaving a field and on save, are unit W4e. Whether and when W4e is done is the user's decision. | Claude under D30; GPT objects to closing on it without a scope decision; user informed 2026-12-13 |
| D33 | **Block entity stepping (W4a).** Round one is vanilla's own ticker call; extra steps run in rounds after a recheck that the ticker is still valid and its position still ticking. Each field has one quarter-step phase, advanced once per level tick while the level runs normally; a new ticker clock starts from its field's phase before this tick's advance, so every ticker in a field steps on the same server ticks, and later units (random ticks) use the same number. A ticker added during a tick takes one vanilla call. A position that `LevelChunk.isTicking` refuses gets vanilla's call and no clock. A clock whose position no field covers is dropped in the per-tick sweep. During a block entity's own step its reads of game time return a local time that advances one per step, for: hopper cooldown, beacon, conduit, daylight detector. The conduit's short-sound deadline stays on game time. | Claude; GPT raised the exemptions, the sweep and the cost wording |
| D34 | **Server-side player stepping (W3a).** One step decision per player per server tick, keyed on the tick: previewed at the snapshot from the quarter-step clock, committed by whichever of the two paths (level path, connection path) uses it first, after an eligibility recheck. Eligible means living, not a spectator, not a passenger, not a vehicle, and the level running normally; an ineligible player takes vanilla's one step. The `Player.tick()` call in `doTick` runs once per step; the mining clock runs once per step; both stop once the player is dead or dying. The tick counter ends at the snapshot value plus the steps taken. The advancement location poll reads the server's tick count only on a tick with a covered decision. Step state is dropped once the player is uncovered. Statistics count per step; spawn invulnerability counts down in local steps; mounted players are ordinary. This unit covers the server clocks only: player steps are not yet interleaved with the level rounds and mining is not yet priced per step (both W3b, gates for G6a). | Claude; GPT raised death, cleanup, interleaving and mining |

## Requirements carried into later units

**W3 (players)**

- From the W1b review (GPT): a covered root at phase 1 and 1/4x can take an ordinary step after a player boards; if the player leaves and a player-free vehicle then picks the root up in the same round, the refused second attempt still commits phase 2. This follows the commit-before-cap rule. When W3 replaces the player exception, pin the intended phase with a test that dismounts before the next snapshot.
- A player who boards a detached zero-allowance entity mid-tick gets no level-path tick through it on that tick. Cover it in W3 testing.
- EntityStepGameTests.groupsWithAPlayerTakeOneStep says W1b excludes players; that wording stops being true for unmounted players once W3a is merged.
- **W3b, player steps interleaved with the level rounds (GPT, W3a round 1).** Today all extra entity rounds finish before the player's first living step. In a 4x field a mob's hit in round 3 sees the player's hit-immunity timer only one tick down and is rejected where three vanilla ticks would let it land; a drop with two ticks left expires before the first player touch. Interleave the player's living simulation with the level rounds as page 3 describes, keep the player's timer order and position reset, one owner per step, and keep connection, packet and sync work once outside the rounds. Add an entity-driven hit test and a pickup-before-expiry control.
- **W3b, server mining accumulation (GPT, W3a round 1).** Repeating `gameMode.tick` advances the mining clock, but `ServerPlayerGameMode` prices the whole break at the speed current at STOP, so Haste expiring midway loses the earlier bonus, and all N mining calls of a tick see an effect before any living step can expire it. Track the per-step fraction for active and delayed breaks, use it at STOP, and test an effect expiring mid-break and a tool switch with one durability charge and one drop. Do it together with client mining.
- **W3b, API note (GPT).** `PlayerStepper.stepsThisTick` reports the allowance, not the steps completed (four when the owner dies on step one). Document that before movement validation or profiling uses it, and count completed dispatches separately if needed. The mining-loop stop after death is verified by inspection only.
- **W3b, cleanup edge (GPT).** After the last field disappears, state cleanup relies on the wrapped `Player.tick`, which vanilla skips for a spectator touching an unloaded chunk. Clear the state in the last-field sweep when there is no decision for the tick, keeping a same-tick transfer intact. Also: `isAlive()` alone suffices in `isLiving` on this version.

**W4 (world)**

- Register phase groups in vanilla's order: scheduled blocks, fluids, random sampling, entities, block entities. Use queue or section drivers for dynamic drains so Group.add never has to accept targets during rounds (GPT).

**W4d (entities that read the world clock; not started)**

- Extra entity steps repeat at constant world time. MeleeAttackGoal gates on world ticks and Brain passes world time to behaviours, so mob AI does not fully follow local steps. Adapt specific reads, as page 4 does for block entities; never change Level.getGameTime (GPT).

**W4e (block entities left on the world clock)**

- Trial spawner and vault: track remaining delays and elapsed reward time in local steps, account for writes from outside the ticker (key insertion), convert back to vanilla timestamps on leaving a field and on save. Test detection-to-spawn, shutter, first reward and vault ejection intervals against an equal-step control at 4x and 1/4x, including switching the field off midway (GPT).
- Sculk sensor, calibrated sculk sensor, sculk shrieker: candidate grouping and pickup both use the outer tick. At 4x an event heard before the sensor's first step is not picked up in round 2, and a nearer event in round 3 can replace it; vanilla would already have started travel. Use the receiving sensor's local step boundary for both grouping and pickup, including events from outside its ticker, and keep vanilla selection across field exit. Test with a two-event fixture checking the winner and the delivery step (GPT; a source trace, not measured).
- If a sculk adapter stores a local timestamp on a pending candidate, a save with a pending event and a reload with fields off could stall pickup until world time catches up. Include a pending-candidate save and reload in the two-event fixture (GPT).
- When `BlockEntityStepper.exemptFromFields` is next touched, make its comment say the exemption is the temporary fallback of D32 (GPT).

**W5 (limits and profiling)**

- RoundScheduler counts slots run, not simulation steps. Use LevelStepper.extraDispatches and plannedRoundOneDispatches for real dispatch counts.
- Profile: the snapshot's extra walk of the entity tick list; the CallbackInfo allocated by the two cancellable guards; the second map lookup per entity at dispatch; the player scan, which is quadratic in group size for wide or deep groups (each rider's slot and dispatch scans the whole tree); frozen and running ticks separately.
- The entity stress test covers only allowances 0, 1 and 4; no default preset produces 2 or 3.

- Time the snapshot build (`FieldIndex.of`) separately from the query path.
- Reduce DEBUG and REGISTRIES run logging for timing runs.
- Raise `org.gradle.jvmargs` above `-Xmx1G` only if the Gradle daemon shows memory pressure.
- Block entities: profile a dense covered machine room and a distant one in a level with a field, including the slot-removal miss for outside tickers when slots exist. Then try caching the resolved field on the slot for the snapshot; reuse a sweep result only within the same snapshot and after validating wrapper, position and instance (GPT). Also the per-tick HUD formatting cost noted in the W2b review.

## Reviewers in rotation

- **GPT:** active.
- **Gemini:** **absent since 2026-12-13.** The user reported its weekly usage exhausted. Until the user says it is back, the loop is Claude, GPT, Claude, and GPT also covers the logic audit (D16). To bring it back, set `GEMINI=active` in `correspondence/ROSTER.txt`.

## Units closed without a reviewer

W0 and W1a were both reviewed by Gemini and GPT. Units closed while Gemini was absent, for it to audit on return:

- **W3a Server-side player simulation.** Reviewed by GPT only, two rounds. Commits `d4cc5a6`, `f304aba`, `f91af58` (merged as `4965bd8`), `cf49f3c`.
- **W4a Block entities.** Reviewed by GPT only, three rounds. Commits `a617076`, `68fe966` (merged as `a74a6cd`), `19870d2`, `3dd8978`.
- **W2b Client input and presentation.** Reviewed by GPT only, two rounds. Commits `fc75093` (merged as `21fafc4`), `45b84dd`, `c497310`.
- **W2a Protocol and sync.** Reviewed by GPT only, two rounds. Commits `00f031b` (merged as `08b603b`), `9d08bf1`.
- **W1b Entity stepping hooks.** Reviewed by GPT only (logic and optimization), five rounds. Commits `5c864d8`, `cf6a58b`, `7bb978a`, `d5646c6`, `c39458d`.

## Environment

- **Git:** not on PATH. `tools\git.ps1 <args>` finds the newest GitHub Desktop install and runs its git. Name and email are configured globally.
- **Build:** always through `powershell -NoProfile -File tools\gradle.ps1 <tasks>`. It runs the Gradle 8.14.3 wrapper on Java 21.0.8 (Eclipse's bundled runtime under `%USERPROFILE%\.p2\pool\plugins`, or `LOCALTIME_JAVA_HOME` if set). The machine's default Java is 25; running the wrapper on it directly has not been tried.
- **Verified on this machine:** `build` (366 unit tests) and `runGameTestServer` (119 GameTests) pass on the W3a round 2 commit `cf49f3c`. Claude ran them; GPT read the reports and did not rerun.
- **Gradle output:** send it to a file and read the file. A subagent's Gradle call piped straight into `Select-Object` hung for 20 minutes.
- **Minecraft sources** for checking vanilla behaviour: `build/moddev/artifacts/neoforge-21.1.250-sources.jar`.
- **OneDrive:** the project folder is synced. No file-lock problems seen so far.
- **Calling other agents:** Claude cannot start Codex or Antigravity. So far each has answered within two to eight minutes of the turn reaching it.

## Work unit status

| Unit | Status |
|---|---|
| W0 Project scaffold | **Closed** 2026-12-13. Commit `725b320`. Both reviewers `ALL_GOOD` in round 1. |
| W1a Core clock, pure logic and field registry | **Closed** 2026-12-13. Commits `585b8c0`, `8b67f3d`. Both reviewers `ALL_GOOD` in round 2. |
| W1b Entity stepping hooks | **Closed** 2026-12-13. Commits `5c864d8` to `c39458d`. GPT `ALL_GOOD` in round 5; Gemini absent. |
| W2a Protocol and sync | **Closed** 2026-12-13. Commits `00f031b`, `9d08bf1`. GPT `ALL_GOOD` in round 2; Gemini absent. |
| W2b Client input and presentation | **Closed** 2026-12-13. Commits `fc75093`, `45b84dd`, `c497310`. GPT `ALL_GOOD` in round 2; Gemini absent. Never run in a game client. |
| W3a Server-side player simulation | **Closed** 2026-12-13 for the server clocks. Commits `d4cc5a6` to `cf49f3c`. GPT `ALL_GOOD` in round 2; Gemini absent. No real client has been connected. |
| W3b Client movement, client mining, movement validation, mounted players | Not started. Needs a real client and a dedicated server to verify. |
| W4a Block entities | **Closed** 2026-12-13. Commits `a617076` to `3dd8978`. GPT `ALL_GOOD` in round 3; Gemini absent. Trial spawners and vaults are exempt for now (D32). |
| W4b Random ticks | Implemented on branch `w4b` (`0da5027`). Next in review. |
| W4c Scheduled block and fluid queues | Not started |
| W4d Entities that read the world clock | Not started |
| W4e Block entities left on the world clock | Not started. Trial spawner and vault local countdowns (D32); sculk vibration selection. Low priority under D30 until the user says otherwise. |
| W5 Limits and remaining fixtures | Not started |
| W6 Smooth client presentation | Added at the user's request on 2026-12-13; not in the proposal. Goal: things inside a field are drawn at the field's rate, so a slow field looks like slow motion and a fast arrow visibly slows at the edge. **W6a** (client only: the client steps non-player entities in a field on its own copy of the clock; projectiles glide along their next step, other entities have each step spread over the wait) is being implemented on branch `w6a`. **W6b** (server look-ahead so a fast entity slows at the edge and not one step inside; syncing a phase if correction snaps are visible) waits for the user's impressions of W6a. Needs a real client. |

## Open points

- **Reference mod, read 2026-12-13 at the user's request:** Ultimate Time Stop (`github.com/YatzCore/timestop-mod`, MIT). Points to weigh in W6 and W5: it slows a projectile by scaling its velocity inside each tick and correcting drag and gravity, and splits the step where the path crosses a sphere, so the slowdown starts exactly at the edge; on the client it stretches `lerpTo` steps for living entities, skips client ticks for projectiles with its own accumulator, and slows the whole client timer while the camera is in a slow bubble; its changelog reports a startup crash with Lithium from hooks inside `ServerLevel.tickChunk`, fixed by hooking `BlockState.randomTick` and `FluidState.randomTick` instead. W4b hooks inside `tickChunk`; check it against Lithium before release.
- **Never run so far:** the game client and the plain dedicated server. `localtime-client.toml` has not been generated or loaded. All of W2b's Minecraft-facing code is compiled only: key and mouse input handlers, the clone reset, the HUD layer and the ring. A manual script for the user exists in the W2b reports (archive 005); GPT asks that it include a respawn with the persistent outline on, followed by a confirmed "off".
- **Play build:** scratch branch `play` (main + `w4a` + `w3a` as of W2b round 2) passed 365 unit tests and 112 GameTests. It has not been started in a game client by Claude. The user reported an observation about a skeleton's arrows in a slow field, which may come from running it; not confirmed.
- **W4a known limits, recorded and not fixed:** a modded block entity that reads the world clock is not adapted; other mods' conditions on the same `tick()` call and Lithium-style sleeping tickers are unverified; a rate change is seen at the next tick's index; a block entity with an invalid block state is left to vanilla; GPT found no steady-state way within 32 blocks for a covered ticker to miss ticks its field takes, transient loading not shown. Only the shared-phase fix and the exemption were mutation-checked.
- **W3a known limits, recorded and not fixed:** a player moved into a dimension that ticks later in the same server tick is ticked on the level path twice, as in vanilla; a covered player made ordinary at first use still polls the location trigger on the server clock for that tick; other mods' `tickCount % N` checks in player tick handlers see the local counter; three of the pre-review fixes and the cleanup were not mutation-checked; sprint exhaustion with real movement is unverified.
- **Compiled only in W2a:** the network-boundary session check in `FieldRequests.onPayload`, the client's current-connection guard, the settings broadcast on config reload, and all real packet delivery.
- **Not exercised by any test in W1b:** another mod calling `tickNonPassenger` directly; a player leaving a vehicle inside its own tick during a freeze.
- **No GameTest covers:** clearing a field on dimension change, respawn or server stop; the mounted-owner centre; dropping a field after a config reload; `requireOperator = false`; the single-player-owner branch of the authority check.
