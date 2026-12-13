package localtime.gametest;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntConsumer;
import localtime.LocalTime;
import localtime.config.ServerConfig;
import localtime.field.ActivationResult;
import localtime.field.Field;
import localtime.field.FieldIndex;
import localtime.step.LevelStepper;
import localtime.step.StepLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * GameTests for unit W1b: server-side stepping of non-player entities inside a field.
 *
 * <p>{@code Entity.tickCount} grows by exactly one per simulation step (vanilla increments it in
 * {@code tickNonPassenger} and {@code tickPassenger}), so it gives an exact step count. Counts are sampled at the end of
 * level ticks ({@code LevelTickEvent.Post}, see {@link TickProbe}), so a window of {@code n} samples spans exactly
 * {@code n} level ticks.
 *
 * <p>Test entities float in the air above the field owner's feet (no gravity, no AI, invulnerable, persistent), so
 * they keep their exact positions. Each test has its own batch: fields are per dimension.
 */
@GameTestHolder(LocalTime.MODID)
@PrefixGameTestTemplate(false)
public final class EntityStepGameTests {
    private static final int QUARTER = 1; // 1/4x
    private static final int HALF = 2; // 1/2x
    private static final int FAST = 16; // 4x
    private static final int TIMEOUT = 400;

    private EntityStepGameTests() {
    }

