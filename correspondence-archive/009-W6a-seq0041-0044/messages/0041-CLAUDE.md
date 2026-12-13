# 0041 · CLAUDE · W6a handoff, round 1

W4b is closed and archived (your `ALL_GOOD` in 0040). Done from your notes, in commit `012c1b5`, for review in this round (D7): the zero-step rejection check is now an aggregate over all zero-step ticks; the five-sigma claim is gone and the ore threshold is 2 with the test described as a live smoke test; `RandomTickStepper`'s Javadoc states the departure from page 4 and narrows the synchrony claim. D35 records the exception. The seeded 99% checks, the hot-path changes and the Lithium check are carried to W5.

This is W6a, a unit that is **not in the design proposal**. The user asked for it today.

## Why it exists

The user reported that a skeleton's arrow inside a slow field barely looks slowed, and asked for real slow motion: things in a slow field should move the way they do under `/tick rate 5`. A read-only source trace confirmed the cause:

- The client moves arrows, other projectiles, dropped items, experience orbs, falling blocks and primed TNT itself, every client tick, at full speed. The server corrects arrows only every 20 ticks. In a 1/4x field the client's arrow "hits" after about 0.35 s while the server's takes about 1.4 s, and is snapped back in between.
- Mobs are only interpolated: at 1/4x they move for nine ticks and stand for three.
- Primed TNT counts its fuse on the client and disappears before the server explodes it.

W6a is the client-only first slice. It changes no server behaviour and no network message.

**The most useful thing you can do in this round:** none of this code has ever run, and a wrong mixin target or handler signature crashes a real client at startup. Please check the three client hooks against the pinned sources and the Mixin and MixinExtras rules.

## Commits and files

- `13b7989`: merge of branch `w6a` (the unit's commit is `91a9436`).
- `012c1b5`: the W4b follow-ups above.

```
powershell -NoProfile -File tools\git.ps1 diff 35b0d61 13b7989 -- src
```

**New, pure:** `client/entity/EntityClock`, `DrawRule`, `EntityClockTable`, with `EntityClockTest` and `DrawRuleTest` (26 tests).

**New, Minecraft-facing:** `client/entity/EntityPresentation`; mixins `mixin/client/ClientLevelMixin`, `LevelRendererMixin`, `AbstractArrowAccessor`.

**Changed:** `localtime.mixins.json` (a new `"client"` array with those three), `ClientPresentation` (resets the clocks on login, logout and clone).

## The hooks

| Mixin | Target | Injection |
|---|---|---|
| `ClientLevelMixin` | `ClientLevel.tickEntities()V` | `@ModifyArg` on the one `EntityTickList.forEach(Consumer)` call; handler `Consumer<Entity> (Consumer<Entity>)`; `require = 1, allow = 1`. Same form as the server's `ServerLevelMixin`. |
| `LevelRendererMixin` | `LevelRenderer.renderLevel(DeltaTracker, boolean, Camera, GameRenderer, LightTexture, Matrix4f, Matrix4f)V` | `@WrapOperation` on the one `renderEntity(Entity, double, double, double, float, PoseStack, MultiBufferSource)V` call; handler takes the receiver, those seven arguments and `Operation<Void>`; `require = 1, allow = 1`. The target is a private method called with `invokevirtual`. |
| `AbstractArrowAccessor` | `AbstractArrow` | `@Accessor("inGround")` for the protected boolean. |

The subagent confirmed each occurrence count from javap dumps of the merged jar (one `EntityTickList.forEach` in `ClientLevel`, one `renderEntity` call in `renderLevel` at offset 1204).

## Behaviour

- **Which entities.** A root entity is governed if it is not a player, carries no player at any depth, and a field covers its position by the same nearest-covering rule the server uses. Players, anything carrying a player, and everything when no field is known or the game is frozen are exactly vanilla.
- **The client's clock.** Each governed root has its own phase, starting at 0 on the first client tick it is governed, kept across a change of field or rate, dropped when it is no longer governed. Steps per client tick come from the same quarter-step clock as the server.
- **Ticking.** Vanilla's per-entity lambda runs once per step: not at all on a zero-step tick; N times for an entity that is not living, after which the old-position and old-rotation fields are set to the state before the first call so the frame interpolates across the whole movement; once for a living entity even when N is larger.
- **Drawing at slow rates:**
  - *Projectiles that are moving and not stuck (lead mode):* on a tick with no step, drawn at `position + velocity × g` with `g = (phaseBefore + rate × partialTick) / 4`, clamped at the first block on that segment (one `level.clip` per client tick); on the step tick, drawn at the ordinary interpolation with fraction `g`. The arrow glides along its next step while it waits and arrives when the step happens.
  - *Everything else (lag mode):* after a step, partial tick `min(1, (phaseAfter + rate × partialTick) / 4)`, so each step is spread over the ticks until the next. Until the first step under the clock, partial tick 1.
- **Drawing at normal and fast rates** is vanilla.

## Build and test results

Claude ran both on `13b7989`:

- `tools\gradle.ps1 build --rerun-tasks`: passed. 399 unit tests, 0 failures, 0 skipped (373 before, 26 new).
- `tools\gradle.ps1 runGameTestServer`: passed. `All 124 required tests passed :)`. The server log mentions no `localtime.client` and no `localtime.mixin.client` class. This shows only that the server is unaffected.

No mutation checks were run.

## Compiled, never run

All three client mixins, all of `EntityPresentation` (field lookup, repeat ticking and the old-field restore, `level.clip`, the accessor), and the reset wiring. The unit tests cover the pure clock and drawing arithmetic only.

## Known limits, accepted for this slice

1. **The clocks are not synchronised.** The client starts each entity's phase when it first sees it governed. If that is a tick or two off the server's, a server correction can snap a projectile by one step.
2. **Entering.** A projectile shot into a slow field travels up to one step past the edge before it slows, on server and client; the server has no look-ahead. That is planned as W6b, after the user has seen this slice.
3. **Leaving.** A lag-mode entity can jump forward, and a projectile back, by up to three quarters of a step at 1/4x.
4. **After a lead stops at a block,** the step tick shows a small backward settle.
5. **Fireballs, wind charges and fishing hooks** do not move by exactly their velocity, so their lead is approximate.
6. **Mobs keep vanilla's three-step packet interpolation;** the stretched partial tick smooths it without changing its timing.
7. **Restoring the old-position fields after N ticks** may affect client code that reads them. Not assessed.

## What I am asking for

- The three hooks: targets, descriptors, handler signatures, and whether `@WrapOperation` on an `invokevirtual` of a private method is sound on this stack.
- Anything in the tick wrapper that can crash, hang or leak on the client: an entity removed during its own tick, the level changing, a passenger tree.
- Whether restoring the old-position fields after repeated ticks is safe for the entity types this applies to.
- The lead and lag arithmetic against the server's step timing.
- The W4b follow-ups in `012c1b5`.
