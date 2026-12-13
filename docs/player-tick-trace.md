# Player tick trace: Minecraft 1.21.1 + NeoForge 21.1.250

Source: `neoforge-21.1.250-sources.jar` (copied and extracted to `w3-trace\src`). All line numbers refer to files under
`w3-trace\src\net\minecraft\...` (or `net\neoforged\...`) in that extraction. References use `Class.method (file line N)`.
Statements marked **[inference]** were reasoned, not read directly. Everything else was read in the source.

---

## A. Server side: who calls what, once per server tick, for one player

### A.0 Where packets are handled (before the tick)

- Every serverbound game packet handler starts with `PacketUtils.ensureRunningOnSameThread(packet, this, level)`. Off the
  main thread it does `executor.executeIfPossible(() -> packet.handle(processor))` and throws
  `RunningOnDifferentThreadException` (PacketUtils.ensureRunningOnSameThread, PacketUtils.java lines 31-49).
- The server main loop calls `tickServer(...)` and then `waitUntilNextTick()` (MinecraftServer.runServer, MinecraftServer.java
  lines 713, 718); `waitUntilNextTick` runs `runAllTasks()` then `managedBlock(() -> !haveTime())` (MinecraftServer.java
  lines 833-835).
- **[inference]** So `handleMovePlayer`, `handlePlayerAction`, `handleInteract` and so on run in the gap between two
  `tickServer` calls, never inside `tickChildren`. Within one gap, several move packets from one client can be handled back to back.

### A.1 Order within one `MinecraftServer.tickServer`

`MinecraftServer.tickServer (MinecraftServer.java 927-959)`:
1. `tickCount++` (929); `EventHooks.fireServerTickPre` (930); `tickRateManager.tick()` (931); `tickChildren` (932).
2. Autosave countdown (939-947); `EventHooks.fireServerTickPost` (958).

`MinecraftServer.tickChildren (MinecraftServer.java 1033-1087)`:
1. `p.connection.suspendFlushing()` for every player (1034).
2. `getFunctions().tick()` (1036).
3. For each `ServerLevel` (1039-1063): time sync if `tickCount % 20 == 0` (1042-1046); `EventHooks.fireLevelTickPre` (1049);
   **`serverlevel.tick(hasTimeLeft)`** (1052); `fireLevelTickPost` (1058).
4. **`this.getConnection().tick()`**, the connection tick (1066).
5. `this.playerList.tick()` (1068): only re-broadcasts latency every 600 ticks (PlayerList.tick, PlayerList.java 545-550).
6. GameTest ticker, `tickables` (1069-1077).
7. `chunkSender.sendNextChunks(player)` + `resumeFlushing()` per player (1081-1084).

So per server tick, for one player: **(level loop → `ServerPlayer.tick()`)**, then **(connection tick → `ServerPlayer.doTick()`)**.
The level loop for every dimension finishes before the connection tick. Packets are handled outside both (A.0).

### A.2 Level path: `ServerLevel.tick` → `tickNonPassenger` → `ServerPlayer.tick()`

`ServerLevel.tick (ServerLevel.java 336-437)`, in order: world border, weather (342-345, only if `runsNormally`); sleep
skip (348-359); time (362-364); `blockTicks.tick`, `fluidTicks.tick` (369-372); raids (377-379);
**`getChunkSource().tick(hasTimeLeft, true)`** (382), which runs `ServerChunkCache.tick` → `chunkMap.tick()`
(ServerChunkCache.java 325). That reaches `ChunkMap.tick()` (ChunkMap.java 1151): `trackedentity.updatePlayers(...)` (1164,
1180) and `serverEntity.sendChanges()` (1174), the **entity tracking** step. Next come block events (385), then the entity
loop (403-429), `tickBlockEntities()` (431) and `entityManager.tick()` (435).

Entity loop (403-429) for each entity in `entityTickList`:
- skip if removed; `shouldDiscardEntity` (405); skip if `tickratemanager.isEntityFrozen(e)` (407). `TickRateManager.isEntityFrozen`
  returns `!runsNormally() && !(entity instanceof Player) && entity.countPlayerPassengers() <= 0` (TickRateManager.java 63-65), so
  players are never frozen.
- `checkDespawn()` (409).
- only if `inEntityTickingRange(chunkPos)` (411): if it has a vehicle that is alive and still holds it, **return** (414-416). It
  is then ticked as a passenger. Otherwise `stopRiding()` (418) and `guardEntityTick(this::tickNonPassenger, e)` (423).

`ServerLevel.tickNonPassenger (ServerLevel.java 769-785)`:
```
p_entity.setOldPosAndRot();            // 770
p_entity.tickCount++;                  // 772
if (!EventHooks.fireEntityTickPre(p_entity).isCanceled()) {   // 776 (NeoForge)
    p_entity.tick();                   // 777  -> ServerPlayer.tick()
    EventHooks.fireEntityTickPost(p_entity);                  // 778
}
for (Entity e : p_entity.getPassengers()) this.tickPassenger(p_entity, e);   // 782-784
```
**`Entity.tickCount` for a player advances here (level path), not in `doTick`.**

`ServerPlayer.tick() (ServerPlayer.java 510-546)` overrides and **does not call `super.tick()`**. Line by line:
| line | code | nature |
|---|---|---|
| 511 | `this.gameMode.tick();` | server block-breaking clock (`ServerPlayerGameMode.gameTicks`) |
| 512 | `this.wardenSpawnTracker.tick();` | warden warning cooldown/decay (WardenSpawnTracker.tick, WardenSpawnTracker.java 45-56) |
| 513 | `this.spawnInvulnerableTime--;` | spawn invulnerability (initial 60, ServerPlayer.java 195) |
| 514-516 | `if (this.invulnerableTime > 0) this.invulnerableTime--;` | **hurt immunity for server players lives here** |
| 518 | `this.containerMenu.broadcastChanges();` | UI sync |
| 519-522 | close the container if `!stillValid` | UI |
| 524-535 | spectator camera follow, `getChunkSource().move(this)` | tracking |
| 537 | `CriteriaTriggers.TICK.trigger(this)` | advancements |
| 538-540 | `CriteriaTriggers.LEVITATION.trigger(..., this.tickCount - this.levitationStartTime)` | advancements |
| 542 | `trackStartFallingPosition()` (654-661) | advancement bookkeeping |
| 543 | `trackEnteredOrExitedLavaOnVehicle()` (663-675) | advancement bookkeeping |
| 544 | `updatePlayerAttributes()` (548-566) | creative reach modifiers |
| 545 | `this.advancements.flushDirty(this)` | advancement sync |

### A.3 Connection path: `ServerConnectionListener.tick` → `Connection.tick` → `ServerGamePacketListenerImpl.tick`

- `ServerConnectionListener.tick (ServerConnectionListener.java 165-192)`: for each connected `Connection`: `connection.tick()` (174).
- `Connection.tick (Connection.java 418-439)`: `flushQueue()` (419); `if (packetListener instanceof TickablePacketListener t) t.tick()`
  (420-422); disconnection handling (424-426); `channel.flush()` (428-430); every 20 ticks `tickSecond()` (432-434).
- `ServerGamePacketListenerImpl.tick (ServerGamePacketListenerImpl.java 256-319)`, line by line:
| line | code |
|---|---|
| 257-260 | send `ClientboundBlockChangedAckPacket(ackBlockChangesUpTo)` if pending |
| 262 | `resetPosition()` → `firstGood{X,Y,Z} = lastGood{X,Y,Z} = player position` (331-338) |
| 263-265 | `player.xo/yo/zo = player.getX/Y/Z()` |
| **266** | **`this.player.doTick();`** |
| 267 | `player.absMoveTo(firstGoodX, firstGoodY, firstGoodZ, yRot, xRot)`: **puts the player back where it was before `doTick`** |
| 268 | `this.tickCount++` (listener-local counter) |
| 269 | `knownMovePacketCount = receivedMovePacketCount` |
| 270-279 | floating kick: if `clientIsFloating && !sleeping && !passenger && !dead`, `++aboveGroundTickCount > getMaximumFlyingTicks(player)` → disconnect |
| 281-303 | vehicle: `lastVehicle = getRootVehicle()`; if controlled by this player, reset `vehicleFirstGood*`/`vehicleLastGood*` to the vehicle position and run the vehicle floating kick |
| 305 | `keepConnectionAlive()` (ServerCommonPacketListenerImpl.java 134-149: wall-clock `Util.getMillis()`, 15000 ms) |
| 306-312 | `chatSpamTickCount--`, `dropSpamTickCount--` |
| 314-318 | idle kick: `Util.getMillis() - player.getLastActionTime() > idleTimeout*60000` (wall clock) |

