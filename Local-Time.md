# Local Time

Minecraft Java 1.21.1  /  NeoForge 21.1.250  /  Java 21

**Design proposal · 01 / 06 · Gameplay**

Press G to change the speed of everything ticking within eight blocks of you. Press it again to return to ordinary time. The field follows you. You always pay the same price as anything caught inside it.

## What a player should notice

| Situation | At 4× speed | At ¼× speed |
|---|---|---|
| Mining stone | A sustained 40-tick break takes about half a second. | The same break takes about eight seconds. |
| Fighting through a slit | Your next full-strength swing is ready sooner. So is the mob’s attack if it can reach you. | Both sides recover more slowly. You can still swing early at reduced strength. |
| Diving | A 300-tick air reserve lasts about 3.75 seconds. Drowning damage follows sooner too. | That reserve lasts about a minute. |
| Running a farm | Furnaces burn fuel faster. Crops get more growth chances. Loose drops expire sooner. | Machines, growth opportunities and item aging all slow down. |

Timing examples assume 20 server ticks per second, stable coverage and no modifiers. Mining estimates exclude starting and switching targets. Air depletion and death are separate events.

## The rule that makes it interesting

The field grants no immunity. A trapped mob is safe to farm only while the enclosure holds. A skeleton can loose arrows sooner, a creeper can finish its fuse sooner, and a dropped item can disappear before you pick it up. Faster regeneration can also consume food sooner. Standing still with no exhaustion source must never incur an invented food tax.

**Extreme setting.** At 64×, a full 300-tick air reserve can disappear in five server ticks, about 0.25 seconds. At an experimental 512×, a single server tick can contain depletion and multiple damage intervals. Death depends on health, equipment and actual work completed. The toggle cannot interrupt a server tick already in progress.

**Scope.** This is a design for a mod installed on the client and server, including integrated single-player. All rates are proposed settings. Performance and compatibility remain unmeasured.

# Controls and field geometry

**02 / 06 · Player contract**

## Two actions, one active field per player

- **G · Toggle field.** Enable the selected preset or turn the field off. A held key never repeats. Rebind in Controls → Local Time.
- **V · Cycle preset.** Rotate through ¼×, ½×, 2×, 4× and 8×. Start at 4×. While active, change speed at the next server boundary. While off, change only the selection.
- **Feedback.** Show “FAST 4× · 8 m” or “SLOW ¼× · 8 m” above the hotbar. Show the effective rate if another field wins. A brief wireframe ring marks the radius on change. Offer a persistent outline and a HUD-off option.

Use client-only RegisterKeyMappingsEvent and ClientTickEvent.Post with consumeClick. Ignore repeats until release and suppress gameplay input in menus. Keep the toggle responsive at slow speeds by polling on the normal client clock. [2]

## What counts as inside

Interpret “semi-radius” as a moving sphere with a sharp edge. Center it at the player’s feet. Test squared 3D distance ≤ radius² using block centers and entity feet. Include the owner. Use the root vehicle’s position and rate for a mounted group so nobody ticks twice. A mounted owner’s field also centers on that root.

At each server tick, snapshot centers and rates by dimension. A target keeps its assigned rate for that tick. Crossing an edge changes its rate next tick. A fast projectile may travel beyond the edge before the change. Collisions still run at each local step. Never load chunks to extend the field.

**Overlap.** The nearest covering center wins, with the lower UUID as a stable tie-breaker. Compare squared distances, never multiply rates. Two adjacent players can therefore run at different speeds. Disabling your own field leaves other fields in effect.

## Proposed server defaults

| Setting | Default and validation |
|---|---|
| Radius and rates | 8 blocks, allowed 1–32. Accept only configured positive multiples of ¼. Normal speed is off. |
| Limits | 8× maximum, four simultaneous fields per dimension. Experimental profile permits up to 512× after explicit admin opt-in. |
| Authority | Single-player owner or server operator may activate by default. Everyone inside is affected, including other players. |
| Lifetime | Start disabled. Clear on death, disconnect, dimension transfer, revoked access or server stop. Remember the selected preset locally. |

# Simulation architecture

**03 / 06 · Server execution**

## Use one clock per target

Keep the server loop at its ordinary cadence. Never replay an entire level, chunk, network connection or server tick. A field changes how many simulation steps a target earns during one ordinary tick. At 4× the count is four total, including the ordinary step. At ¼× the sequence from zero is 0, 0, 0, 1.

```text
# Integer quarter-steps. Allocate once per eligible target per outer tick.
units = phase + rateInQuarters
steps = units div 4
phase = units mod 4
for round in 1 .. maximumSteps:
    for phaseGroup in mappedVanillaOrder:
        for target in stableOrder(phaseGroup):
            if steps[target] >= round and stillEligible(target):
                runOneSimulationStep(target)
```

