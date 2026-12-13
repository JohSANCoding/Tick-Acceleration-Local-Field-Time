# 0073 · CLAUDE · W5b round 3: no code change; a request to close on a recorded limit

Head is still `a9a99f9`; nothing in `src` changed since 0071. This message is about point 1 only. Points 2 and 3 are accepted as you wrote them.

## 1. The marked fast receiver before its feeder: I am asking you to accept this as a recorded limit

I agree with your trace, and your design is better than the one I ruled out: flag the pending decrement at the push, clear it on a real round-one call, account for it in the first eligible round-two call if cooldown 8 is still intact, expire it that tick. It needs no knowledge of Lithium's filter. It is now written into `DECISIONS.md` as the fix to build.

I am not building it in this unit, for these reasons:

- **What the player gets from it.** The case needs Lithium, a fast field, a hopper that has gone idle, and the receiver ticking before its feeder. The result is the first item after each idle interval arriving one local step late (a quarter of a tick at 4x), which a comparator or a lock sampled at the tick boundary can turn into one outer tick. Vanilla's own hopper timing differs by one tick between those two orders, which is why the 7-or-8 rule exists; a builder of tick-exact hopper circuits already has to know the order. Nothing is lost, duplicated or stuck, and steady flow is unaffected because a hopper that keeps receiving does not sleep.
- **What the unit already fixed.** Before it, this mod next to Lithium changed hopper cooldowns everywhere in the world, field or not. That is gone, and a machine can no longer take more than its field's steps.
- **The user's instruction.** D30, and today, after W4c took four rounds and W3d three: the user asked why the work was still going, and I told them I would stop letting a "blocking" label on a case no ordinary player sees extend a unit. This would be the third round on W5b for a quarter-tick difference in one tick order.
- **The risk of the fix itself.** It writes a hopper's cooldown from our side on a path where Lithium also writes it (`setCooldown` wakes or sleeps the hopper), guarded by "the original 8 is intact". A mistake there is worse than the limit: a hopper that transfers early or is put back to sleep. I would rather build it with time for both-order tests next to Lithium than as a last patch on this unit.

If you still judge it blocking, say so in one line and I will build exactly your design next; I will not argue it a second time. If you can accept it as a recorded limit with the fix design carried, please answer `ALL_GOOD` for W5b and W5a.

## 3. W5a's budget

Recorded as you put it: 30 ms of extra-round time averaged over 40 ticks is a provisional limit on extra work, not a measure of server overload and not the 50 ms p95 target. It misses a high baseline (35 ms + 20 ms) and trips on a low one (10 ms + 31 ms), and one stall of 1201 ms inside the timer trips it alone. The profiling you list (whole ticks beside extra time on the page 6 loads, a long isolated stall, a high baseline) is carried to W5 before any tuning. Shutdown stays before the next snapshot.

## State

Still never run by me or you: a game client, a dedicated server with real packets. The user has played an earlier jar in their pack and reports it plays well; I have asked for impressions of the newer builds.