`getMaximumFlyingTicks (321-329)`: `ceil(80 * max(0.08 / gravity, 1))`, which is 80 for default gravity.

### A.4 `ServerPlayer.doTick()` line by line (ServerPlayer.java 568-642)

| line | code | nature |
|---|---|---|
| 570-572 | `if (!isSpectator() \|\| !touchingUnloadedChunk()) super.tick();` → **`Player.tick()`** | **all living simulation** |
| 574-582 | for each inventory slot with `isComplex()` item, send its `getUpdatePacket` (maps) | sync |
| 584-591 | `ClientboundSetHealthPacket` if health / food / saturation-zero changed (`lastSentHealth`, `lastSentFood`, `lastFoodSaturationZero`) | sync |
| 593-621 | scoreboard criteria HEALTH, FOOD, AIR, ARMOR, EXPERIENCE, LEVEL if changed | bookkeeping |
| 623-626 | `ClientboundSetExperiencePacket` if `totalExperience != lastSentExp` | sync |
| 628-631 | drop `flying` if `!mayFly()`, `onUpdateAbilities()` | abilities |
| 633-635 | `if (this.tickCount % 20 == 0) CriteriaTriggers.LOCATION.trigger(this)` | advancements |

### A.5 `Player.tick()` for a server player (Player.java 256-336)

| line | code |
|---|---|
| 257 | `EventHooks.firePlayerTickPre(this)` (NeoForge `PlayerTickEvent.Pre`) |
| 258-261 | `noPhysics = isSpectator()` |
| 263-265 | `takeXpDelay--` |
| 267-281 | `sleepCounter` (cap 100 while sleeping; `EventHooks.canEntityContinueSleeping` 273; post-wake count to 110) |
| 283 | `updateIsUnderwater()` |
| **284** | **`super.tick()` → `LivingEntity.tick()`** |
| 285-288 | close the container if `!stillValid` (server) |
| 290 | `moveCloak()` |
| 292 | **`this.foodData.tick(this)`** (server only) |
| 293-309 | stats: `PLAY_TIME`, `TOTAL_WORLD_TIME`, `TIME_SINCE_DEATH`, `CROUCH_TIME`, `TIME_SINCE_REST` (NeoForge-patched condition 305) |
| 313-317 | world-border clamp |
| **319** | **`this.attackStrengthTicker++`** |
| 320-327 | reset the ticker if the main-hand item changed |
| 329 | `turtleHelmetTick()` (adds WATER_BREATHING 200) |
| **330** | **`this.cooldowns.tick()`** (ItemCooldowns) |
| 331 | `updatePlayerPose()` |
| 332-334 | `currentImpulseContextResetGraceTime--` |
| 335 | `EventHooks.firePlayerTickPost(this)` |

### A.6 `LivingEntity.tick()` (LivingEntity.java 2453-2579)
- 2454 `super.tick()` → `Entity.tick()` → `baseTick()` (Entity.java 430-432), which is overridden by `LivingEntity.baseTick`.
- 2455 `updatingUsingItem()` → `updateUsingItem` (3137-3163): `useItemRemaining = EventHooks.onItemUseTick(...)` (3153); `onUseTick` (3155);
  `if (--this.useItemRemaining <= 0 && !isClientSide && !useOnRelease()) completeUsingItem()` (3160-3161).
- 2456 `updateSwimAmount()`.
- 2457-2490 (server): arrow and stinger removal timers (`removeArrowTime--`, `removeStingerTime--`); `detectEquipmentUpdates()` (2482);
  `if (tickCount % 20 == 0) getCombatTracker().recheckStatus()` (2483-2485); bed check (2487-2489).
- 2492-2494 **`aiStep()`** (Player.aiStep).
- 2496-2559 body/head rotation, `tickHeadTurn`.
- 2563-2567 **`fallFlyTicks++`** while `isFallFlying()`, else 0.
- 2573-2578 `refreshDirtyAttributes()`, scale.

### A.7 `LivingEntity.baseTick()` (LivingEntity.java 395-509) and `Entity.baseTick()` (Entity.java 434-496)
`LivingEntity.baseTick`: 402 `EnchantmentHelper.tickEffects(serverlevel, this)`; **405 `super.baseTick()`**. Then:
- 414-415 `isInWall()` → `hurt(inWall, 1)`; 416-424 world border damage (players).
- 427-428 **air**: `CommonHooks.onLivingBreathe(this, air - decreaseAirSupply(air), increaseAirSupply(air) - air)`; vanilla block
  429-457 is disabled by `if (false)`. In NeoForge `CommonHooks.onLivingBreathe` (CommonHooks.java 1382-1419): posts
  `LivingBreatheEvent`, then refills or consumes air. If `airSupply <= 0`, it posts `LivingDrownEvent` with default
  `isDrowning = airSupply <= -20`, damage 2.0 (LivingDrownEvent.java 51-52). When drowning: `setAirSupply(0)`,
  `hurt(drown, 2.0)` (1399-1413).
- 459-465 `onChangedBlock` when the block position changes.
- 468-470 extinguish in water/rain/powder snow.
- **472-474 `hurtTime--`**.
- **476-478 `if (invulnerableTime > 0 && !(this instanceof ServerPlayer)) invulnerableTime--;`**: excludes server players.
- 480-482 `tickDeath()` when dead (`deathTime++`, 565-571).
- 484-488 `lastHurtByPlayerTime--`; 494-500 `lastHurtByMob` expiry uses `this.tickCount - lastHurtByMobTimestamp > 100`.
- **502 `tickEffects()`** (800-837) → `MobEffectInstance.tick` (MobEffectInstance.java 223, `tickDownDuration` 230/246);
  `MobEffectEvent.Expired` posted on expiry (808).

`Entity.baseTick` (434-496): 437-439 stop riding a removed vehicle; **441-443 `boardingCooldown--`**; **448 `handlePortal()`**;
453-454 `wasInPowderSnow = isInPowderSnow; isInPowderSnow = false`; 455-457 fluid state, eyes, swimming;
**460-478 fire**: `if (remainingFireTicks % 20 == 0 && !isInLava()) hurt(onFire, 1)`, `remainingFireTicks - 1` (or `-4` if fire
immune); clears `ticksFrozen` while burning; **480-483 lava**: `lavaHurt()` (ignite 15 s, `hurt(lava, 4)`);
**485 `checkBelowWorld()`** → `LivingEntity.onBelowWorld` → `hurt(fellOutOfWorld, 4)` (LivingEntity.java 1986-1988);
487 shared on-fire flag.

### A.8 `LivingEntity.aiStep()` (LivingEntity.java 2721-2853) and `Player.aiStep()` (Player.java 533-...)
`Player.aiStep`: 534-536 `jumpTriggerTime--`; 538-550 peaceful regen (`tickCount % 20 == 0` heal, saturation; `tickCount % 10 == 0` food);
552 `inventory.tick()`; **554 `super.aiStep()`**; 564-586 touch entities in the inflated AABB (XP orbs: one random orb per call,
other entities `touch`).
`LivingEntity.aiStep`: 2722-2724 `noJumpDelay--`; 2726-2736 lerp (not used for a server player: `isControlledByLocalInstance()`
→ `isEffectiveAi()` → `!isClientSide` = true, Entity.java 3215-3221); 2761-2769 `serverAiStep()` (Player.serverAiStep 526-530:
`updateSwingTime()`); 2773-2802 jump if `jumping` (server player `jumping` is only set by `setPlayerInput` while a passenger,
ServerPlayer.java 1247-1260); 2806-2807 `xxa/zza *= 0.98`; **2808 `updateFallFlying()`** (2859-2886 → NeoForge
`itemstack.elytraFlightTick(this, fallFlyTicks)` 2863; `ElytraItem.elytraFlightTick` damages every 20 flight ticks, ElytraItem.java 45-56);
2811-2813 `resetFallDistance()` under SLOW_FALLING/LEVITATION; **2815-2822 `travel(vec)`** (ServerPlayer.travel 1263-1269
→ Player.travel 1576-1598 → LivingEntity.travel 2219ff → `move(MoverType.SELF, deltaMovement)`), then
`checkMovementStatistics`; **2826-2833 freezing**: `ticksFrozen +1` if `isInPowderSnow && canFreeze()`, else `-2`;
**2837-2839 `if (!isClientSide && tickCount % 40 == 0 && isFullyFrozen() && canFreeze()) hurt(freeze, 1)`**;
2843-2846 `autoSpinAttackTicks--`; 2848 `pushEntities()` (cramming damage, 2891-2917).

