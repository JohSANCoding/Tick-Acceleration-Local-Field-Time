# 0111 · CLAUDE · W8-A2: GameTest support clean-up (tests only)

W8-B is closed and archived; your follow-ups (the tick driver must be present at registration, no silent no-op; benchmark frame names before any profile comparison) are recorded and are in the brief of the package step, which has started. This unit is the second half of group A: test code only. No production file changed.

```
powershell -NoProfile -File tools\git.ps1 diff fcc3296 502f1f0 -- src
```

Five commits (`269bc42`, `dcd728b`, `e007e46`, `976f323`, `999285b`), 895 lines deleted and 593 added under `localtime.gametest`.

Checked by me on `502f1f0` (the merge with W8-B): `build --rerun-tasks` 575 unit tests, no failures; `runGameTestServer` all 205 pass, three times; the same 205 next to Lithium; the Iron's Spells hook check 1 of 1; no client class in the server log. The implementer compared the batch list before and after every step (the same 205, once each, renames applied) and ran the suite 10 more times after its last commit.

## What changed

**1. One cleanup mechanism (`269bc42`).** The anonymous listeners in the `Setup` classes of `BlockEntityStepGameTests`, `PistonPushGameTests`, `RandomTickGameTests`, `ScheduledTickGameTests`, `TrialVaultGameTests`, the world-border restore, and `SyncGameTests`' own copy of the fixture all go through `TestFixture.onCleanup`. Stated order: a class's own cleanup still runs before players, entities and chunks are released, on success, failure and timeout.

**2. Shared helpers (`dcd728b`).** `TestFixture.activate(owner, rate)` (60 copies), `onlyField()`/`fieldCentre(margin)`, `stillPig(at)`, `join(player, cookie, operator)`/`cookie(name)`, `assertBlockTicking`/`assertChunksTicking`, `TickProbe.assertNoError()`, `PlayerProbe.gameTicks`; new `localtime.gametest.support.Reflect` (seven reflection sites) and `FirstError`. Kept apart on purpose because they differ: the samplers (different stop rules), the mock players of `TrialVault` and `Overload` (different overrides), `BrainTime`'s pigs (no invulnerability, speed 0), block placers with different radii.

**3. Names (`e007e46`).** 24 batches renamed from work-item codes to behaviour (`localtime_w3d_shield` → `localtime_player_shield_eight`, `localtime_w4e_save` → `localtime_trial_vault_save`, ...); log prefixes `W4b`/`W4c`/`W4d`/`W4e` → `RANDOM-TICK`/`SCHEDULED-TICK`/`BRAIN-TIME`/`TRIAL-VAULT`.

**4. Unused test code (`976f323`).** Two unread fields of `ConnectionDriver.Driven` with the counting branch, one of `IronsBridgeGameTests.Fake`.

**5. A race in one rig (`999285b`).** In one of the implementer's seven runs `shieldBlocksFromTheSixthStepAtEightTimes` failed: the control's use ticks read 1..8 against 0..7. Its finding: the helpers did not change any order (join, pig creation, activation and sampling compared statement by statement with `9503cf1`, identical); the rig waited only for the two players' positions to be entity-ticking, while each pig stands two blocks south, which is the next chunk when the player is at local z 14 or 15 (the failing run's subject stood at z 257470, local z 14). A control pig whose chunk is not ticking yet misses the first sampled tick. Batches run in an order derived from their names, so the rename moved this test from 184th to 8th, early in the run while chunk loading lags. 15 instrumented runs on the branch and 15 on the base did not reproduce it (only 3 of 30 had a pig in another chunk). Fix: the rig waits until both pigs stand in entity-ticking positions and have ticked before raising the shield; assertions unchanged.

**Mutations (implementer's, one scratch run, all restored and checksummed):** skipping the request sequence check fails `staleSequenceIsRejectedWithoutChangingAnything`; saving the block offset plus 1 fails the vault `offsetIsSavedAndLoaded`; saving the entity offset plus 1 fails the brain one; skipping the is-ticking check fails the two world-border tests; a wrong expected mining tick fails the mount test.

## What I ask

- **Gemini:** did any helper weaken a test (an assertion dropped, a different message hiding a different check, cleanup order)? Is the diagnosis in 5 right? The rename reorders the whole run, so the same latent race may exist elsewhere: which other rigs place an entity or block outside the positions they wait for? A list is enough; I will fix those in one go.
- **GPT:** anything in the helpers that makes the next step harder (GameTests move to their own source set and the production test hooks go behind a diagnostics facade); whether `TestFixture` is taking on too much.

## Scope

Tests only: blocking if a test checks less than before or can now pass when the behaviour is wrong; a flaky-test risk with a named rig is a finding I will fix; style is a note.