This is a scheduling contract. Actual hooks must preserve vanilla iteration guards, profiler scopes and lifecycle callbacks. Ordinary targets participate in round one only. Interleave rounds so one mob cannot take eight consecutive turns before another gets its first. Use the original path untouched when no field or residual scheduled work exists.

## Ownership and ordering

1. **FieldIndex** buckets immutable field references by intersecting chunk section. Resolve exact membership only for candidates. Cache entity phase by identity, block ticker phase by position and instance, and scheduled work by pending entry. Keep fractional progress across rate changes. Clear transient phase on removal, unload or final exit, losing less than one step.
2. **StepPlanner** snapshots eligible targets and uses the mapped server order for scheduled blocks, fluids, random sampling, entities and block entities. Confirm the actual order in the pinned sources. Exclude new entities and tickers from extra passes until the next outer tick. Newly scheduled work follows the queue rules on page 4.
3. **SimulationBridge** owns each intercepted call exactly once. Cancel or replace its ordinary dispatch only when the planner owns it. Recheck death, removal, level, ticking eligibility and ticker identity before each call. Invalidate stale work immediately. Never recursively enter the planner.
4. **StatePublisher** sends changes after committed work. Advance world time, weather, natural spawning passes, chunk tickets, connection timeouts and autosaves at their original rate. Respect pause, freeze and vanilla tick eligibility before assigning work.

**Boundary rule.** Direct effects cross immediately. An accelerated piston can push an outside entity. A delayed follow-up uses the destination’s clock. Do not multiply an effect again because its source and destination are both inside.

# Blocks, fluids and machines

**04 / 06 · World simulation**

## Block entities

Intercept the live ticking wrapper in Level.tickBlockEntities. Invoke the valid wrapper once per earned round, preserving removal checks and NeoForge handling. A furnace advances cooking and fuel together. A hopper must honor its transfer cooldown, destination capacity and normal insertion rules. Never call a stale ticker after a block replaces itself.

Audit absolute-time comparisons, including hopper synchronization. Where behavior depends on elapsed game time, adapt that specific read to a local elapsed counter. Never replace Level.getGameTime globally. A machine that consults a private network manager or wall clock needs its own adapter.

## Random ticks

At the random sampling portion of ServerLevel.tickChunk, retain the normal section sample count from randomTickSpeed. For each ordinary draw, run both eligible block and fluid callbacks at the sampled position unless a slow field rejects the draw with probability 1 − rate. Outside draws proceed unchanged.

For each extra round, sample uniformly across the full eligible 16³ section. Execute only at positions earning that round. For 2.5×, run one full extra pass and accept half of the next pass inside. Use a separate random stream for extra coordinate draws. Re-read the live state per sample and retain vanilla callback ordering. Zero randomTickSpeed means zero samples. Never repeat the entire weather or chunk routine.

A crop at 4× receives four times the expected opportunities. It can still fail a growth check. Sampling only inside the sphere with the entire section budget would overgrow tiny fields.

## Scheduled blocks and fluids

Use separate adapters around the block and fluid LevelTicks queues. Repeating the due-work poll at unchanged world time cannot bring future entries forward. [5]

- **Enter.** Before vanilla collection, transfer affected pending entries into a section-indexed local queue. Convert remaining delay to quarter-steps using the same game-time boundary as vanilla. Maintain one owner per type and position within each queue. Route new schedules, duplicate checks, pending queries, area copies and clears through that owner.
- **Advance.** Accrue the destination rate in quarter-steps each outer tick. Consume four units per full round and the remainder in a final fractional round. Dispatch due entries by deadline, priority and original sub-tick order. Validate current block or fluid type. A callback scheduling more work cannot re-enter the same drain. Preserve the vanilla minimum delay and per-pass limits.
- **Exit or save.** Restore remaining delay rounded up to whole ticks, preserving order. On save, serialize a vanilla-compatible snapshot once without duplicating live entries. On unload, release ownership after serialization. Reload with fields off and no offline catch-up. Test repeated crossings for rounding drift.

# Players, combat and integration

**05 / 06 · Implementation decisions**

## Split simulation from connection work

Trace ServerPlayer.tick, ServerPlayer.doTick and their callers in the pinned development workspace. Identify where each timer actually changes. Run living simulation, air, damage intervals, food, effects, fire, item use, attack recovery and movement on the local clock. Keep packet handling, keepalives, UI, statistics synchronization and tracking on the outer clock. Replaying the packet listener or both complete player methods risks duplicate work. [6]

**Movement.** Sample held input once and integrate movement and collisions per local step on the client. Send the resulting movement through a server-validated path. Validate against the assigned step count, collisions and allowed motion. Do not simply disable movement checks. At slow rates, hold simulation between steps while allowing camera movement and field controls. Test high latency, knockback and mounts before enabling multiplayer.

**Mining.** Track accumulated break progress on both MultiPlayerGameMode and ServerPlayerGameMode paths. Add the ordinary per-step destroy fraction for each earned player step while mining remains valid. Use the player’s clock even for a block across the boundary. Preserve tool, enchantment, underwater and airborne penalties. Scale the inter-block delay too. Validate reach, protection, tool changes and cancellation. Complete once, consume durability once and drop loot once. Never also multiply break speed. [7]