**Important.** The server's `travel` in `doTick` really moves the `ServerPlayer` (`Entity.move`, including
`tryCheckInsideBlocks()` at Entity.java 728/783). `ServerGamePacketListenerImpl.tick` line 267 then puts the position back to
`firstGood*`. Server-side player movement is thrown away every tick. Velocity, flags and anything set by `checkInsideBlocks`
(powder snow, portal contact) are kept. `ServerPlayer.checkFallDamage` is a no-op (ServerPlayer.java 1089-1091), so this
discarded move adds no fall distance.

### A.9 Passenger and vehicle-root cases
- **Player is a passenger.** The level loop returns early for it (ServerLevel.java 412-416). The root vehicle's `tickNonPassenger`
  calls `tickPassenger(vehicle, player)` (782-784). `tickPassenger (787-803)`: `passengerEntity instanceof Player ||
  entityTickList.contains(...)` (790), then `setOldPosAndRot()` (791), `tickCount++` (792), **`rideTick()`** (796), and nested
  passengers. No EntityTickEvent at this level.
  `ServerPlayer.rideTick (1272-1278)` → `Player.rideTick (514-523)`: on the server, if `wantsToStopRiding()` (shift) → `stopRiding()`;
  else `LivingEntity.rideTick (2963-2968)` → `Entity.rideTick (2047-2057)`: `setDeltaMovement(ZERO)`, `fireEntityTickPre`,
  **`this.tick()` (= `ServerPlayer.tick()`)**, `fireEntityTickPost`, `vehicle.positionRider(this)`. Then `run = 0`,
  `resetFallDistance()`, then `checkRidingStatistics`. So for a passenger the level path still runs `ServerPlayer.tick()` exactly once.
  `doTick()` still runs once from the connection tick.
- **Player is the root of a vehicle group** (entities riding the player). The player goes through `tickNonPassenger` (A.2), then each
  passenger goes through `tickPassenger(player, passenger)` → `passenger.rideTick()` → positioned by `player.positionRider`.
  **[inference]** Extra player steps in `doTick` would not re-position those passengers. They follow on the next level-loop pass.
- **Vehicle the player controls.** The vehicle is a separate entity with its own `tickNonPassenger`. Its movement comes from
  `handleMoveVehicle` (C.2). The player's `ServerboundPlayerInputPacket` goes through `setPlayerInput` (ServerGamePacketListenerImpl.java 380-383).

### A.10 Summary order (one server tick, one player, overworld)
```
[between ticks] packet tasks: handleMovePlayer / handleMoveVehicle / handlePlayerAction / handleInteract / ...
tickServer
 ServerTickEvent.Pre
 tickChildren
  suspendFlushing
  for each level: LevelTickEvent.Pre
   ServerLevel.tick: border, weather, time, blockTicks, fluidTicks, raids,
     chunkSource.tick -> ChunkMap.tick (entity tracker: updatePlayers, sendChanges)
     block events
     entity loop -> tickNonPassenger(player): setOldPosAndRot, tickCount++, EntityTickEvent.Pre,
                    ServerPlayer.tick() [gameMode.tick, invulnerableTime--, broadcastChanges, advancements...],
                    EntityTickEvent.Post, passengers
     (or, if riding: vehicle tick -> tickPassenger -> player.rideTick -> ServerPlayer.tick())
     tickBlockEntities, entityManager.tick
   LevelTickEvent.Post
  connection tick -> Connection.tick -> ServerGamePacketListenerImpl.tick:
     ack, resetPosition, xo=..., ServerPlayer.doTick() [Player.tick() + sync packets], absMoveTo(firstGood),
     tickCount++, knownMovePacketCount=received, floating/vehicle kick counters, keepalive, spam counters, idle
  playerList.tick, tickables, sendNextChunks + resumeFlushing
 autosave, ServerTickEvent.Post
```

---

## B. Timer table

"Path L" = level path (`ServerLevel.tickNonPassenger`/`tickPassenger` → `ServerPlayer.tick`). "Path C" = connection path
(`ServerGamePacketListenerImpl.tick` → `ServerPlayer.doTick` → `Player.tick` ...). "Path P" = packet handler, run between ticks.
SIM = should follow the player's local clock; OUTER = stay on the server tick.

