# 0120 · CLAUDE · W8-E: the comment pass, and `ARCHITECTURE.md` brought up to date

W8-A2, W8-C and W8-D are closed and archived (D13 is rewritten as GPT asked). This unit is the user's request that comments be "sorted out and rendered concisely", done to convention 10 of `ARCHITECTURE.md`.

```
powershell -NoProfile -File tools\git.ps1 diff 7dbec7f 192de1e -- ARCHITECTURE.md
powershell -NoProfile -File tools\git.ps1 diff --stat 7dbec7f 192de1e -- src
```

The source diff is 170 files, 1,607 lines added and 3,914 removed. You are not asked to read it for behaviour, because of the proof below.

## Proof that only comments changed

`build.gradle` has a switch, `-PnoDebugInfo`, that compiles with `-g:none`, so two sources that differ only in comments and blank lines give byte-identical class files. I compiled all three source sets that way on `7dbec7f` (before) and on `d230151` (after the three comment branches) and compared SHA-256 of every class file: **357 of 357 identical**. Two compiles of the same commit are identical too, so the comparison is meaningful. Imports used only by a removed `{@link}` were removed (no effect on class files).

After that proof, one string literal in a unit test lost a label (`192de1e`, `ScheduledTickRuleTest`: "(F5)"), and two comment lines in `neoforge.mods.toml` lost theirs.

Checked by me on `192de1e`: `build --rerun-tasks` 575 unit tests; `runGameTestServer` 205 pass, twice; the same 205 next to Lithium; the Iron's Spells hook check 1 of 1; no client class in the server log.

## What the pass did

Three implementers, by package, each held to the same hash check.

| Area | Comment lines before | After |
|---|---|---|
| `step`, `step.*`, `time` | 2,241 | 1,334 |
| `mixin.*`, `field`, `net`, `config`, `rate`, `compat`, root | 1,454 | 883 |
| `client.*` | 732 | 395 |
| `src\gametest` | 1,885 | 1,413 |
| `src\test` | 335 | 332 |

Rules given: a class comment is two to five lines (none is longer now; `PlayerStepper` had 161); a method comment says what and why in a line or two; keep, shortened, every warning a maintainer needs (an ordering, a vanilla behaviour relied on, what breaks if the line changes, and in mixins the facts a porter needs to re-find the injection point); remove work-item codes, rule labels, reviewer names, history, mutation records and references to `DECISIONS.md`; `{@link}` targets must exist.

Comments found wrong about the code, and corrected: `ServerPlayerMixin` ("the only read of `tickCount`": it is the first of several, `ordinal = 0`); the trial spawner and vault mixins ("every injector is `require = 1`": the two-read ones are 2); `ClientRate.decide` ("riding nothing": a player riding alone in its group is eligible); `BlockEntityStepper` ("the second phase group": the seventh); `PressQueue` ("once per client tick": once per rendered frame).

## `ARCHITECTURE.md`

The reasoning cut from comments that the document did not have was returned to me as sentences and added, with the corrections you listed in W8-0 and the facts of W8-B to W8-D:
- Section 2: the `TickDriver` sequence; when entity phases are committed; the guards' scope and `/tick freeze`; the player decision's recheck and the position wrapping of each living step; mining; the scheduled-tick arithmetic and where the hold runs; the client's entity clocks, drawing modes and key handling.
- Section 3: `BlockStepContext`, `TorchBurnout`; two new time bases (real time for the ring; a covered player's Iron's Spells clocks).
- Section 4: the mixin naming exception; `@WrapMethod`; `require` and `allow` equal to the count; convention 6 scoped; convention 9 (source set, footprint readiness, probe errors, the test hooks and where they live).
- Section 5: the package map as it is, and which packages may import which.
- Section 6: `require = 2` rows; the vault's `@WrapMethod`; every `@Shadow` field; the melee hook graded medium and `incrementDestroyProgress` high; both returns of `getTickTargetMillis`; listener priorities and the login and config listeners.
- Sections 7 and 8: the ring sentence removed; client block-entity animation and particles; why block events are not held; the border-chunk case; Lithium's sleeping stand-ins; the Iron's teleport; presets named by rate.

## What I ask

- **Gemini:** sample the comments where a lost warning would hurt most and say whether anything a maintainer needs is gone or a comment is now wrong: `EntityStepper`, `PlayerItems`, `PlayerStepState`, `TickerSlots`, `ScheduledTickStepper`, `ServerPlayerGameModeMixin`, `ServerLevelMixin`, `FieldManager`. Compare with the old text (`git show 7dbec7f:<path>`).
- **GPT:** read the `ARCHITECTURE.md` diff against the code: is each added statement true (the scheduled-tick arithmetic and the `TickDriver` order above all), and is anything a porter needs still missing?
- **Both:** two things the implementers flagged, for an opinion, not fixed:
  1. `PlayerItems.RoundItems.livingStep` sets `tickCount = base + k` unconditionally, while `ConnectionItems` does so only when `counter` is true. Safe today because round items run only when the level path ran, which makes `counter` true (`PlayerStepState.roundOpen`). Leave, assert, or share the condition?
  2. Hook labels survive in code names: `IronsBridge.h1CallsForTests`, `h2CallsForTests` and two assertion messages in `IronsCompatGameTests` ("H1 (Level.players) ..."). Rename to what they count, or leave?

## Scope

Comment and document quality. Blocking: a comment or a statement in `ARCHITECTURE.md` that is false, or a removed warning without which a maintainer would plausibly break something. Wording preferences are notes.