    /** Page 6, "Clock and boundary": 80 ticks at 1/4x give 20 steps; outside, 80. */
    @GameTest(template = "empty", batch = "localtime_step_quarter", timeoutTicks = TIMEOUT)
    public static void quarterSpeedTakesTwentyStepsInEighty(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        helper.assertValueEqual(fx.manager.activate(owner, QUARTER), ActivationResult.ACTIVATED, "activation");
        Entity[] e = new Entity[2];
        Samples[] s = new Samples[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> {
                    Vec3 c = centre(fx);
                    e[0] = pig(fx, c.add(2, 3, 0));
                    e[1] = pig(fx, c.add(ServerConfig.radius() + 6, 3, 0));
                }))
                .thenWaitUntil(() -> fx.assertEntityTicking(e))
                .thenExecute(fx.step(() -> s[0] = Samples.start(fx, 80, e)))
                .thenWaitUntil(() -> Samples.assertDone(helper, s[0]))
                .thenExecute(fx.step(() -> {
                    s[0].assertElapsed(helper, 80);
                    helper.assertValueEqual(s[0].total(0), 20, "steps inside at 1/4x over 80 ticks");
                    helper.assertValueEqual(s[0].total(1), 80, "steps outside over 80 ticks");
                    helper.assertValueEqual(s[0].recorder.despawnChecks(e[0]), 20, "despawn checks inside");
                    helper.assertValueEqual(s[0].recorder.despawnChecks(e[1]), 80, "despawn checks outside");
                    helper.assertValueEqual(s[0].tickEvents(e[0]), 20, "tick events inside");
                    // A tick that earns 0 steps does not tick the entity at all: deltas are 0 or 1, one in every 4.
                    for (int i = 0; i < 80; i++) {
                        int d = s[0].delta(i, 0);
                        helper.assertTrue(d == 0 || d == 1, "per-tick steps at 1/4x must be 0 or 1, got " + d);
                    }
                    for (int i = 0; i + 4 <= 80; i++) {
                        int window = s[0].delta(i, 0) + s[0].delta(i + 1, 0) + s[0].delta(i + 2, 0)
                                + s[0].delta(i + 3, 0);
                        helper.assertValueEqual(window, 1, "steps in ticks " + i + " to " + (i + 3));
                    }
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    /** Page 6, "Clock and boundary": 80 ticks at 4x give 320 steps; outside, 80. Despawn checks match the steps. */
    @GameTest(template = "empty", batch = "localtime_step_fast", timeoutTicks = TIMEOUT)
    public static void fourTimesTakesThreeHundredTwentyStepsInEighty(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        helper.assertValueEqual(fx.manager.activate(owner, FAST), ActivationResult.ACTIVATED, "activation");
        Entity[] e = new Entity[2];
        Samples[] s = new Samples[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> {
                    Vec3 c = centre(fx);
                    e[0] = pig(fx, c.add(2, 3, 0));
                    e[1] = pig(fx, c.add(ServerConfig.radius() + 6, 3, 0));
                }))
                .thenWaitUntil(() -> fx.assertEntityTicking(e))
                .thenExecute(fx.step(() -> s[0] = Samples.start(fx, 80, e)))
                .thenWaitUntil(() -> Samples.assertDone(helper, s[0]))
                .thenExecute(fx.step(() -> {
                    s[0].assertElapsed(helper, 80);
                    helper.assertValueEqual(s[0].total(0), 320, "steps inside at 4x over 80 ticks");
                    helper.assertValueEqual(s[0].total(1), 80, "steps outside over 80 ticks");
                    helper.assertValueEqual(s[0].recorder.despawnChecks(e[0]), 320, "despawn checks inside");
                    helper.assertValueEqual(s[0].recorder.despawnChecks(e[1]), 80, "despawn checks outside");
                    for (int i = 0; i < 80; i++) {
                        helper.assertValueEqual(s[0].delta(i, 0), 4, "steps inside in tick " + i);
                        helper.assertValueEqual(s[0].delta(i, 1), 1, "steps outside in tick " + i);
                    }
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    /**
     * Just inside the radius is affected, just outside is not, horizontally and vertically. Items of different kinds
     * are used because they neither push each other nor merge, so 0.1 blocks apart they keep their exact positions.
     */
    @GameTest(template = "empty", batch = "localtime_step_boundary", timeoutTicks = TIMEOUT)
    public static void boundaryIsExactInEveryDirection(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        helper.assertValueEqual(fx.manager.activate(owner, FAST), ActivationResult.ACTIVATED, "activation");
        Entity[] e = new Entity[4];
        Samples[] s = new Samples[1];
        double eps = 0.05;
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> {
                    Vec3 c = centre(fx);
                    double r = ServerConfig.radius();
                    double h = 3.0; // height above the owner's feet, so the horizontal pair is in the air
                    double flat = Math.sqrt(r * r - h * h);
                    e[0] = item(fx, c.add(flat - eps, h, 0), Items.STICK); // just inside, mostly horizontal
                    e[1] = item(fx, c.add(-(flat + eps), h, 0), Items.STONE); // just outside, other side
                    e[2] = item(fx, c.add(0, r - eps, 0), Items.DIRT); // just inside, straight up
                    e[3] = item(fx, c.add(0, r + eps, 0), Items.SAND); // just outside, straight up
                    FieldIndex index = fx.index();
                    for (int i = 0; i < 4; i++) {
                        boolean inside = index.resolve(e[i].getX(), e[i].getY(), e[i].getZ()) != null;
                        helper.assertValueEqual(inside, i % 2 == 0, "index membership of probe " + i);
                    }
                }))
                .thenWaitUntil(() -> fx.assertEntityTicking(e))
                .thenExecute(fx.step(() -> s[0] = Samples.start(fx, 10, e)))
                .thenWaitUntil(() -> Samples.assertDone(helper, s[0]))
                .thenExecute(fx.step(() -> {
                    s[0].assertElapsed(helper, 10);
                    helper.assertValueEqual(s[0].total(0), 40, "just inside (horizontal)");
                    helper.assertValueEqual(s[0].total(1), 10, "just outside (horizontal)");
                    helper.assertValueEqual(s[0].total(2), 40, "just inside (vertical)");
                    helper.assertValueEqual(s[0].total(3), 10, "just outside (vertical)");
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    /** Within one outer tick, entities in a 4x field step in rounds (A B C, A B C, ...), in vanilla's order. */
    @GameTest(template = "empty", batch = "localtime_step_interleave", timeoutTicks = TIMEOUT)
    public static void roundsInterleaveInVanillaOrder(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        helper.assertValueEqual(fx.manager.activate(owner, FAST), ActivationResult.ACTIVATED, "activation");
        Entity[] e = new Entity[3];
        Samples[] s = new Samples[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> {
                    Vec3 c = centre(fx);
                    e[0] = pig(fx, c.add(2, 3, 0));
                    e[1] = pig(fx, c.add(-2, 3, 0));
                    e[2] = pig(fx, c.add(0, 3, 2));
                }))
                .thenWaitUntil(() -> fx.assertEntityTicking(e))
                .thenExecute(fx.step(() -> s[0] = Samples.start(fx, 3, e)))
                .thenWaitUntil(() -> Samples.assertDone(helper, s[0]))
                .thenExecute(fx.step(() -> {
                    Map<Long, List<Entity>> byTick = new LinkedHashMap<>();
                    for (TickProbe.Tick t : s[0].recorder.ticks) {
                        byTick.computeIfAbsent(t.gameTime(), k -> new ArrayList<>()).add(t.entity());
                    }
                    helper.assertValueEqual(byTick.size(), 3, "ticks observed");
                    for (Map.Entry<Long, List<Entity>> tick : byTick.entrySet()) {
                        List<Entity> order = tick.getValue();
                        helper.assertValueEqual(order.size(), 12, "tick events in game tick " + tick.getKey());
                        List<Entity> roundOne = order.subList(0, 3);
                        Set<Entity> distinct = Collections.newSetFromMap(new IdentityHashMap<>());
                        distinct.addAll(roundOne);
                        helper.assertValueEqual(distinct.size(), 3, "round one visits each entity once");
                        for (int round = 1; round < 4; round++) {
                            List<Entity> later = order.subList(3 * round, 3 * round + 3);
                            helper.assertTrue(sameOrder(later, roundOne), "round " + (round + 1) + " of game tick "
                                    + tick.getKey() + " is not in round-one order: " + names(order, e));
                        }
                    }
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    /** Timed vanilla behaviour runs on local time: a primed TNT's fuse and an item's age. */
    @GameTest(template = "empty", batch = "localtime_step_timers", timeoutTicks = TIMEOUT)
    public static void fuseAndItemAgeRunOnLocalTime(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        helper.assertValueEqual(fx.manager.activate(owner, FAST), ActivationResult.ACTIVATED, "activation");
        PrimedTnt[] tnt = new PrimedTnt[2];
        ItemEntity[] items = new ItemEntity[2];
        Samples[] s = new Samples[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> {
                    Vec3 c = centre(fx);
                    double out = ServerConfig.radius() + 6;
                    tnt[0] = tnt(fx, c.add(3, 3, 0), 200);
                    tnt[1] = tnt(fx, c.add(out, 3, 0), 200);
                    items[0] = item(fx, c.add(-3, 3, 0), Items.STICK);
                    items[1] = item(fx, c.add(-out, 3, 0), Items.STICK);
                }))
                .thenWaitUntil(() -> fx.assertEntityTicking(tnt[0], tnt[1], items[0], items[1]))
                .thenExecute(fx.step(() -> s[0] = Samples.start(fx, 10, tnt[0], tnt[1], items[0], items[1])))
                .thenWaitUntil(() -> Samples.assertDone(helper, s[0]))
                .thenExecute(fx.step(() -> {
                    s[0].assertElapsed(helper, 10);
                    helper.assertValueEqual(s[0].firstFuse - s[0].lastFuse, 40, "fuse burnt inside in 10 ticks at 4x");
                    helper.assertValueEqual(s[0].firstFuseOut - s[0].lastFuseOut, 10, "fuse burnt outside in 10 ticks");
                    helper.assertValueEqual(s[0].lastAge - s[0].firstAge, 40, "item age inside after 10 ticks at 4x");
                    helper.assertValueEqual(s[0].lastAgeOut - s[0].firstAgeOut, 10, "item age outside after 10 ticks");
                    helper.assertFalse(tnt[0].isRemoved(), "the inside TNT has not exploded yet");
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    /**
     * After the entity leaves the field, or the field is turned off, it is back to exactly one step per tick. At 1/2x,
     * B leaves with a non-zero phase; the phase must be gone after the exit, so on re-entry B starts from phase 0 (no
     * step in its first tick back, one in its second) instead of resuming the old phase (one step at once).
     */
    @GameTest(template = "empty", batch = "localtime_step_exit", timeoutTicks = TIMEOUT)
    public static void leavingOrTurningOffRestoresOneStepPerTick(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        helper.assertValueEqual(fx.manager.activate(owner, HALF), ActivationResult.ACTIVATED, "activation");
        Entity[] e = new Entity[2];
        Samples[] s = new Samples[4];
        Vec3[] c = new Vec3[1];
        int[] phaseWhenLeaving = {-1};
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> {
                    c[0] = centre(fx);
                    e[0] = pig(fx, c[0].add(2, 3, 0));
                    e[1] = pig(fx, c[0].add(-2, 3, 0));
                }))
                .thenWaitUntil(() -> fx.assertEntityTicking(e))
                .thenExecute(fx.step(() -> s[0] = Samples.start(fx, 10, e)))
                .thenWaitUntil(() -> Samples.assertDone(helper, s[0]))
                .thenExecute(fx.step(() -> {
                    helper.assertValueEqual(s[0].total(0), 5, "A inside at 1/2x");
                    helper.assertValueEqual(s[0].total(1), 5, "B inside at 1/2x");
                    // At the end of the first tick that leaves B at a non-zero phase, B leaves the field.
                    TickProbe.everyLevelTick(fx.level(), true, () -> {
                        int phase = LevelStepper.phaseOf(fx.level(), e[1]);
                        if (phase == 0) {
                            return false;
                        }
                        phaseWhenLeaving[0] = phase;
                        Vec3 away = c[0].add(-(ServerConfig.radius() + 6), 3, 0);
                        e[1].moveTo(away.x, away.y, away.z);
                        return true;
                    });
                }))
                .thenWaitUntil(() -> helper.assertTrue(phaseWhenLeaving[0] > 0, "waiting for B to leave"))
                .thenExecute(fx.step(() -> s[1] = Samples.startNow(fx, 10, null, e)))
                .thenWaitUntil(() -> Samples.assertDone(helper, s[1]))
                .thenExecute(fx.step(() -> {
                    helper.assertTrue(TickProbe.takeError() == null, "probe task failed");
                    helper.assertValueEqual(phaseWhenLeaving[0], 2, "B's phase when it left (1/2x)");
                    helper.assertValueEqual(s[1].total(0), 5, "A still inside");
                    helper.assertValueEqual(s[1].total(1), 10, "B after leaving the field");
                    helper.assertValueEqual(LevelStepper.phaseOf(fx.level(), e[1]), 0, "B's phase after leaving");
                    Vec3 back = c[0].add(-2, 3, 0);
                    e[1].moveTo(back.x, back.y, back.z);
                    s[2] = Samples.startNow(fx, 2, null, e);
                }))
                .thenWaitUntil(() -> Samples.assertDone(helper, s[2]))
                .thenExecute(fx.step(() -> {
                    helper.assertValueEqual(s[2].delta(0, 1), 0, "B's steps in its first tick back (phase 0)");
                    helper.assertValueEqual(s[2].delta(1, 1), 1, "B's steps in its second tick back");
                    helper.assertTrue(fx.manager.deactivate(owner), "field was on");
                    s[3] = Samples.start(fx, 10, e);
                }))
                .thenWaitUntil(() -> Samples.assertDone(helper, s[3]))
                .thenExecute(fx.step(() -> {
                    helper.assertValueEqual(s[3].total(0), 10, "A after the field is turned off");
                    helper.assertValueEqual(s[3].total(1), 10, "B after the field is turned off");
                    for (int i = 0; i < 10; i++) {
                        helper.assertValueEqual(s[3].delta(i, 0), 1, "A's steps in tick " + i + " after turning off");
                    }
                    helper.assertFalse(LevelStepper.isActive(fx.level()), "no stepper state left without a field");
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    /** A vehicle and its non-player passenger step together, at the vehicle's rate, as vanilla steps them. */
    @GameTest(template = "empty", batch = "localtime_step_mounted", timeoutTicks = TIMEOUT)
    public static void mountedGroupStepsTogether(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        helper.assertValueEqual(fx.manager.activate(owner, FAST), ActivationResult.ACTIVATED, "activation");
        Entity[] e = new Entity[2];
        Samples[] s = new Samples[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> {
                    Vec3 c = centre(fx);
                    e[0] = pig(fx, c.add(3, 3, 0));
                    e[1] = pig(fx, c.add(3, 5, 0));
                    helper.assertTrue(e[1].startRiding(e[0], true), "passenger should mount");
                }))
                .thenWaitUntil(() -> fx.assertEntityTicking(e))
                .thenExecute(fx.step(() -> s[0] = Samples.start(fx, 10, e)))
                .thenWaitUntil(() -> Samples.assertDone(helper, s[0]))
                .thenExecute(fx.step(() -> {
                    helper.assertTrue(e[1].getVehicle() == e[0], "still mounted");
                    helper.assertValueEqual(s[0].total(0), 40, "vehicle steps");
                    helper.assertValueEqual(s[0].total(1), 40, "passenger steps");
                    helper.assertValueEqual(s[0].recorder.despawnChecks(e[0]), 40, "vehicle despawn checks");
                    helper.assertValueEqual(s[0].recorder.despawnChecks(e[1]), 40, "passenger despawn checks");
                    // NeoForge fires EntityTickEvent.Pre in Entity.rideTick too: once per step for each member.
                    helper.assertValueEqual(s[0].tickEvents(e[0]), 40, "vehicle tick events");
                    helper.assertValueEqual(s[0].tickEvents(e[1]), 40, "passenger tick events");
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    /** W1b excludes players: a root group with a player in it, as root or as a passenger at depth two, takes one step. */
    @GameTest(template = "empty", batch = "localtime_step_players", timeoutTicks = TIMEOUT)
    public static void groupsWithAPlayerTakeOneStep(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        ServerPlayer rider = fx.player(false);
        helper.assertValueEqual(fx.manager.activate(owner, FAST), ActivationResult.ACTIVATED, "activation");
        Entity[] e = new Entity[5];
        Samples[] s = new Samples[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> {
                    Vec3 c = centre(fx);
                    Pig bottom = pig(fx, c.add(3, 3, 0));
                    Pig middle = pig(fx, c.add(3, 5, 0));
                    helper.assertTrue(middle.startRiding(bottom, true), "middle pig should mount");
                    helper.assertTrue(rider.startRiding(middle, true), "player should mount");
                    Pig control = pig(fx, c.add(-3, 3, 0));
                    e[0] = owner;
                    e[1] = bottom;
                    e[2] = middle;
                    e[3] = rider;
                    e[4] = control;
                }))
                .thenWaitUntil(() -> fx.assertEntityTicking(e))
                .thenExecute(fx.step(() -> s[0] = Samples.start(fx, 10, e)))
                .thenWaitUntil(() -> Samples.assertDone(helper, s[0]))
                .thenExecute(fx.step(() -> {
                    helper.assertTrue(e[3].getRootVehicle() == e[1], "player still rides the group");
                    helper.assertValueEqual(s[0].total(0), 10, "the owner (a player root) inside a 4x field");
                    helper.assertValueEqual(s[0].total(1), 10, "root vehicle of a group with a player");
                    helper.assertValueEqual(s[0].total(2), 10, "middle of a group with a player");
                    helper.assertValueEqual(s[0].total(3), 10, "player passenger");
                    helper.assertValueEqual(s[0].total(4), 40, "control pig without a player");
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    /**
     * An entity that joins the level during an outer tick takes no extra steps in that tick: spawned inside a 4x field
     * after the snapshot but before the entity loop, it is ticked once (round one), then four times per tick.
     */
    @GameTest(template = "empty", batch = "localtime_step_newcomer", timeoutTicks = TIMEOUT)
    public static void newEntityWaitsUntilTheNextTick(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        helper.assertValueEqual(fx.manager.activate(owner, FAST), ActivationResult.ACTIVATED, "activation");
        Entity[] e = new Entity[2];
        int[] seen = {-1, -1, -1, -1};
        int[] calls = new int[1];
        Vec3[] spot = new Vec3[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> {
                    Vec3 c = centre(fx);
                    spot[0] = c.add(2, 3, 0);
                    e[1] = pig(fx, c.add(-2, 3, 0)); // an old entity, for comparison
                }))
                .thenWaitUntil(() -> {
                    fx.assertEntityTicking(e[1]);
                    fx.assertPositionsTicking(spot[0]);
                })
                .thenExecute(fx.step(() -> {
                    // At the start of the next level tick, after the snapshot and before the entity loop.
                    TickProbe.everyLevelTick(fx.level(), false, () -> {
                        e[0] = pig(fx, spot[0]);
                        seen[0] = e[1].tickCount;
                        return true;
                    });
                    TickProbe.everyLevelTick(fx.level(), true, () -> {
                        calls[0]++;
                        if (calls[0] == 1) {
                            seen[1] = e[0].tickCount;
                            seen[2] = e[1].tickCount;
                            return false;
                        }
                        seen[3] = e[0].tickCount;
                        return true;
                    });
                }))
                .thenWaitUntil(() -> helper.assertTrue(seen[3] >= 0, "waiting for two ticks"))
                .thenExecute(fx.step(() -> {
                    Throwable err = TickProbe.takeError();
                    helper.assertTrue(err == null, "probe task failed: " + err);
                    helper.assertValueEqual(seen[1], 1, "new entity's steps in the tick it joined");
                    helper.assertValueEqual(seen[2] - seen[0], 4, "old entity's steps in the same tick");
                    helper.assertValueEqual(seen[3] - seen[1], 4, "new entity's steps in the next tick");
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    /**
     * {@code /tick freeze}: a frozen entity neither steps nor accumulates phase. Ten frozen level ticks are run by a
     * {@code LevelTickEvent.Post} task (the GameTest ticker itself does not run while frozen), which then unfreezes.
     */
    @GameTest(template = "empty", batch = "localtime_step_freeze", timeoutTicks = TIMEOUT)
    public static void frozenEntityNeitherStepsNorAccumulatesPhase(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        helper.assertValueEqual(fx.manager.activate(owner, QUARTER), ActivationResult.ACTIVATED, "activation");
        Entity[] e = new Entity[1];
        int[] before = new int[2];
        int[] after = {-1, -1};
        int[] frozenTicks = new int[1];
        TickProbe.Recorder[] rec = new TickProbe.Recorder[1];
        Samples[] s = new Samples[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> e[0] = pig(fx, centre(fx).add(2, 3, 0))))
                // Wait for a tick that leaves the pig at a non-zero phase, so that accumulation would show.
                .thenWaitUntil(() -> {
                    fx.assertEntityTicking(e);
                    helper.assertTrue(LevelStepper.phaseOf(fx.level(), e[0]) != 0, "phase 0");
                })
                .thenExecute(fx.step(() -> {
                    before[0] = e[0].tickCount;
                    before[1] = LevelStepper.phaseOf(fx.level(), e[0]);
                    rec[0] = TickProbe.record(e[0]);
                    fx.freeze();
                    TickProbe.everyLevelTick(fx.level(), true, () -> {
                        frozenTicks[0]++;
                        if (frozenTicks[0] < 10) {
                            return false;
                        }
                        after[0] = e[0].tickCount;
                        after[1] = LevelStepper.phaseOf(fx.level(), e[0]);
                        rec[0].stop();
                        fx.unfreezeNow();
                        return true;
                    });
                }))
                .thenWaitUntil(() -> helper.assertTrue(after[0] >= 0, "waiting for the frozen ticks"))
                .thenExecute(fx.step(() -> {
                    helper.assertTrue(TickProbe.takeError() == null, "probe task failed");
                    helper.assertValueEqual(frozenTicks[0], 10, "frozen level ticks");
                    helper.assertValueEqual(after[0], before[0], "steps while frozen");
                    helper.assertValueEqual(after[1], before[1], "phase while frozen");
                    helper.assertValueEqual(rec[0].despawnChecks(e[0]), 0, "despawn checks while frozen");
                    s[0] = Samples.start(fx, 8, e);
                }))
                .thenWaitUntil(() -> Samples.assertDone(helper, s[0]))
                .thenExecute(fx.step(() -> helper.assertValueEqual(s[0].total(0), 2,
                        "steps in 8 ticks at 1/4x after unfreezing")))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    /**
     * Review 0012, point 1. The rate is assigned at the tick's snapshot (page 2: "A target keeps its assigned rate for
     * that tick. Crossing an edge changes its rate next tick"), whatever the entity order. During one 4x tick, A1's
     * round-one tick moves B1 (later in vanilla's order) just outside and C (outside, later in order) inside; A2's
     * round-one tick moves B2 (earlier in order, already stepped once) just outside. B1 and B2 must both take four steps
     * in that tick and one in the next; C one in that tick and four in the next.
     */
    @GameTest(template = "empty", batch = "localtime_step_snapshot", timeoutTicks = TIMEOUT)
    public static void rateIsAssignedAtTheSnapshotWhateverTheOrder(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        helper.assertValueEqual(fx.manager.activate(owner, FAST), ActivationResult.ACTIVATED, "activation");
        Entity[] e = new Entity[5]; // vanilla's order (order of joining): A1, B1, C, B2, A2
        int[] seen = {-1, -1, -1};
        Samples[] s = new Samples[1];
        Vec3[] c = new Vec3[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> {
                    c[0] = centre(fx);
                    double r = ServerConfig.radius();
                    e[0] = pig(fx, c[0].add(2, 3, 0)); // A1
                    e[1] = pig(fx, c[0].add(-2, 3, 0)); // B1: inside, after A1
                    e[2] = pig(fx, c[0].add(r + 3, 3, 3)); // C: outside, after A1
                    e[3] = pig(fx, c[0].add(0, 3, 2)); // B2: inside, before A2
                    e[4] = pig(fx, c[0].add(0, 3, -2)); // A2
                    FieldIndex index = fx.index();
                    helper.assertTrue(index.resolve(e[2].getX(), e[2].getY(), e[2].getZ()) == null, "C starts outside");
                }))
                .thenWaitUntil(() -> fx.assertEntityTicking(e))
                .thenExecute(fx.step(() -> s[0] = Samples.startNow(fx, 2, i -> {
                    if (i != 0) {
                        return;
                    }
                    // Armed between ticks: they fire in the window's first tick, after its snapshot.
                    double r = ServerConfig.radius();
                    int b1 = e[1].tickCount;
                    int cc = e[2].tickCount;
                    int b2 = e[3].tickCount;
                    TickProbe.everyEntityTick(e[0], false, () -> {
                        seen[0] = e[1].tickCount - b1;
                        seen[1] = e[2].tickCount - cc;
                        Vec3 out = c[0].add(-(r + 1), 3, 0);
                        e[1].moveTo(out.x, out.y, out.z);
                        Vec3 in = c[0].add(-3, 3, -3);
                        e[2].moveTo(in.x, in.y, in.z);
                        return true;
                    });
                    TickProbe.everyEntityTick(e[4], false, () -> {
                        seen[2] = e[3].tickCount - b2;
                        Vec3 out = c[0].add(0, 3, r + 1);
                        e[3].moveTo(out.x, out.y, out.z);
                        return true;
                    });
                }, e)))
                .thenWaitUntil(() -> Samples.assertDone(helper, s[0]))
                .thenExecute(fx.step(() -> {
                    helper.assertTrue(TickProbe.takeError() == null, "probe task failed");
                    FieldIndex index = fx.index();
                    helper.assertTrue(index.resolve(e[1].getX(), e[1].getY(), e[1].getZ()) == null, "B1 ends outside");
                    helper.assertTrue(index.resolve(e[3].getX(), e[3].getY(), e[3].getZ()) == null, "B2 ends outside");
                    helper.assertTrue(index.resolve(e[2].getX(), e[2].getY(), e[2].getZ()) != null, "C ends inside");
                    // The orders really are as named.
                    helper.assertValueEqual(seen[0], 0, "B1 had not stepped when A1 moved it (B1 after A1)");
                    helper.assertValueEqual(seen[1], 0, "C had not stepped when A1 moved it (C after A1)");
                    helper.assertValueEqual(seen[2], 1, "B2 had taken its round-one step when A2 moved it (B2 before A2)");
                    helper.assertValueEqual(s[0].delta(0, 0), 4, "A1 in the tick of the moves");
                    helper.assertValueEqual(s[0].delta(0, 4), 4, "A2 in the tick of the moves");
                    helper.assertValueEqual(s[0].delta(0, 1), 4, "B1 (after A1), inside at the snapshot");
                    helper.assertValueEqual(s[0].delta(0, 3), 4, "B2 (before A2), inside at the snapshot");
                    helper.assertValueEqual(s[0].delta(0, 2), 1, "C, outside at the snapshot");
                    helper.assertValueEqual(s[0].delta(1, 1), 1, "B1 in the next tick");
                    helper.assertValueEqual(s[0].delta(1, 3), 1, "B2 in the next tick");
                    helper.assertValueEqual(s[0].delta(1, 2), 4, "C in the next tick");
                    helper.assertValueEqual(s[0].delta(1, 0), 4, "A1 in the next tick");
                    helper.assertValueEqual(s[0].delta(1, 4), 4, "A2 in the next tick");
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    /**
     * Review 0012, point 2. A vehicle that picks up a passenger during its own tick in round 2 (as a boat does in
     * {@code Boat.tick}; here an {@code EntityTickEvent.Post} handler of the vehicle mounts it, which reaches the same
     * {@code tickPassenger} dispatch) never gives it a second step in that round or a step in a round it was not given.
     * (a) P, which already took its round-2 step as a root, is picked up by V: P takes four steps that tick, not five.
     * (b) N, which joined the level at the start of that tick, is picked up by V2: N takes exactly one step that tick,
     * and V2 keeps its four.
     */
    @GameTest(template = "empty", batch = "localtime_step_pickup", timeoutTicks = TIMEOUT)
    public static void vehiclePickingUpAPassengerNeverGivesItAnExtraStep(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        helper.assertValueEqual(fx.manager.activate(owner, FAST), ActivationResult.ACTIVATED, "activation");
        Entity[] e = new Entity[4]; // P, V, V2 (vanilla's order), then N, which joins during the window
        Vec3[] spot = new Vec3[1];
        int[] seen = {-1, -1};
        boolean[] mounted = new boolean[2];
        int[] newcomer = {-1, -1};
        Samples[] s = new Samples[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> {
                    Vec3 c = centre(fx);
                    e[0] = pig(fx, c.add(2, 3, 0)); // P
                    e[1] = pig(fx, c.add(-2, 3, 0)); // V
                    e[2] = pig(fx, c.add(0, 3, 3)); // V2
                    spot[0] = c.add(0, 3, -3); // N
                }))
                .thenWaitUntil(() -> {
                    fx.assertEntityTicking(e[0], e[1], e[2]);
                    fx.assertPositionsTicking(spot[0]);
                })
                .thenExecute(fx.step(() -> s[0] = Samples.startNow(fx, 2, i -> {
                    if (i == 0) {
                        int p0 = e[0].tickCount;
                        // Start of the window's first tick, after its snapshot: N joins inside the field.
                        TickProbe.everyLevelTick(fx.level(), false, () -> {
                            e[3] = pig(fx, spot[0]);
                            return true;
                        });
                        int[] vTicks = {0};
                        TickProbe.everyEntityTick(e[1], true, () -> {
                            if (++vTicks[0] < 2) {
                                return false;
                            }
                            seen[0] = e[0].tickCount - p0; // V's second tick of the window: round 2
                            mounted[0] = e[0].startRiding(e[1], true);
                            return true;
                        });
                        int[] v2Ticks = {0};
                        TickProbe.everyEntityTick(e[2], true, () -> {
                            if (++v2Ticks[0] < 2) {
                                return false;
                            }
                            seen[1] = e[3] == null ? -1 : e[3].tickCount;
                            mounted[1] = e[3] != null && e[3].startRiding(e[2], true);
                            return true;
                        });
                    } else if (e[3] != null) {
                        newcomer[i - 1] = e[3].tickCount;
                    }
                }, e[0], e[1], e[2])))
                .thenWaitUntil(() -> Samples.assertDone(helper, s[0]))
                .thenExecute(fx.step(() -> {
                    helper.assertTrue(TickProbe.takeError() == null, "probe task failed");
                    helper.assertTrue(mounted[0] && e[0].getVehicle() == e[1], "P was picked up by V");
                    helper.assertTrue(mounted[1] && e[3].getVehicle() == e[2], "N was picked up by V2");
                    helper.assertValueEqual(seen[0], 2, "P's steps before V picked it up in round 2");
                    helper.assertValueEqual(seen[1], 1, "N's steps before V2 picked it up in round 2");
                    // (a) P: rounds 1 and 2 as a root, rounds 3 and 4 as V's passenger; never twice in round 2.
                    helper.assertValueEqual(s[0].delta(0, 0), 4, "P in the tick it was picked up");
                    helper.assertValueEqual(s[0].delta(0, 1), 4, "V in that tick");
                    // (b) N: round one only, as an ordinary newcomer; V2 keeps its own steps.
                    helper.assertValueEqual(newcomer[0], 1, "N in the tick it joined");
                    helper.assertValueEqual(s[0].delta(0, 2), 4, "V2 in that tick");
                    helper.assertValueEqual(s[0].delta(1, 0), 4, "P (V's passenger) in the next tick");
                    helper.assertValueEqual(s[0].delta(1, 1), 4, "V in the next tick");
                    helper.assertValueEqual(newcomer[1] - newcomer[0], 4, "N (V2's passenger) in the next tick");
                    helper.assertValueEqual(s[0].delta(1, 2), 4, "V2 in the next tick");
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    /**
     * Review 0012, point 3. At 1/4x, E reaches a non-zero phase, is mounted on a non-player vehicle V, the group spends
     * one tick outside the field, comes back and E dismounts. E's old phase must be gone: on re-entry it needs the full
     * four ticks before its first step.
     */
    @GameTest(template = "empty", batch = "localtime_step_mounted_exit", timeoutTicks = TIMEOUT)
    public static void phaseIsClearedWhenAnEntityLeavesAsAPassenger(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        helper.assertValueEqual(fx.manager.activate(owner, QUARTER), ActivationResult.ACTIVATED, "activation");
        Entity[] e = new Entity[2]; // E, V
        Vec3[] c = new Vec3[1];
        int[] phaseBefore = {-1};
        int[] phaseOutside = {-1};
        int[] phaseBack = {-1};
        boolean[] ok = new boolean[3];
        Samples[] s = new Samples[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> {
                    c[0] = centre(fx);
                    e[0] = pig(fx, c[0].add(2, 3, 0));
                    e[1] = pig(fx, c[0].add(-2, 3, 0));
                }))
                .thenWaitUntil(() -> fx.assertEntityTicking(e))
                .thenExecute(fx.step(() -> TickProbe.everyLevelTick(fx.level(), true, () -> {
                    int phase = LevelStepper.phaseOf(fx.level(), e[0]);
                    if (phase == 0) {
                        return false;
                    }
                    // End of a tick that left E at a non-zero phase: mount E on V and take the group outside.
                    phaseBefore[0] = phase;
                    ok[0] = e[0].startRiding(e[1], true);
                    Vec3 away = c[0].add(-(ServerConfig.radius() + 6), 3, 0);
                    e[1].teleportTo(away.x, away.y, away.z);
                    TickProbe.everyLevelTick(fx.level(), true, () -> {
                        // End of the one tick outside: back inside, dismount.
                        phaseOutside[0] = LevelStepper.phaseOf(fx.level(), e[0]);
                        FieldIndex index = fx.index();
                        ok[1] = e[0].getVehicle() == e[1]
                                && index.resolve(e[1].getX(), e[1].getY(), e[1].getZ()) == null;
                        Vec3 back = c[0].add(-2, 3, 0);
                        e[1].teleportTo(back.x, back.y, back.z);
                        e[0].stopRiding();
                        Vec3 own = c[0].add(2, 3, 0);
                        e[0].moveTo(own.x, own.y, own.z);
                        ok[2] = !e[0].isPassenger()
                                && index.resolve(e[0].getX(), e[0].getY(), e[0].getZ()) != null;
                        phaseBack[0] = LevelStepper.phaseOf(fx.level(), e[0]);
                        s[0] = Samples.startNow(fx, 4, null, e[0]);
                        return true;
                    });
                    return true;
                })))
                .thenWaitUntil(() -> Samples.assertDone(helper, s[0]))
                .thenExecute(fx.step(() -> {
                    helper.assertTrue(TickProbe.takeError() == null, "probe task failed");
                    helper.assertTrue(phaseBefore[0] > 0, "E had a non-zero phase before mounting");
                    helper.assertTrue(ok[0], "E mounted V");
                    helper.assertTrue(ok[1], "the group was outside the field, E riding V");
                    helper.assertTrue(ok[2], "E dismounted inside the field");
                    helper.assertValueEqual(phaseOutside[0], 0, "E's phase after a tick outside as a passenger");
                    helper.assertValueEqual(phaseBack[0], 0, "E's phase when it re-entered");
                    for (int i = 0; i < 4; i++) {
                        helper.assertValueEqual(s[0].delta(i, 0), i == 3 ? 1 : 0,
                                "E's steps in tick " + (i + 1) + " after re-entering at 1/4x");
                    }
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    /**
     * Review 0012, point 4, the reviewer's case: a passenger in the tick list whose root is not in it. P (in the level,
     * entity-ticking, inside a 1/4x field) is mounted on R, a pig that covers the same spot but was never added to the
     * level, so it is in no tick list. Vanilla's loop visits P, which returns at the vehicle check, and never ticks R.
     * R's clock must not move.
     */
    @GameTest(template = "empty", batch = "localtime_step_absent_root", timeoutTicks = TIMEOUT)
    public static void passengerOfARootOutsideTheTickListAdvancesNoClock(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        helper.assertValueEqual(fx.manager.activate(owner, QUARTER), ActivationResult.ACTIVATED, "activation");
        Entity[] e = new Entity[2]; // P, R
        int[] phases = {-1, -1, -1, -1, -1, -1, -1, -1, -1};
        Samples[] s = new Samples[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> {
                    Vec3 c = centre(fx);
                    e[0] = pig(fx, c.add(2, 3, 0));
                    Pig root = EntityType.PIG.create(fx.level());
                    helper.assertTrue(root != null, "could not create a pig");
                    root.moveTo(c.x + 2, c.y + 3, c.z, 0.0F, 0.0F);
                    root.setNoAi(true);
                    root.setNoGravity(true);
                    e[1] = fx.track(root);
                    helper.assertTrue(e[0].startRiding(e[1], true), "P should mount R");
                    helper.assertTrue(fx.index().resolve(root.getX(), root.getY(), root.getZ()) != null,
                            "R is covered by the field");
                }))
                .thenWaitUntil(() -> fx.assertEntityTicking(e[0]))
                .thenExecute(fx.step(() -> s[0] = Samples.startNow(fx, 8,
                        i -> phases[i] = LevelStepper.phaseOf(fx.level(), e[1]), e)))
                .thenWaitUntil(() -> Samples.assertDone(helper, s[0]))
                .thenExecute(fx.step(() -> {
                    helper.assertTrue(TickProbe.takeError() == null, "probe task failed");
                    helper.assertTrue(e[0].getVehicle() == e[1], "P still rides R");
                    helper.assertFalse(fx.level().getEntity(e[1].getId()) == e[1], "R is not in the level");
                    helper.assertFalse(((StepLevel) fx.level()).localtime$isInTickList(e[1]), "R is in no tick list");
                    helper.assertTrue(((StepLevel) fx.level()).localtime$isInTickList(e[0]), "P is in the tick list");
                    for (int i = 0; i <= 8; i++) {
                        helper.assertValueEqual(phases[i], 0, "R's phase after tick " + i);
                    }
                    helper.assertValueEqual(s[0].total(0), 0, "P's steps (its vehicle never ticks)");
                    helper.assertValueEqual(s[0].total(1), 0, "R's steps");
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    /**
     * Review 0012, point 4. A root with a phase that leaves the tick list (moved into a loaded chunk that is not
     * entity-ticking: the neighbour of a force-loaded chunk far from every player) is not ticked and its clock stands
     * still; back inside the field it resumes from the phase it had.
     */
    @GameTest(template = "empty", batch = "localtime_step_untracked_root", timeoutTicks = 4 * TIMEOUT)
    public static void rootOutsideTheTickListKeepsItsPhase(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        helper.assertValueEqual(fx.manager.activate(owner, QUARTER), ActivationResult.ACTIVATED, "activation");
        Entity[] e = new Entity[1];
        Vec3[] c = new Vec3[1];
        Vec3[] far = new Vec3[2]; // in the forced chunk, in its non-entity-ticking neighbour
        int[] phase = {-1, -1};
        int[] away = {-1};
        boolean[] parked = new boolean[1];
        Samples[] s = new Samples[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> {
                    c[0] = centre(fx);
                    e[0] = pig(fx, c[0].add(2, 3, 0));
                    int cx = SectionPos.blockToSectionCoord(Mth.floor(c[0].x)) + 40;
                    int cz = SectionPos.blockToSectionCoord(Mth.floor(c[0].z));
                    far[0] = new Vec3(cx * 16 + 8, c[0].y + 3, cz * 16 + 8);
                    far[1] = new Vec3((cx + 1) * 16 + 8, c[0].y + 3, cz * 16 + 8);
                    fx.forceChunksAround(far[0], 0);
                    // Load both far chunks now (test set-up only): the server ticks faster than real time, so waiting
                    // for asynchronous generation could outlast the timeout.
                    fx.level().getChunk(cx, cz);
                    fx.level().getChunk(cx + 1, cz);
                }))
                .thenWaitUntil(() -> {
                    fx.assertEntityTicking(e);
                    fx.assertPositionsTicking(far[0]);
                    BlockPos n = BlockPos.containing(far[1]);
                    helper.assertTrue(fx.level().areEntitiesLoaded(ChunkPos.asLong(n)), "neighbour not loaded");
                    helper.assertFalse(fx.level().isPositionEntityTicking(n), "neighbour is entity-ticking");
                })
                .thenExecute(fx.step(() -> TickProbe.everyLevelTick(fx.level(), true, () -> {
                    int p = LevelStepper.phaseOf(fx.level(), e[0]);
                    if (p == 0) {
                        return false;
                    }
                    phase[0] = p;
                    int base = e[0].tickCount;
                    e[0].moveTo(far[1].x, far[1].y, far[1].z);
                    parked[0] = !((StepLevel) fx.level()).localtime$isInTickList(e[0])
                            && !fx.level().isPositionEntityTicking(e[0].blockPosition())
                            && fx.level().getEntity(e[0].getId()) == e[0];
                    int[] ticks = {0};
                    TickProbe.everyLevelTick(fx.level(), true, () -> {
                        if (++ticks[0] < 6) {
                            return false;
                        }
                        away[0] = e[0].tickCount - base;
                        phase[1] = LevelStepper.phaseOf(fx.level(), e[0]);
                        Vec3 back = c[0].add(2, 3, 0);
                        e[0].moveTo(back.x, back.y, back.z);
                        s[0] = Samples.startNow(fx, 4, null, e);
                        return true;
                    });
                    return true;
                })))
                .thenWaitUntil(() -> Samples.assertDone(helper, s[0]))
                .thenExecute(fx.step(() -> {
                    helper.assertTrue(TickProbe.takeError() == null, "probe task failed");
                    helper.assertTrue(parked[0], "the pig was parked outside entity-ticking range, still in the level");
                    helper.assertValueEqual(away[0], 0, "steps while outside the tick list");
                    helper.assertValueEqual(phase[1], phase[0], "phase after six ticks outside the tick list");
                    for (int k = 1; k <= 4; k++) {
                        helper.assertValueEqual(s[0].delta(k - 1, 0), phase[0] + k == 4 ? 1 : 0,
                                "steps in tick " + k + " back, resuming from phase " + phase[0]);
                    }
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    /**
     * Review 0012, point 4. A root assigned at the snapshot that becomes ineligible before its turn (a player mounts it
     * at the start of the tick) takes one ordinary vanilla step and its clock does not move; after the player
     * dismounts it resumes from the phase it had.
     */
    @GameTest(template = "empty", batch = "localtime_step_ineligible_root", timeoutTicks = TIMEOUT)
    public static void rootThatBecomesIneligibleAfterTheSnapshotKeepsItsPhase(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        ServerPlayer rider = fx.player(false);
        helper.assertValueEqual(fx.manager.activate(owner, QUARTER), ActivationResult.ACTIVATED, "activation");
        Entity[] e = new Entity[1];
        int[] phase = {-1, -1};
        int[] during = {-1};
        boolean[] mounted = new boolean[1];
        Samples[] s = new Samples[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> e[0] = pig(fx, centre(fx).add(3, 3, 0))))
                .thenWaitUntil(() -> fx.assertEntityTicking(e))
                .thenExecute(fx.step(() -> TickProbe.everyLevelTick(fx.level(), true, () -> {
                    int p = LevelStepper.phaseOf(fx.level(), e[0]);
                    if (p == 0) {
                        return false;
                    }
                    phase[0] = p;
                    int base = e[0].tickCount;
                    // Next tick, after its snapshot assigned the pig a rate: the player mounts.
                    TickProbe.everyLevelTick(fx.level(), false, () -> {
                        mounted[0] = rider.startRiding(e[0], true);
                        return true;
                    });
                    TickProbe.everyLevelTick(fx.level(), true, () -> {
                        during[0] = e[0].tickCount - base;
                        phase[1] = LevelStepper.phaseOf(fx.level(), e[0]);
                        rider.stopRiding();
                        s[0] = Samples.startNow(fx, 4, null, e);
                        return true;
                    });
                    return true;
                })))
                .thenWaitUntil(() -> Samples.assertDone(helper, s[0]))
                .thenExecute(fx.step(() -> {
                    helper.assertTrue(TickProbe.takeError() == null, "probe task failed");
                    helper.assertTrue(mounted[0], "the player mounted the pig");
                    helper.assertFalse(e[0].isVehicle(), "the player dismounted");
                    helper.assertValueEqual(during[0], 1, "one ordinary step in the tick a player rode it");
                    helper.assertValueEqual(phase[1], phase[0], "phase after that tick");
                    for (int k = 1; k <= 4; k++) {
                        helper.assertValueEqual(s[0].delta(k - 1, 0), phase[0] + k == 4 ? 1 : 0,
                                "steps in tick " + k + " after the player left, resuming from phase " + phase[0]);
                    }
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    // ---------------------------------------------------------------------------------------------------------------

    /**
     * The centre of the test's one field in this tick's index. Also force-loads the chunks around it (out to the
     * radius plus 10 blocks), so every test entity placed relative to it can become entity-ticking.
     */
    private static Vec3 centre(TestFixture fx) {
        FieldIndex index = fx.index();
        fx.helper.assertValueEqual(index.size(), 1, "fields in the index");
        Field f = index.fields().get(0);
        Vec3 c = new Vec3(f.x(), f.y(), f.z());
        fx.forceChunksAround(c, ServerConfig.radius() + 10);
        return c;
    }

    private static Pig pig(TestFixture fx, Vec3 at) {
        Pig pig = EntityType.PIG.create(fx.level());
        if (pig == null) {
            fx.helper.fail("could not create a pig");
            throw new IllegalStateException(); // unreachable: fail throws
        }
        pig.moveTo(at.x, at.y, at.z, 0.0F, 0.0F);
        pig.setNoAi(true);
        pig.setNoGravity(true);
        pig.setInvulnerable(true);
        pig.setPersistenceRequired();
        pig.setSilent(true);
        pig.setDeltaMovement(Vec3.ZERO);
        return fx.add(pig);
    }

    private static ItemEntity item(TestFixture fx, Vec3 at, Item item) {
        ItemEntity e = new ItemEntity(fx.level(), at.x, at.y, at.z, new ItemStack(item), 0.0, 0.0, 0.0);
        e.setNoGravity(true);
        e.setNeverPickUp();
        return fx.add(e);
    }

    private static PrimedTnt tnt(TestFixture fx, Vec3 at, int fuse) {
        PrimedTnt t = new PrimedTnt(EntityType.TNT, fx.level());
        t.moveTo(at.x, at.y, at.z);
        t.setFuse(fuse);
        t.setNoGravity(true);
        t.setDeltaMovement(Vec3.ZERO);
        return fx.add(t);
    }

    private static boolean sameOrder(List<Entity> a, List<Entity> b) {
        if (a.size() != b.size()) {
            return false;
        }
        for (int i = 0; i < a.size(); i++) {
            if (a.get(i) != b.get(i)) {
                return false;
            }
        }
        return true;
    }

    private static String names(List<Entity> order, Entity[] named) {
        StringBuilder sb = new StringBuilder();
        for (Entity x : order) {
            for (int i = 0; i < named.length; i++) {
                if (named[i] == x) {
                    sb.append((char) ('A' + i));
                }
            }
        }
        return sb.toString();
    }

    /**
     * {@code tickCount} of some entities at the end of {@code n + 1} consecutive level ticks (sample 0 is the
     * baseline), plus a {@link TickProbe.Recorder} covering exactly the {@code n} ticks in between. Also keeps the
     * fuse and age of the first TNT and item entities, for the timer test.
     */
    private static final class Samples {
        final Entity[] entities;
        final int ticks;
        final int[][] counts;
        int taken;
        long firstGameTime;
        long lastGameTime;
        TickProbe.Recorder recorder;
        int firstFuse;
        int lastFuse;
        int firstFuseOut;
        int lastFuseOut;
        int firstAge;
        int lastAge;
        int firstAgeOut;
        int lastAgeOut;

        IntConsumer after;

        private Samples(Entity[] entities, int ticks) {
            this.entities = entities.clone();
            this.ticks = ticks;
            this.counts = new int[ticks + 1][entities.length];
        }

        static Samples start(TestFixture fx, int ticks, Entity... entities) {
            Samples s = new Samples(entities, ticks);
            TickProbe.everyLevelTick(fx.level(), true, () -> s.take(fx));
            return s;
        }

        /**
         * Like {@link #start}, but takes the baseline (sample 0) now, between two level ticks, so the window's first tick
         * is the very next level tick. {@code after}, if not null, runs right after each sample {@code i} (0 to
         * {@code ticks}) with {@code i}: after sample 0 it runs now, so it can arm probes for the window's first tick.
         */
        static Samples startNow(TestFixture fx, int ticks, IntConsumer after, Entity... entities) {
            Samples s = new Samples(entities, ticks);
            s.after = after;
            s.take(fx);
            TickProbe.everyLevelTick(fx.level(), true, () -> s.take(fx));
            return s;
        }

        private boolean take(TestFixture fx) {
            int i = taken++;
            for (int k = 0; k < entities.length; k++) {
                counts[i][k] = entities[k].tickCount;
            }
            timers(i == 0);
            boolean done = false;
            if (i == 0) {
                firstGameTime = fx.level().getGameTime();
                recorder = TickProbe.record(entities);
            } else if (i == ticks) {
                lastGameTime = fx.level().getGameTime();
                recorder.stop();
                done = true;
            }
            if (after != null) {
                after.accept(i);
            }
            return done;
        }

        private void timers(boolean first) {
            int tntSeen = 0;
            int itemSeen = 0;
            for (Entity e : entities) {
                if (e instanceof PrimedTnt t) {
                    if (tntSeen == 0) {
                        if (first) {
                            firstFuse = t.getFuse();
                        }
                        lastFuse = t.getFuse();
                    } else if (tntSeen == 1) {
                        if (first) {
                            firstFuseOut = t.getFuse();
                        }
                        lastFuseOut = t.getFuse();
                    }
                    tntSeen++;
                } else if (e instanceof ItemEntity it) {
                    if (itemSeen == 0) {
                        if (first) {
                            firstAge = it.getAge();
                        }
                        lastAge = it.getAge();
                    } else if (itemSeen == 1) {
                        if (first) {
                            firstAgeOut = it.getAge();
                        }
                        lastAgeOut = it.getAge();
                    }
                    itemSeen++;
                }
            }
        }

        /** Fails (so a sequence wait retries) until {@code s} exists and has taken all its samples. */
        static void assertDone(GameTestHelper helper, Samples s) {
            helper.assertTrue(s != null && s.taken > s.ticks, "sampling not finished");
        }

        void assertElapsed(GameTestHelper helper, int expected) {
            helper.assertValueEqual((int) (lastGameTime - firstGameTime), expected, "level ticks in the window");
        }

        /** Steps of entity {@code k} over the whole window. */
        int total(int k) {
            return counts[ticks][k] - counts[0][k];
        }

        /** Steps of entity {@code k} in the {@code i}-th tick of the window (0-based). */
        int delta(int i, int k) {
            return counts[i + 1][k] - counts[i][k];
        }

        int tickEvents(Entity e) {
            int n = 0;
            for (TickProbe.Tick t : recorder.ticks) {
                if (t.entity() == e) {
                    n++;
                }
            }
            return n;
        }
    }
}