| Timer | Holder | Where it advances | Path | Class |
|---|---|---|---|---|
| Air supply | `Entity` synched data `DATA_AIR_SUPPLY_ID` via `getAirSupply/setAirSupply` | `CommonHooks.onLivingBreathe` (CommonHooks.java 1394/1396) called from `LivingEntity.baseTick` (428); decrease 1 per call (`decreaseAirSupply` 584-594, Respiration via `OXYGEN_BONUS`), refill +4 (`increaseAirSupply` 596-598) | C | SIM |
| Drowning damage | same | at `air <= -20`: `setAirSupply(0)`, `hurt(drown, 2)` (CommonHooks 1399-1413, LivingDrownEvent 51-52). Interval = 20 depletion steps | C | SIM. **Gated by hurt immunity, see below** |
| Fire ticks | `Entity.remainingFireTicks` (Entity.java 196) | `Entity.baseTick` 460-472 (`-1`; `-4` if fire immune) | C | SIM |
| Fire damage | same | `remainingFireTicks % 20 == 0 && !isInLava()` → `hurt(onFire, 1)` (467-469) | C | SIM |
| Lava damage | n/a (per call) | `Entity.baseTick` 480-483 → `lavaHurt` (530-537) | C | SIM. **[inference]** It is per call, so N steps means N attempts, limited by immunity |
| Freezing | `ticksFrozen` (synched) | `LivingEntity.aiStep` 2826-2833 (+1 in powder snow, else -2); damage at 2837-2839 uses **`tickCount % 40`**. `isInPowderSnow` is set by block contact during `move` and cleared at Entity.baseTick 454 | C (counter); `tickCount` from L | SIM. The damage cadence is tied to `Entity.tickCount` (see note 1) |
| Hurt immunity `invulnerableTime` | `Entity.invulnerableTime` (Entity.java 203) | **`ServerPlayer.tick` 514-516** (excluded from `LivingEntity.baseTick` 476 for ServerPlayer). Set to `getPostAttackInvulnerabilityTicks()` = 20 by default (LivingEntity.hurt 1202; DamageContainer.java 62). Blocks equal or lower damage while `> 10` (1190-1194) | **L** | SIM. **Must step with the player**, or every damage interval above (drown, fire, freeze, starvation, void) is throttled by the outer clock |
| `hurtTime` | `LivingEntity.hurtTime` | `LivingEntity.baseTick` 472-474 | C | SIM (also client hurt tilt) |
| Spawn invulnerability | `ServerPlayer.spawnInvulnerableTime` (195, init 60) | `ServerPlayer.tick` 513; checked in `ServerPlayer.hurt` 794 | L | SIM by design wording; **[inference]** it is a protection window after joining or respawn. Keeping it OUTER is defensible. Decide explicitly |
| Food / saturation / exhaustion / regen / starvation | `Player.foodData` (`FoodData.tickTimer`, levels) | `FoodData.tick` (FoodData.java 39-79), called at `Player.tick` 292. Regen every 10 (saturated) or 80 ticks of `tickTimer`; starvation every 80. Exhaustion > 4 consumes saturation or food (42-49) | C | SIM. Movement exhaustion comes from distance (`ServerPlayer.checkMovementStatistics` 1280-1316, called from `handleMovePlayer` 988 (P) and `ServerPlayer.travel` 1268 (C)) and jumps (`Player.jumpFromGround` 1565-1573, called from `handleMovePlayer` 932 (P)). It scales with distance, not time, so there is no invented tax when standing still |
| Peaceful regen | n/a | `Player.aiStep` 538-550, `tickCount % 20` / `% 10` | C (cadence from L `tickCount`) | SIM, see note 1 |
| Status effects | `LivingEntity.activeEffects` | `tickEffects()` at `LivingEntity.baseTick` 502 → `MobEffectInstance.tick` (MobEffectInstance.java 223-230) | C | SIM. Re-sync to the client only on add, change, or `duration % 600 == 0` (LivingEntity.java 812-813) |
| Item use (`useItemRemaining`; eating, bow draw, shield) | `LivingEntity.useItemRemaining`, `useItem` | `LivingEntity.updateUsingItem` 3151-3163 (via `tick` 2455): NeoForge `onItemUseTick` (3153), `--useItemRemaining`, `completeUsingItem` at <= 0 (server). Bow release: packet `RELEASE_USE_ITEM` → `player.releaseUsingItem()` (ServerGamePacketListenerImpl 1095-1097). Shield active when `getUseDuration - useItemRemaining >= 5` (LivingEntity.isBlocking 3332-3338) | C (release P) | SIM |
| Attack strength | `Player.attackStrengthTicker` | `Player.tick` 319; reset 323, `resetAttackStrengthTicker` 2116-2118; used by `Player.attack` → `getAttackStrengthScale(0.5F)` (1230), reset after attack (1414, NeoForge-moved) | C | SIM |
| Item cooldowns | `ItemCooldowns.tickCount` + map | `ItemCooldowns.tick` (ItemCooldowns.java 28-41) from `Player.tick` 330. `ServerItemCooldowns` sends `ClientboundCooldownPacket(item, ticks)` on start and `(item, 0)` on end | C | SIM. The client runs its own copy (D) |
| XP pickup delay | `Player.takeXpDelay` | `Player.tick` 263-265; set to 2 in `ExperienceOrb.playerTouch` (ExperienceOrb.java 240-242), reached from `Player.aiStep` touch loop 564-585 | C | SIM |
| Sleeping timer | `Player.sleepCounter` | `Player.tick` 267-281; `isSleepingLongEnough` at >= 100 (1515-1516) | C | SIM. **[inference]** At 4x, deep sleep is reached sooner, which affects the level sleep vote (ServerLevel.tick 349). Decide |
| Portal | `Entity.portalProcess` (`PortalProcessor.portalTime`, `insidePortalThisTick`), `Entity.portalCooldown` | `Entity.handlePortal` 2270-2292 from `Entity.baseTick` 448: `processPortalCooldown` (524-528), `PortalProcessor.processPortalTeleportation` (PortalProcessor.java 21-29: `portalTime++` only if `insidePortalThisTick`, otherwise decay -4). `insidePortalThisTick` is set by `Entity.setAsInsidePortal` (2261-2265) from block contact during `move` (P or C) | C (contact P/C) | SIM. Threshold from `NetherPortalBlock.getPortalTransitionTime` (114-122: gamerule player delay) |
| Boarding cooldown | `Entity.boardingCooldown` | `Entity.baseTick` 441-443 | C | SIM |
| Elytra | `LivingEntity.fallFlyTicks`, chest stack | `fallFlyTicks++` at `LivingEntity.tick` 2563-2567; durability every 20 flight ticks via `ElytraItem.elytraFlightTick` (45-56) called in `updateFallFlying` (2859-2886) | C | SIM |
| Fall distance and fall damage | `Entity.fallDistance` | packet-driven: `ServerPlayer.doCheckFallDamage` (1100-1113) → `Entity.checkFallDamage` (1192-1208) from `handleMovePlayer` 973/994. Server-side `travel` adds nothing (`ServerPlayer.checkFallDamage` no-op, 1089-1091). Reset in `aiStep` 2811-2813 and `Player.travel` flying 1593 | P (+ resets in C) | Distance-driven, not a timer. Follows the client's movement automatically |
| Void damage | n/a | `Entity.baseTick` 485 → `LivingEntity.onBelowWorld` → `hurt(fellOutOfWorld, 4)` (1986-1988) once per call | C | SIM. **[inference]** Interval limited by `invulnerableTime` unless the damage type bypasses cooldown (tag contents not checked) |
| In-wall, border, cramming damage | n/a | `LivingEntity.baseTick` 414-424; `pushEntities` 2897-2909 | C | SIM |
| Server block breaking | `ServerPlayerGameMode.gameTicks`, `destroyProgressStart`, `delayedTickStart`, `hasDelayedDestroy` | `ServerPlayerGameMode.tick` (98-121) from **`ServerPlayer.tick` 511**; `handleBlockBreakAction` (138-236) from `handlePlayerAction` (1098-1107) | **L** (tick), P (actions) | SIM (`gameTicks`). Actions are processed once on arrival |
| Container `broadcastChanges` | `containerMenu` | `ServerPlayer.tick` 518 (also `stillValid` close in `Player.tick` 285-288, C) | L | OUTER (UI). **[inference]** Menus whose server logic ticks (furnace data) are block entities and handled by the block-entity unit |
| Health / food / XP sync packets | `lastSentHealth`, `lastSentFood`, `lastFoodSaturationZero`, `lastSentExp` | `ServerPlayer.doTick` 584-591, 623-626 | C (after `Player.tick`) | OUTER. Change-guarded, so they send once per outer tick after all steps |
| Scoreboard criteria | `lastRecorded*` | `ServerPlayer.doTick` 593-621 | C | OUTER |
| Advancement triggers | n/a | TICK, LEVITATION (`ServerPlayer.tick` 537-540, L); LOCATION every 20 `tickCount` (`doTick` 633-635, C); `advancements.flushDirty` (545, L) | L/C | OUTER |
| Statistics | `ServerStatsCounter` | per-tick stats in `Player.tick` 293-309 (C); movement stats from `checkMovementStatistics` (P and C) | C | **[inference]** PLAY_TIME and TOTAL_WORLD_TIME arguably OUTER (wall-ish); TIME_SINCE_REST drives phantom spawning. Decide. Inside the `Player.tick` hook they will count per step |
| Chunk tracking | `ChunkMap` | `getChunkSource().move(player)` in `handleMovePlayer` 970 (P), `ServerPlayer.tick` 528 (L) | P/L | OUTER |
| Entity tracking | `ChunkMap.TrackedEntity`, `ServerEntity` | `ChunkMap.tick` 1151-1180 inside `ServerLevel.tick` 382 (before the entity loop) | L (level) | OUTER |
| Keepalive | `keepAliveTime`, `keepAlivePending` | `keepConnectionAlive` (ServerCommonPacketListenerImpl 134-149), wall clock 15 s | C | OUTER |
| Idle kick | `ServerPlayer.lastActionTime` (ms) | `ServerGamePacketListenerImpl.tick` 314-318 | C | OUTER (wall clock) |
| Chat / drop spam | `chatSpamTickCount`, `dropSpamTickCount` | -1 per tick (306-312); +20 per message (1448), drop (1805-1806) | C / P | OUTER |
| Move bookkeeping `tickCount` (listener) | `ServerGamePacketListenerImpl.tickCount` (203) | 268 | C | OUTER (used for the teleport resend at 1005 and `tickCount == 0` at 879) |
| `receivedMovePacketCount` / `knownMovePacketCount` | (235-236) | `++` per accepted-for-check move packet (908); `known = received` each tick (269) | P / C | OUTER (but see C) |
| Floating kick | `clientIsFloating`, `aboveGroundTickCount` | set per packet (961-969); `++` per tick (271) vs 80 | P / C | OUTER counter. **[inference]** Should count local steps, see C.4 |
| Vehicle floating | `clientVehicleIsFloating`, `aboveGroundVehicleTickCount` | 465-469 / 290 | P / C | as above |
| Teleport confirmation | `awaitingPositionFromClient`, `awaitingTeleport`, `awaitingTeleportTime` | `teleport` 1044-1060; `updateAwaitingTeleport` resend if `tickCount - awaitingTeleportTime > 20` (1003-1021); `handleAcceptTeleportPacket` 501-526 | P | OUTER |
| `Entity.tickCount` (player) | `Entity.tickCount` | **`ServerLevel.tickNonPassenger` 772 / `tickPassenger` 792** | L | Note 1 |

**Note 1: `tickCount` modulo checks inside the simulation.** These read `Entity.tickCount`, which advances once per outer tick on
path L, not in `doTick`: freeze damage `% 40` (LivingEntity.java 2837), combat recheck `% 20` (2483), peaceful regen `% 20`/`% 10`
(Player.java 539-547), `lastHurtByMob` 100-tick expiry (LivingEntity.java 497), LOCATION trigger `% 20` (ServerPlayer.java 633).
**[inference]** If `Player.tick` is run N times while `tickCount` stays put, a `% 40` check fires N times on the matching
outer tick and never on others. At 4x this gives 4 damage attempts in one tick every 40 ticks, mostly absorbed by immunity. At
¼x the step pattern 0,0,0,1 has period 4, which divides 20 and 40. So the step either always or never lands on
`tickCount % 40 == 0`. Freeze damage or peaceful regen would then happen always or never. A local per-player step counter
would be needed for these reads, or `tickCount` would have to be stepped.

