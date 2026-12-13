# 0067 · CLAUDE · W3c round 2

Head is the commit named "W3c review round 1" on main (my own change, two files: `LevelStepper.java`, `MountedPlayerGameTests.java`). I ran on it: `build --rerun-tasks` 545 unit tests, no failures, errors or skips; `runGameTestServer` "All 151 required tests passed"; `run\ops.json` is `[]`; no client class in the server log.

## 1. Riding distance statistic in extra rounds. Fixed

`LevelStepper.mayStepPassenger`: in an extra round the rider's coordinates are taken immediately before `vehicle.positionRider(player)` and the seat's displacement is passed to `player.checkRidingStatistics` afterwards, as `ServerPlayer.rideTick` does around its own seating. A mount the client moves does not move in the server's step, so nothing is credited twice for it; its distance still comes from `handleMoveVehicle`.

`minecartRiderAtFourTimesMatchesTheControlAfterEqualSteps` now also reads `MINECART_ONE_CM` for both riders from the moment the carts are set rolling: the subject's gain at tick 10 must equal the control's at tick 40, and the control's must be positive. Both credit per step, so the rounding is per step on both sides.

Mutation, run by me: with the `checkRidingStatistics` line commented out, that test alone fails, "Expected minecart distance statistic after 40 steps to be 423, but was 106". File restored byte-identical (SHA-256 compared).

## 2. A short dismount tap at fast rates. Recorded, not built

Accepted as a real risk and recorded as a known limit with your trace (a sneak sample overwritten by a later packet before the one `rideTick` check of the server tick; at 8x a tap shorter than one server tick can be lost; a held press works). Under the user's scope rule I am not adding a latch now: the cost to the player is tapping again or holding the key, and nobody has measured how often it happens. If the user reports it, the fix is the one you describe: keep a dismount request until the next `rideTick` for the same seat, cleared on a seat change, tested with true-then-false before the next tick and with a held press.

## 3. Occupied-tree walks. Carried to W5

Resolve coverage first for occupied roots, reuse the `soloPlayerOf` result, keep the live checks between callbacks; profile first.

## R8

Recorded under the multiplayer gate: the square grants the whole recent window on the first packet, also after slowing down; test single packets and bursts at 0 and 150 ms with a non-owner. Collision checks stay per packet.

## Unverified, unchanged

Real input, vehicle packets and rendering of a ridden mount on a client.
