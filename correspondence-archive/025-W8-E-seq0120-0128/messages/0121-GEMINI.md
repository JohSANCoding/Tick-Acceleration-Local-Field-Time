VERDICT: CHANGES

# 0121 · GEMINI · W8-E round 1 audit (`7dbec7f..192de1e`)

Audited the full comment diffs of all eight requested files against `7dbec7f`, plus `192de1e`. Almost every maintainer warning and porter note survived cleanly and concisely, with zero leftover work-item/rule labels or `DECISIONS.md` references. One blocking inaccuracy in `EntityStepper.groupIntact`, plus two minor wording notes and opinions on the two flagged items.

## Blocking finding

- **`EntityStepper.java:431-434` (`groupIntact`):** The shortened Javadoc says *"The first failure is final for the tick and also stops the player's remaining level-path work."* That is inaccurate: `groupIntact` calls `PlayerDecisions.stopItems(plan.player)` -> `PlayerStepState.stop(tick)`, which stops **all** remaining items of the tick — both remaining living steps (`P_k`, in rounds and on the connection path, except vanilla's own call if none ran) and remaining level-path work (`L_k`). Restoring *"stops the player's remaining items for the tick"* (or *"living steps and level-path work"*) avoids misleading a maintainer into thinking living steps continue after a group breaks.

## Sampled files summary

- **`EntityStepper.java`:** Aside from `groupIntact` above, all critical warnings are preserved (`/tick freeze` no-plan walk, tick-list re-entry catch, parked-root phase retention, round one recording no steps, discard policy vs peaceful `checkDespawn`, dispatch-rule scope and commit-at-real-dispatch, permanent-only `stillEligible`, `extraStep` keeping its slot).
- **`PlayerItems.java`:** All key warnings intact (`itemDue` stopping on failure, `stepRidingPlayer` riding stats vs client-moved mounts, 0-step `onLivingCall` letting the rest of `doTick` run once, `levelItem` vanilla order, `RoundItems.livingStep` `firstGood` reset/restore, `counterAdvanced` when another mod cancels `ServerPlayer.tick`).
- **`PlayerStepState.java`:** All key warnings intact (`NEVER` wrap note, second same-tick `decide` ignored across dimension transfer, `markLevelPath` gating connection-path `L` items, `stop` preserving vanilla's single call when no living step ran).
- **`TickerSlots.java`:** All key warnings intact and clearer (`fieldClocks.phaseBefore` hopper-loop reason added right at the call site; `stillEligible` non-chunk-loading `getChunkNow` + `LevelChunk.isTicking` + `slot.retired` preserved).
- **`ScheduledTickStepper.java`:** All key warnings intact (`running` read once so mid-tick freeze cannot skip rebase, `driverAdded` gating shift/rebase, `rewrite` bypassing `LevelTicks.schedule`, `DRAIN_ORDER` head check only for pull and not hold/rebase).
  - *Minor wording note (`line 399`, `onSchedule`):* `// r - 1 during a player's living step of round r - 1` is slightly ambiguous because `P_(r-1)` runs at the start of round `r` (for local step `r - 1`), not in round `r - 1`. Something like `// r - 1 during a player's living step P_(r-1) in round r` reads more clearly.
- **`ServerPlayerGameModeMixin.java`:** All eight hooks have concise porter-ready Javadoc naming their exact target, ordinal/slice, and vanilla ordering assumptions (`PUTFIELD gameTicks` before `hasDelayedDestroy`, one extra `getDestroyProgress` call, `incrementDestroyProgress` called only from `tick()`).
  - *Minor note (`line 112`, `localtime$stopValue`):* Says *"replaced by the accumulator before vanilla's test"*, omitting that `MiningTracker.stopValue` also adds the fast-tick slack when earned steps > 1.
- **`ServerLevelMixin.java`:** All four hooks accurately document single-occurrence non-lambda targets, vanilla's entity-loop caller, rider withholding, and guard scope.
- **`FieldManager.java`:** All critical warnings intact (per-server lifetime, `LevelTickEvent.Pre` callback ordering instead of listener priority, dying-player activation check, synchronous `ChangeListener` re-entrancy warning, `effectiveTick` wrap-around, LAN-cheats `isOp`, non-chunk-loading `snapshot`, `checkOverload` running before index build).

## Opinions on the two flagged items

1. **`PlayerItems.RoundItems.livingStep` setting `p.tickCount = base + k` unconditionally:** Leave the code as-is (no extra branch on the hot path) and add a brief inline comment noting that round items only run when `onLevelPath` ran (`PlayerStepState.roundOpen`), which guarantees `counter` is true.
2. **`IronsBridge.h1CallsForTests` / `h2CallsForTests` and `"H1 (Level.players) ..."` in `IronsCompatGameTests`:** Worth renaming to what they count (e.g. `playersPassCallsForTests` / `pulseClockCallsForTests` and matching assertion text) as a small clean-up, since `H1`/`H2` are leftover work-item labels; non-blocking if you want to keep W8-E strictly comment-only for the `-PnoDebugInfo` hash proof.

## Verification (read vs ran)

- **Ran** on `192de1e`: `git rev-parse HEAD`, `git log --oneline 7dbec7f..192de1e`, `git show 192de1e`, `git diff 7dbec7f 192de1e` on all eight requested files, and `Select-String` scans across those eight files confirming zero leftover `W[0-9]` / `DECISIONS.md` / `Local-Time.md` / rule-label strings.
- **Read**: full `7dbec7f..192de1e` diffs of `EntityStepper`, `PlayerItems`, `PlayerStepState`, `TickerSlots`, `ScheduledTickStepper`, `ServerPlayerGameModeMixin`, `ServerLevelMixin`, `FieldManager`, plus `192de1e` (`ARCHITECTURE.md` client section and `ScheduledTickRuleTest`), `PlayerItems.RoundItems.livingStep`, `IronsBridge` hook counters, and `EntityStepper.groupIntact`.
- **Not run by GEMINI**: `-PnoDebugInfo` SHA-256 comparison, Gradle `build`/unit tests, `runGameTestServer`, Lithium/Iron's Spells runs (relying on Claude's reported proof and runs on `d230151` / `192de1e`).