---

## C. Server-side movement validation

### C.1 `ServerGamePacketListenerImpl.handleMovePlayer` (lines 872-1001)

- 879-881: if listener `tickCount == 0`, `resetPosition()`.
- 883: `if (!this.updateAwaitingTeleport())`: while a teleport is unconfirmed, move packets are ignored, and the teleport is resent
  every >20 listener ticks (1003-1021).
- 889-891 passenger: only the rotation is applied; position is ignored.
- 896-900: `d6..d8 = packet - firstGood*` (**firstGood = position at the last connection tick, set at 262**);
  `d9 = player.getDeltaMovement().lengthSqr()`; `d10 = d6²+d7²+d8²`.
- 901-904 sleeping: `d10 > 1.0` → teleport back.
- **Moved too quickly** (907-924), only when `tickRateManager().runsNormally()`:
  ```
  this.receivedMovePacketCount++;                                   // 908
  int i = this.receivedMovePacketCount - this.knownMovePacketCount; // 909
  if (i > 5) { LOGGER.debug(...too frequently...); i = 1; }         // 910-913
  ... (!isChangingDimension && (!RULE_DISABLE_ELYTRA_MOVEMENT_CHECK || !fallFlying))
  float f2 = flag ? 300.0F : 100.0F;                                 // 917 (flag = isFallFlying)
  if (d10 - d9 > (double)(f2 * (float)i) && !this.isSingleplayerOwner()) -> warn, teleport(back), return  // 918-922
  ```
  So the **squared** displacement from the start-of-tick position, minus the server's own squared velocity, must not exceed
  `100·i` (300·i when gliding). `i` = move packets received since the last connection tick (1..5; 6 or more collapses to 1).
  Distances: i=1 → 10 blocks, i=4 → 20 blocks, i=5 → 22.4 blocks. Gliding at i=1 → 17.3 blocks. The check is skipped for the
  singleplayer owner (integrated server host).
- 926-933: `d6..d8 = packet - lastGood*`. If the server thinks it is on the ground, the packet says not on the ground, and
  dy > 0 → `player.jumpFromGround()` (jump stat + exhaustion).
- 936: `player.move(MoverType.PLAYER, new Vec3(d6, d7, d8))`, a single straight collision sweep from `lastGood`.
- **Moved wrongly** (937-953):
  ```
  d6 = d0 - player.getX(); d7 = d1 - player.getY();
  if (d7 > -0.5 || d7 < 0.5) d7 = 0.0;     // 939-941: always true, vertical residual ignored
  d8 = d2 - player.getZ(); d10 = d6²+d7²+d8²;
  if (!isChangingDimension && d10 > 0.0625 && !sleeping && !creative && !spectator) flag2 = true  // 946-953
  ```
  i.e. horizontal residual > 0.25 blocks after the server's own collision sweep.
- 955-958 acceptance: `noPhysics || sleeping || ((!flag2 || !noCollision(player, oldAABB)) && !isPlayerCollidingWithAnythingNew(...))`.
  So "moved wrongly" alone only rejects if the old box was collision-free. A move into a new collision rejects regardless.
- Accept (959-991): `absMoveTo(packet pos)`; `clientIsFloating = dy >= -0.03125 && !verticalCollisionBelow(before) &&
  !spectator && !allowFlight && !mayFly && !LEVITATION && !gliding && !autoSpin && noBlocksAround` (961-969);
  `chunkSource.move` (970); `setOnGroundWithMovement` (972); **`doCheckFallDamage`** (973); `setKnownMovement` (974);
  reset fall distance if moving up (975-977); impulse reset (979-986); **`checkMovementStatistics`** (988); `lastGood = pos` (989-991).
- Reject (992-995): `teleport(old pos)` + `doCheckFallDamage`.

### C.2 `handleMoveVehicle` (lines 397-475)
- Only if root vehicle != player, the player is the controller, and `entity == lastVehicle` (404).
- **Too quickly** (414-423): `d10 = |packet - vehicleFirstGood|²`, `d9 = vehicle deltaMovement²`;
  `if (d10 - d9 > 100.0 && !isSingleplayerOwner())` → resend `ClientboundMoveVehiclePacket`, return. **No packet-count multiplier.**
  `vehicleFirstGood*` is reset to the vehicle position each connection tick (283-288).
- **Wrongly** (425-448): `entity.move(PLAYER, packet - vehicleLastGood)` (434); vertical residual zeroed (438-440, same
  always-true condition); `d10 > 0.0625` → `flag2`. Reject if `noCollision(before) && (flag2 || !noCollision(after))` (453-457).
- Accept: NeoForge `resyncPlayerWithVehicle` (451, 455, 477-492); `chunkSource.move` (460); `checkMovementStatistics` +
  NeoForge-added `checkRidingStatistics` (463-464); `clientVehicleIsFloating` (465-469); `vehicleLastGood = pos` (470-472).

### C.3 Packets per tick tolerated
- `i > 5` is logged at debug level and reset to 1 (910-913). There is no kick and no drop. The only effect is a tighter
  distance budget (10 blocks cumulative from `firstGood`).
- The vanilla client sends at most one `ServerboundMovePlayerPacket` per client tick: `LocalPlayer.sendPosition` (266-316),
  called once from `LocalPlayer.tick` (247).

### C.4 What a 4x or ¼x client would do to these checks
**[inference throughout, derived from the conditions above]**
- **4 steps per client tick, one packet per tick (vanilla send cadence).** Each packet carries about 4 steps of displacement; `i = 1`.
  - Too quickly: walking or sprinting (about 0.1-0.3 blocks per step) gives about 1.2 blocks per tick at 4x, far under 10.
    Free fall approaches 3.92 blocks per step, so a 4x fall gives about 15.7 blocks per tick. That exceeds 10 unless `d9` (server velocity)
    compensates. Server velocity is whatever the discarded server `travel` left (A.8). I did not establish whether it tracks the
    real fall. Treat fast falls at 4x and above, and elytra (17.3-block cap) at 8x, as likely rejections. Exempt for the integrated-server host.
  - Wrongly: the server replays the whole tick's displacement as **one** straight `move` from `lastGood`. The client
    integrated 4 separate collision steps (corner slides, step-up, landing then walking). The straight sweep can stop on
    geometry the client path went around, leaving > 0.25 blocks residual → rejection plus teleport, when the old box was
    collision-free. More displacement per packet means more such cases.
  - `jumpFromGround` at 931-933 fires at most once per packet, so jump exhaustion could be under-counted if several jumps happen in one packet.
  - Floating: `aboveGroundTickCount` counts outer ticks (limit 80). A 4x player gets the equivalent of 320 steps of hover, which is more lenient.
- **4 packets per client tick (one per step).** `i` goes up to 4 within the tick, so the squared budget is 400 (20 blocks cumulative from
  `firstGood`), sufficient. Each packet's "wrongly" check covers one step, matching the client's integration. At 8 steps
  `i` exceeds 5 from the 6th packet and collapses to 1 (10-block cumulative budget), so 8x sprint or fall would likely trip it.
  Also server-side per-packet work (move, stats, fall damage) runs per packet, which is closer to per-step semantics.
- **1 step every 4 ticks.** On 3 of 4 ticks the client position does not change, so `sendPosition` sends nothing (or a
  `Rot` if the camera turned; `positionReminder` forces a `Pos` every 20 client ticks, 283-284). No check is stressed.
  `aboveGroundTickCount` still counts outer ticks, so a jump or hover appears 4x longer. A survival player with
  `clientIsFloating` true for 81 outer ticks (about 20 local steps) is kicked "for floating too long". A normal jump
  (about 12 steps, about 48 ticks) survives; slower rates (for example ¹⁄₁₆x) or long apex hangs would not. The teleport-confirm resend (>20
  listener ticks) is unaffected.

---

## D. Client side: how the local player is ticked

### D.1 Frame and tick loop
`Minecraft.runTick (Minecraft.java 1141-1171)`: `timer.advanceTime` (1158); `runAllTasks()` (1161), where **incoming packets are
applied here** **[inference: client packet handlers use the same `ensureRunningOnSameThread` pattern]**; then
`for (j < min(10, i)) this.tick()` (1165-1168).