**Combat.** Advance the attack strength ticker and client indicator with the attacker. Advance hurt immunity, AI and retaliation timers with the victim. Process a click once at its arrival, allowing vanilla weak swings. No automatic attacks, extra reach or immunity bypass. At extreme rates click frequency and network latency limit useful attack speed.

**Overload protection.** Estimate step counts before accepting an extreme preset. Check a configurable work budget between rounds. If exceeded, stop extra rounds for the whole dimension, report the achieved rate, disable its fields and restore outstanding work. A single expensive callback can still stall a tick.

## Dependencies and protocol

Pin net.neoforged:neoforge:21.1.250. Use NeoForge SERVER ModConfigSpec for policy and client config for presentation. Register versioned CustomPacketPayload messages via RegisterPayloadHandlersEvent. Client requests carry desired state, preset ID and sequence. Server derives sender, center and radius, rejects stale or unauthorized requests, and returns the applied rate, effective tick and rejection reason. Sync tracking clients on join and changes. [1–3]

**Tickrate API 2.0.0** has a NeoForge 1.21.1 build. Prototype its temporary entity-rate support first. Verify exact signatures, priority, fractional rates, player coverage and round ordering in that jar. Use it only where it can own dispatch exclusively and meet the tests. Otherwise omit it and use narrowly scoped Mixins for missing hooks. Never stack two tick engines. The project overview alone does not establish block or player parity. [4]

# Verification and rollout

**06 / 06 · Release criteria**

## Test against an unmodified control

Use NeoForge GameTests for world fixtures, unit tests for clocks and queues, and two real clients on a dedicated server for prediction and input. Record actual simulation counts separately from wall time. Repeat in integrated single-player.

| Fixture | Required observation |
|---|---|
| Clock and boundary | Over 80 eligible ticks at ¼×, 1× and 4×, count 20, 80 and 320 steps. Check exact radius, just outside, vertical distance, equal-distance overlap and a moving center. |
| Survival | Compare submerged players after equal local steps. Match air, first damage, health and death. Repeat with Respiration. Compare sprint exhaustion, saturation, regeneration and starvation at fixed difficulty. |
| Mining and fights | Compare 40-step breaks at each rate. Switch tools midway and abort. Verify one drop. Log full-charge and hurt windows with a trapped mob, then release it and verify retaliation. |
| Machines and events | Compare furnace fuel and output, hopper inventory totals, TNT fuse, item expiry, repeater pulses and water flow. Save midway, unload and re-enter. Require no duplicates or lost updates. |
| Random sampling | Count opportunities over many seeded sections. Check expected inside ratios against a 99% statistical interval and unchanged outside frequency. Repeat with the gamerule at zero. |
| Client integrity | Test 0 and 150 ms simulated latency, rapid toggles, slow motion, mounts, death, reconnect and teleport. Require no repeated clicks, ghost breaks, stale HUD or unexplained corrections. |

## Limits and delivery order

Profile 1, 2 and 4 fields at 8- and 16-block radii in an empty area, a mob pen and a dense machine room. Report median and p95 milliseconds per tick, queue depth and achieved rate. Target p95 below 50 ms at 20 TPS on documented hardware. Reject excess activations. If sustained overload occurs, shut down fields together at a safe boundary, restore queues and notify players. Never silently spare players or accumulate catch-up debt.

**Build sequence.** First prove player air, movement, mining and combat at ¼× and 4×. Then integrate machines, random sampling and durable queues. Enable multiplayer after the latency suite passes. Keep extreme rates experimental. Publish a compatibility list for mods using independent clocks.

## Technical references

[1] [NeoForge artifact index](https://maven.neoforged.net/releases/net/neoforged/neoforge/21.1.250/) · [2] [Key mappings](https://docs.neoforged.net/docs/1.21.1/misc/keymappings/) · [3] [Payloads](https://docs.neoforged.net/docs/1.21.1/networking/payload/) · [4] [Tickrate API](https://www.curseforge.com/minecraft/mc-mods/tickrate-api) and [build](https://www.curseforge.com/minecraft/mc-mods/tickrate-api/files/6156267)

[5] [ServerLevel](https://mappings.dev/1.21.1/net/minecraft/server/level/ServerLevel.html) and [LevelTicks](https://mappings.dev/1.21.1/net/minecraft/world/ticks/LevelTicks.html) · [6] [ServerPlayer](https://mappings.dev/1.21.1/net/minecraft/server/level/ServerPlayer.html) · [7] [Client mining](https://mappings.dev/1.21.1/net/minecraft/client/multiplayer/MultiPlayerGameMode.html) and [server mining](https://mappings.dev/1.21.1/net/minecraft/server/level/ServerPlayerGameMode.html)