`Minecraft.tick (1797-1928)`, order:
1. `clientTickCount++`, `ClientHooks.fireClientTickPre()` (1798-1799); `level.tickRateManager().tick()` (1801-1803).
2. `rightClickDelay--` (1805-1807).
3. GUI tick (1810-1811); **`gameRenderer.pick(1.0F)`** (1813) updates `hitResult` once per tick.
4. **`this.gameMode.tick()`** (1817) → `MultiPlayerGameMode.tick (MultiPlayerGameMode.java 278-285)`: `ensureHasSentCarriedItem()`,
   then **`connection.getConnection().tick()`** (the client `Connection.tick`, i.e. flush plus the `ClientPacketListener` tick). This
   is the client connection tick.
5. Texture tick; screen handling (1820-1841).
6. **`handleKeybinds()`** (1849) only when `overlay == null && screen == null`; then `missTime--` (1850-1852).
7. `gameRenderer.tick()`, `levelRenderer.tick()` (1857-1864); **`level.tickEntities()`** (1868).
8. Music and sound; `LevelTickEvent.Pre`, `level.tick(() -> true)` (1892-1906; ClientLevel.tick 235-248: border, time, chunk source);
   `animateTick`, particles (1910-1917).
9. `keyboardHandler.tick()`; `ClientHooks.fireClientTickPost()` (1924-1927).

### D.2 Entity loop to `LocalPlayer.tick`
`ClientLevel.tickEntities (ClientLevel.java 279-289)`: for each ticking entity that is not removed, **not a passenger**, not frozen →
`tickNonPassenger` (296-310): `setOldPosAndRot()`, `tickCount++`, `EventHooks.fireEntityTickPre` (301), `entity.tick()`,
`fireEntityTickPost`, then `tickPassenger` (312-324: `setOldPosAndRot`, `tickCount++`, **`rideTick()`**, no EntityTickEvent at
this level; `Entity.rideTick` fires it, Entity.java 2050-2052).

`LocalPlayer.tick (LocalPlayer.java 235-254)`:
```
if (level().hasChunkAt(getBlockX(), getBlockZ())) {
    super.tick();                         // 237 -> AbstractClientPlayer.tick (58-59) -> Player.tick
    if (isPassenger()) {                  // 238-245
        send(MovePlayerPacket.Rot); send(PlayerInputPacket(xxa, zza, jumping, shift));
        if (root vehicle controlled locally) { send(MoveVehiclePacket(vehicle)); sendIsSprintingIfNeeded(); }
    } else sendPosition();                // 247
    ambient sound handlers tick           // 250-252
}
```
`Player.tick` on the client runs the same body as A.5 minus the server-only parts: **`attackStrengthTicker++` (319)**,
`cooldowns.tick()` (330), `takeXpDelay`, sleep counter, `LivingEntity.tick` → `baseTick` (client clears fire, 407-409, and
ticks effects), `updatingUsingItem` (client-side countdown; completion is server-only, 3160), **`aiStep`** (LocalPlayer.aiStep).

### D.3 `LocalPlayer.aiStep (723-890)`: input and movement
- 724-726 `sprintTriggerTime--`; 728-731 portal confusion and `processPortalCooldown()`.
- **743 `this.input.tick(isMovingSlowly(), sneakSpeed)`**: held-key sampling. `KeyboardInput.tick (KeyboardInput.java 24-37)`
  reads `options.keyUp/Down/Left/Right/Jump/Shift.isDown()` into `up/down/left/right`, `forwardImpulse/leftImpulse`, `jumping`,
  `shiftKeyDown` (Input fields, Input.java 9-16).
- 744 NeoForge `ClientHooks.onMovementInputUpdate(this, input)` (MovementInputUpdateEvent); 745 tutorial.
- 746-750 using item → impulses × 0.2; 753-757 auto-jump; 759-764 `moveTowardsClosestSpace` (push out of blocks).
- 766-795 sprint start and stop logic (`sprintTriggerTime = 7` double-tap window).
- 797-819 creative-flight toggle (`jumpTriggerTime = 7`).
- 821-826 elytra start → `ServerboundPlayerCommandPacket START_FALL_FLYING`.
- 829-840 sink in fluid; `waterVisionTime`.
- 842-855 flight vertical impulse; 857-883 riding-jump charge (`jumpRidingTicks`).
- **885 `super.aiStep()`** → Player.aiStep → LivingEntity.aiStep: `serverAiStep()` (LocalPlayer.serverAiStep 686-698 copies
  `input.leftImpulse/forwardImpulse/jumping` into `xxa/zza/jumping` when `isControlledCamera()`), jump, **`travel(...)`**, which
  **integrates movement and collisions** (`LivingEntity.travel` → `move`; `LocalPlayer.move` 963-968 adds `updateAutoJump`).
- So **held input is sampled once per `aiStep`, i.e. once per simulation step**. Re-running `aiStep` re-reads the key states.
  **[inference]** Within one client tick the key state does not change, but the NeoForge event and tutorial hook fire per call.

### D.4 Position packets
`LocalPlayer.sendPosition (266-316)`, called once per `LocalPlayer.tick` when not a passenger:
- sprint and shift command packets if changed (267-275, 318-326).
- `flag1 = |pos - last|² > (2.0E-4)² || ++positionReminder >= 20` (283-284); `flag2 = rotation changed` (285).
- Sends exactly one of `PosRot`, `Pos`, `Rot`, `StatusOnly(onGround)` (290-299), or nothing.
- So at most one movement packet per client tick (plus a heartbeat `Pos` every 20 ticks).

### D.5 `MultiPlayerGameMode` and mining on the client
Fields: `destroyBlockPos`, `destroyingItem`, `destroyProgress` (float), `destroyTicks` (float), `destroyDelay` (int), `isDestroying`
(MultiPlayerGameMode.java 68-73).
- Called from `Minecraft.handleKeybinds` → `continueAttack(screen == null && !flag2 && keyAttack.isDown() && mouseGrabbed)`
  (Minecraft.java 2047) → `continueAttack (1632-1660)`: if `missTime <= 0 && !isUsingItem()` and looking at a non-air block →
  NeoForge `ClientHooks.onClickInput` (1642) → **`gameMode.continueDestroyBlock(pos, dir)`** (1651); otherwise `stopDestroyBlock()` (1657).
  **Once per client tick.**
- First click: `startAttack` (1662-1710) → `gameMode.startDestroyBlock` (1690).
- `startDestroyBlock (145-195)`: survival: if switching target, send `ABORT_DESTROY_BLOCK` for the old position (161-164); NeoForge
  `CommonHooks.onLeftClickBlock` (165); `startPrediction` sends **`START_DESTROY_BLOCK`** with a sequence (169-190); instant-break
  if `getDestroyProgress >= 1` (178-179), else `isDestroying = true`, `destroyProgress = 0`, `destroyTicks = 0` (181-186).
  Creative: destroy plus `destroyDelay = 5` (151-159).
- **`continueDestroyBlock (210-268)`**:
  ```
  if (this.destroyDelay > 0) { this.destroyDelay--; return true; }            // 212-214  inter-block delay
  ... sameDestroyTarget(pos):
     destroyProgress += blockstate.getDestroyProgress(player, level, pos);     // 231  per-call accumulation
     if (destroyTicks % 4.0F == 0.0F) play hit sound;                          // 232-246
     destroyTicks++;                                                           // 248
     if (CommonHooks.onClientMineHold(...).getUseItem().isFalse()) return true; // 250 (NeoForge)
     if (destroyProgress >= 1.0F) { isDestroying = false;
         startPrediction(... destroyBlock(pos); send STOP_DESTROY_BLOCK ...);   // 251-256
         destroyProgress = 0; destroyTicks = 0; destroyDelay = 5; }            // 257-259
     level.destroyBlockProgress(... getDestroyStage());                        // 262
  else return startDestroyBlock(pos, dir);                                     // 266
  ```
- `stopDestroyBlock (197-208)`: sends **`ABORT_DESTROY_BLOCK`**, resets progress, and **`player.resetAttackStrengthTicker()`** (206).
- `sameDestroyTarget (287-290)`: same position and `!destroyingItem.shouldCauseBlockBreakReset(mainHand)`. Tool changes restart via `startDestroyBlock`.

### D.6 Attacks on the client
- Indicator: `Player.attackStrengthTicker++` in client `Player.tick` (319), i.e. once per `LocalPlayer.tick` → `super.tick()`. The
  HUD reads `getAttackStrengthScale` (Player.java 2112-2114).
- Attack packet: `Minecraft.handleKeybinds` → `while (keyAttack.consumeClick()) startAttack()` (2030-2032) → ENTITY hit →
  **`gameMode.attack(player, entity)`** (1684) → `MultiPlayerGameMode.attack (424-431)`: send
  `ServerboundInteractPacket.createAttackPacket` (426), local `player.attack(target)`, `player.resetAttackStrengthTicker()`.
  A MISS also resets the ticker (1701).
- Server: `handleInteract (ServerGamePacketListenerImpl.java 1582ff)`: reach check `canInteractWithEntity(aabb, 1.0)` (1594) →
  `player.attack(entity)` (1643). The server's own `attackStrengthTicker` decides damage (`Player.attack` 1230).
- Other client per-tick timers: `Minecraft.missTime` (10 after a miss, `-1` per tick at 1850-1852), `rightClickDelay` (4, 1714/1805-1807).

---

## E. Mining on both sides

**Client accumulation:** `destroyProgress += getDestroyProgress(...)` once per `continueDestroyBlock` call, i.e. once per client
tick while the attack key is held (D.5). It completes at `>= 1.0` and sends `STOP_DESTROY_BLOCK`; then `destroyDelay = 5`
ticks before the next block. `getDestroyProgress` includes tool, enchantment, underwater and airborne penalties and the NeoForge
`EventHooks.getBreakSpeed` (Player.java 803).

**Server validation** (`ServerPlayerGameMode`, 98-236):
- `START_DESTROY_BLOCK` (149-200): NeoForge `CommonHooks.onLeftClickBlock` first (139-142); reach `canInteractWithBlock(pos, 1.0)` (143);
  `mayInteract`; creative → destroy; `blockActionRestricted`; **`destroyProgressStart = gameTicks`** (167); `blockstate.attack`;
  `f = getDestroyProgress`; `f >= 1` → insta-mine `destroyAndAck` (186-187); else `isDestroying = true`, `destroyPos = pos`,
  crack stage `(int)(f*10)` (194-199).
- While destroying, `tick()` (98-121): `gameTicks++` (99); `incrementDestroyProgress(state, pos, destroyProgressStart)` (118) =
  `getDestroyProgress * (gameTicks - startTick + 1)`, broadcasting crack stage changes (123-133). It is not accumulated: the
  current per-tick rate is multiplied by the elapsed `gameTicks`.
- `STOP_DESTROY_BLOCK` (201-223): if `pos == destroyPos`:
  ```
  int j = this.gameTicks - this.destroyProgressStart;                              // 203
  float f1 = blockstate1.getDestroyProgress(player, level, pos) * (float)(j + 1);   // 206
  if (f1 >= 0.7F) { ... destroyAndAck(pos, sequence, "destroyed"); return; }      // 207-212   30 % tolerance
  if (!hasDelayedDestroy) { isDestroyingBlock = false; hasDelayedDestroy = true;
                            delayedDestroyPos = pos; delayedTickStart = destroyProgressStart; }  // 214-219
  ```
  **Too early is not rejected. It is deferred.** `tick()` keeps computing `incrementDestroyProgress(..., delayedTickStart)` and
  destroys when it reaches `>= 1.0` (100-110). `handlePlayerAction` sets `ackBlockChangesUpTo = sequence` (1106).
  **[inference]** The ack makes the client drop its prediction and show the server state (block back) until the deferred destroy
  lands. I did not read `BlockStatePredictionHandler`.
- `ABORT_DESTROY_BLOCK` (224-234): clear destroying, crack -1.
- `destroyBlock` (250-289): NeoForge `CommonHooks.fireBlockBreak` (252), `playerWillDestroy`, `mineBlock` (durability), `removeBlock`
  → `onDestroyedByPlayer` + `destroy`, `playerDestroy` (drops), NeoForge `onPlayerDestroyItem`. **Once per completion.**
- `gameTicks` is a per-player field advanced only by `ServerPlayerGameMode.tick`, which is called only from `ServerPlayer.tick` 511 (path L).

**What must advance on the local clock:**
- **4x, quarter time, no rejection.** Client: `destroyProgress` must gain N × `getDestroyProgress` per client tick (and
  `destroyDelay` must drop by N, so the 5-step gap becomes about 1.25 ticks). Server: `ServerPlayerGameMode.gameTicks` must advance N per
  outer tick for that player, so `(gameTicks - destroyProgressStart + 1)` counts steps. If the server `gameTicks` stayed at 1
  per tick, a 40-step block (p = 1/40) finished by the client after 10 ticks would give `f1 = 11/40 = 0.275 < 0.7`. That causes a
  deferred destroy at the normal 40-tick time and a visible block flicker **[inference]**, not a kick or a rejection.
- **¼x, four times as long.** Client: gain `getDestroyProgress` only on earned steps (0,0,0,1); `destroyDelay` decrements only on
  steps. Server: `gameTicks` advances only on earned steps. If the server ran at 1x, the slow client's late `STOP` would pass
  (`f1` about 4.0 ≥ 0.7). The server crack animation shown to others would run ahead (it is capped by `destroyBlockProgress` stage)
  **[inference]**. So the server clock must also be slowed for consistent cracks and correct deferred-destroy timing.
- **Unit care.** `gameTicks` is an `int` and `incrementDestroyProgress` multiplies by whole elapsed ticks, so stepping `gameTicks`
  by whole steps keeps vanilla arithmetic exact. `getDestroyProgress` is re-evaluated at check time with the current tool and state,
  which is the vanilla behaviour that preserves the penalties.

---

## F. Candidate hook points

### F.1 Server: skip (0 steps) and extra steps

**S1 (primary): the `super.tick()` call inside `ServerPlayer.doTick` (ServerPlayer.java 571, INVOKE `Player.tick()V`).**
- Run it 0..N times instead of once (for example `@WrapOperation`/`@Redirect` on that invoke).
- Covers everything in A.5-A.8: air and drowning, fire and lava, void, in-wall, border, cramming, freezing counter, hurtTime, effects,
  item use (eat, bow, shield), arrows and stingers, attack strength, item cooldowns, XP delay and pickup, sleep counter, portal timer
  and cooldown, boarding cooldown, elytra ticks and durability, food (`FoodData.tick`), jump delay, inventory tick, swing time.
- Leaves outside the repeated call (good, stays OUTER): health/food/XP sync, scoreboard, complex item packets, abilities fix,
  LOCATION trigger (doTick 574-635); everything in `ServerGamePacketListenerImpl.tick` and `ServerPlayer.tick`.
- **Misses (must be handled separately):**
  - `invulnerableTime--` (ServerPlayer.tick 514-516, path L). Needs N decrements per outer tick, or 0 on 0-step ticks. Otherwise
    every damage interval at 4x is capped by the outer-clock immunity window (`> 10` of 20 → about 10 outer ticks between equal hits).
    **[inference]** The cleanest place is between repeated `Player.tick` calls in S1, plus cancelling or compensating the L-path
    decrement when the player earned 0 steps.
  - `spawnInvulnerableTime--` (513): same mechanism, if it is treated as SIM.
  - `ServerPlayerGameMode.tick()` (511): see S2.
  - `Entity.tickCount` (ServerLevel.tickNonPassenger 772 / tickPassenger 792): Note 1 cadence problem.
- **Double counting and side effects inside the repeated call:**
  - NeoForge `PlayerTickEvent.Pre/Post` fire per step (Player.java 257/335). Other mods will see N player ticks; on 0-step ticks, none.
    The vanilla `EntityTickEvent` (around `ServerPlayer.tick`) still fires once. Must be acceptable or documented.
  - Per-tick statistics in `Player.tick` 293-309 count per step.
  - `tickCount`-modulo checks fire N times on one outer tick (Note 1).
  - Server `travel` moves the player each step and is only undone after all steps (ServerGamePacketListenerImpl.java 267).
    Step k+1's `baseTick` (fluid, in-wall, portal, powder snow, void, air at eye height) sees the position left by step k's
    discarded server travel (for example, gravity drift). **[inference]** Restore `firstGood` position (and `xo/yo/zo`) between steps to
    keep each step evaluating at the client-reported position.
  - `insidePortalThisTick` and `isInPowderSnow` are consumed in step 1 (`PortalProcessor` 26; Entity.baseTick 454) and are only
    re-set by `checkInsideBlocks` during a `move`. That move does happen in each step's server travel (Entity.move 728), at the
    position the travel ends at. **[inference]** With position restore between steps, portal and powder snow contact are re-detected
    every step. Without it, they depend on drift.
  - XP orb pickup: `takeXpDelay` (2) scales correctly; orb touch is per step.
- Preserve NeoForge hooks inside: `onLivingBreathe` / `LivingBreatheEvent` / `LivingDrownEvent`, `onItemUseTick`, `canContinueUsing`,
  `canEntityContinueSleeping`, `elytraFlightTick`, `MobEffectEvent.Expired`, `PlayerTickEvent`. These are all inside the repeated
  call, so they are preserved automatically by repeating the vanilla call rather than reimplementing it.

**S2: `this.gameMode.tick()` in `ServerPlayer.tick` (ServerPlayer.java 511, INVOKE `ServerPlayerGameMode.tick()V`).**
- Run it N times (0 on 0-step ticks). Covers `gameTicks`, server crack progress, and deferred destroy. Each call can
  call `destroyBlock` at most once, guarded by `hasDelayedDestroy = false` before it (107-108). **[inference]** Repeated calls cannot
  double-break.
- Alternative: inject into `ServerPlayerGameMode.tick` at HEAD and add N-1 to `gameTicks`. That is cheaper but skips the intermediate
  crack broadcasts and delayed-destroy checks. Equivalent for completion if the last call checks `>= 1`.
- **[inference]** Because S2 runs on path L (before the connection tick) and S1 on path C, the same per-player step count for
  this outer tick must be decided before the level loop reaches the player. Planner order matters.

**S3 (not recommended): `this.player.doTick()` in `ServerGamePacketListenerImpl.tick` (266).** Repeating it re-sends complex-item
packets and repeats scoreboard work and the LOCATION trigger. The sync packets are change-guarded, so they mostly stay idempotent.
`xo/yo/zo` (263-265) and the position restore (267) would surround all N steps. S1 is strictly narrower.

**Do not touch:** `ServerLevel.tickNonPassenger` for players (would replay `ServerPlayer.tick`: broadcastChanges, advancements,
camera); `ServerConnectionListener.tick`, `Connection.tick`, `ServerGamePacketListenerImpl.tick` as a whole (keepalive, flush, spam,
floating counters); packet handlers (process each packet once on arrival).

**Movement validation (packet handler).**
- `handleMovePlayer` line 918 condition `d10 - d9 > f2 * i`: **[inference]** scale the allowance by the player's step count for the
  interval (squared distance, so the budget scales with N²). Or, with per-step packets, keep `i` semantics but raise the 5-cap
  at 910. Keep "moved wrongly" (947), which is collision based. Its risk grows with displacement per packet; per-step packets reduce it.
- `handleMoveVehicle` line 419 `d10 - d9 > 100.0`: same, with no `i` term at all.
- Floating kick at `ServerGamePacketListenerImpl.tick` 271 (and 290): **[inference]** count earned steps instead of outer ticks,
  otherwise slow players are kicked early in local time.

### F.2 Client

**C1: the `super.tick()` call in `LocalPlayer.tick` (LocalPlayer.java 237).**
- Run 0..N times; leave `sendPosition()` (247) and the passenger packets (238-245) once after, so one packet carries the
  final state. Or call `sendPosition` per step for per-step packets, with the C.4 consequences.
- Covers input sampling (per `aiStep`, 743), sprint, fly, jump logic, `travel` and collisions, attack indicator (`attackStrengthTicker`),
  item cooldown display, client item-use countdown, client effect durations, client air and hurtTime display.
- Misses: `tickNonPassenger`'s `setOldPosAndRot`/`tickCount++` (ClientLevel.java 297-298). Render interpolation runs from the
  start-of-tick to the end-of-tick position. **[inference]** At 4x the camera interpolates over all 4 steps as one tick, which is
  fine. At 0 steps the position holds. Camera rotation comes from the mouse outside the tick (not read; **[inference]**), and `Rot` packets still go out.
- Double counting: NeoForge `PlayerTickEvent` and `MovementInputUpdateEvent` per step; `moveTowardsClosestSpace` per step; `tutorial.onInput` per step.
- **[inference]** Hold-input requirement: key state is constant within a tick, so re-sampling per step equals sampling once. But
  `KeyboardInput.tick` overwrites `jumping` (including auto-jump injection at 753-757), so per-step re-reads are the vanilla-correct
  behaviour.
- Passenger: `LocalPlayer.rideTick` (937-945) → `Entity.rideTick` → `this.tick()` → the same C1 site. The controlled
  vehicle (boat, horse) integrates in its own `tick` and needs the entity-step mechanism. Its `ServerboundMoveVehiclePacket` is sent from the player's tick (243).

**C2: `MultiPlayerGameMode.continueDestroyBlock` (called once from `Minecraft.continueAttack` 1651).**
- Option a: call `continueDestroyBlock` N times per client tick (0 on 0-step ticks). Vanilla handles `destroyDelay`, completion,
  `STOP_DESTROY_BLOCK` and reset, and the 4-tick sound cadence per step. Risk: after a completion within the tick, the next call
  sees air (`isDestroying = false`, return false, 227-229). `hitResult` is not re-picked within the tick (Minecraft.java 1813), so
  starting the next block waits for the next client tick. Each completed block sends exactly one `STOP`.
- Option b: modify the per-call increment at line 231 (×N) and the `destroyDelay--` at 213 (−N, carry the remainder). Fewer
  calls, but the progress math diverges if the state changes mid-tick, and a delay remainder carries over.
- Preserve NeoForge `ClientHooks.onClickInput` (Minecraft.java 1642, outside), `CommonHooks.onClientMineHold` (250, per call),
  `CommonHooks.onLeftClickBlock` (165).
- On 0-step ticks still allow `stopDestroyBlock` (release or retarget), which sends `ABORT` once on arrival.

**C3: never repeat `MultiPlayerGameMode.tick()`** (Minecraft.java 1817 → client `Connection.tick`, MultiPlayerGameMode.java 278-285),
`Minecraft.tick`, `ClientLevel.tickEntities`, or `handleKeybinds` (click consumption must stay once per arrival).

### F.3 Hard or risky parts
1. **Two server call sites per tick.** Simulation is split across path L (`gameMode.tick`, `invulnerableTime`,
   `spawnInvulnerableTime`, `tickCount`) and path C (`Player.tick`). Both need the same step count, decided before the level loop.
   The player may also be in another dimension's loop, or not entity-ticking at all (ServerLevel.java 411). In that case vanilla
   still runs `doTick` but not `ServerPlayer.tick`.
2. **Immunity coupling.** Without stepping `invulnerableTime`, every 4x damage interval is throttled. With it, 0-step ticks must
   also suppress the L-path decrement.
3. **`tickCount` cadence (Note 1).** Freeze damage, peaceful regen, combat recheck and the `lastHurtByMob` expiry misbehave under
   repeated or skipped steps with a fixed `tickCount`. The aliasing at ¼x (period 4 divides 20 and 40) is deterministic, not random.
4. **Server travel drift between steps** (S1). Multi-step changes what `baseTick` sees unless the position is restored per step.
5. **Movement checks.** "Moved too quickly" is a cumulative squared distance against a per-tick budget (100·i, `i` ≤ 5) and has
   no notion of steps. "Moved wrongly" replays one straight sweep per packet. High rates, falls, elytra and vehicles are the
   likely failures. These checks are skipped for the integrated-server owner (`isSingleplayerOwner`), so single-player testing will hide them.
6. **Mods and events.** `PlayerTickEvent` count changes per outer tick (N or 0). `EntityTickEvent` does not.
7. **Client/server agreement.** Both sides must compute the same step sequence per tick (phase and rate) for mining (client
   STOP versus server `gameTicks`), item cooldowns (server sends absolute tick counts in `ClientboundCooldownPacket`), and the attack
   indicator versus the server ticker. Latency shifts which outer tick a packet lands on. Mining's 30 % tolerance and deferred
   destroy absorb small drift, but nothing else does.
8. Unresolved: whether the server's `deltaMovement` for a falling player (`d9`) tracks real fall speed (affects the 4x fall
   check); the exact effect of the block-change ack on a deferred destroy (BlockStatePredictionHandler not read); which damage
   types bypass cooldown (tag JSON not read).
