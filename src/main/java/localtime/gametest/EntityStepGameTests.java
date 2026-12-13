package localtime.gametest;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.IntConsumer;
import localtime.LocalTime;
import localtime.clock.StepClock;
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
import net.minecraft.server.level.ServerLevel;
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
        fx.activate(owner, QUARTER);
        Entity[] e = new Entity[2];
        Samples[] s = new Samples[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> fx.fieldCentre(10)))
                .thenWaitUntil(fx::assertFootprintTicking)
                .thenExecute(fx.step(() -> {
                    Vec3 c = fx.fieldCentre(10);
                    e[0] = fx.stillPig(c.add(2, 3, 0));
                    e[1] = fx.stillPig(c.add(ServerConfig.radius() + 6, 3, 0));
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
        fx.activate(owner, FAST);
        Entity[] e = new Entity[2];
        Samples[] s = new Samples[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> fx.fieldCentre(10)))
                .thenWaitUntil(fx::assertFootprintTicking)
                .thenExecute(fx.step(() -> {
                    Vec3 c = fx.fieldCentre(10);
                    e[0] = fx.stillPig(c.add(2, 3, 0));
                    e[1] = fx.stillPig(c.add(ServerConfig.radius() + 6, 3, 0));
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
        fx.activate(owner, FAST);
        Entity[] e = new Entity[4];
        Samples[] s = new Samples[1];
        double eps = 0.05;
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> fx.fieldCentre(10)))
                .thenWaitUntil(fx::assertFootprintTicking)
                .thenExecute(fx.step(() -> {
                    Vec3 c = fx.fieldCentre(10);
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
        fx.activate(owner, FAST);
        Entity[] e = new Entity[3];
        Samples[] s = new Samples[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> fx.fieldCentre(10)))
                .thenWaitUntil(fx::assertFootprintTicking)
                .thenExecute(fx.step(() -> {
                    Vec3 c = fx.fieldCentre(10);
                    e[0] = fx.stillPig(c.add(2, 3, 0));
                    e[1] = fx.stillPig(c.add(-2, 3, 0));
                    e[2] = fx.stillPig(c.add(0, 3, 2));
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
        fx.activate(owner, FAST);
        PrimedTnt[] tnt = new PrimedTnt[2];
        ItemEntity[] items = new ItemEntity[2];
        Samples[] s = new Samples[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> fx.fieldCentre(10)))
                .thenWaitUntil(fx::assertFootprintTicking)
                .thenExecute(fx.step(() -> {
                    Vec3 c = fx.fieldCentre(10);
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
        fx.activate(owner, HALF);
        Entity[] e = new Entity[2];
        Samples[] s = new Samples[4];
        Vec3[] c = new Vec3[1];
        int[] phaseWhenLeaving = {-1};
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> fx.fieldCentre(10)))
                .thenWaitUntil(fx::assertFootprintTicking)
                .thenExecute(fx.step(() -> {
                    c[0] = fx.fieldCentre(10);
                    e[0] = fx.stillPig(c[0].add(2, 3, 0));
                    e[1] = fx.stillPig(c[0].add(-2, 3, 0));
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
        fx.activate(owner, FAST);
        Entity[] e = new Entity[2];
        Samples[] s = new Samples[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> fx.fieldCentre(10)))
                .thenWaitUntil(fx::assertFootprintTicking)
                .thenExecute(fx.step(() -> {
                    Vec3 c = fx.fieldCentre(10);
                    e[0] = fx.stillPig(c.add(3, 3, 0));
                    e[1] = fx.stillPig(c.add(3, 5, 0));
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

    /**
     * Unit W3c, rule R1 (this test asserted W1b's exclusion of every group with a player until W3c changed that rule):
     * a group whose only player rides at depth two (pig on pig, player on top) is a player group and takes the player's
     * steps, 4 per tick at 4x, every member included; the player's own counter also advances 4 per tick. The unmounted
     * owner and a control pig without a player are stepped as before.
     */
    @GameTest(template = "empty", batch = "localtime_step_players", timeoutTicks = TIMEOUT)
    public static void groupsWithAPlayerTakeOneStep(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        ServerPlayer rider = fx.player(false);
        fx.activate(owner, FAST);
        Entity[] e = new Entity[5];
        Samples[] s = new Samples[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> fx.fieldCentre(10)))
                .thenWaitUntil(fx::assertFootprintTicking)
                .thenExecute(fx.step(() -> {
                    Vec3 c = fx.fieldCentre(10);
                    Pig bottom = fx.stillPig(c.add(3, 3, 0));
                    Pig middle = fx.stillPig(c.add(3, 5, 0));
                    helper.assertTrue(middle.startRiding(bottom, true), "middle pig should mount");
                    helper.assertTrue(rider.startRiding(middle, true), "player should mount");
                    Pig control = fx.stillPig(c.add(-3, 3, 0));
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
                    // Unit W3d: the owner is itself a covered, eligible player at 4x. Its living steps 1 to 3 and level
                    // items 2 to 4 now run in the level's extra rounds, so its counter reads S + 4 at the end of each
                    // level tick even though this mock player's connection path is not driven (before W3d it was
                    // S + 1, the connection path doing the rest). The player-group rule is checked below.
                    helper.assertValueEqual(s[0].total(0), 40, "the owner (a covered player) inside a 4x field");
                    // W3c: the riding player's counter is S + 1 after its rideTick in round one and S + r after its
                    // level-path item L_r at its passenger place in round r, so S + 4 at the end of the level tick.
                    helper.assertValueEqual(s[0].total(1), 40, "root vehicle of a player group");
                    helper.assertValueEqual(s[0].total(2), 40, "middle of a player group");
                    helper.assertValueEqual(s[0].total(3), 40, "the player of a player group");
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
        fx.activate(owner, FAST);
        Entity[] e = new Entity[2];
        int[] seen = {-1, -1, -1, -1};
        int[] calls = new int[1];
        Vec3[] spot = new Vec3[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> fx.fieldCentre(10)))
                .thenWaitUntil(fx::assertFootprintTicking)
                .thenExecute(fx.step(() -> {
                    Vec3 c = fx.fieldCentre(10);
                    spot[0] = c.add(2, 3, 0);
                    e[1] = fx.stillPig(c.add(-2, 3, 0)); // an old entity, for comparison
                }))
                .thenWaitUntil(() -> {
                    fx.assertEntityTicking(e[1]);
                    fx.assertPositionsTicking(spot[0]);
                })
                .thenExecute(fx.step(() -> {
                    // At the start of the next level tick, after the snapshot and before the entity loop.
                    TickProbe.everyLevelTick(fx.level(), false, () -> {
                        e[0] = fx.stillPig(spot[0]);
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
        fx.activate(owner, QUARTER);
        Entity[] e = new Entity[1];
        int[] before = new int[2];
        int[] after = {-1, -1};
        int[] frozenTicks = new int[1];
        TickProbe.Recorder[] rec = new TickProbe.Recorder[1];
        Samples[] s = new Samples[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> fx.fieldCentre(10)))
                .thenWaitUntil(fx::assertFootprintTicking)
                .thenExecute(fx.step(() -> e[0] = fx.stillPig(fx.fieldCentre(10).add(2, 3, 0))))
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
        fx.activate(owner, FAST);
        Entity[] e = new Entity[5]; // vanilla's order (order of joining): A1, B1, C, B2, A2
        int[] seen = {-1, -1, -1};
        Samples[] s = new Samples[1];
        Vec3[] c = new Vec3[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> fx.fieldCentre(10)))
                .thenWaitUntil(fx::assertFootprintTicking)
                .thenExecute(fx.step(() -> {
                    c[0] = fx.fieldCentre(10);
                    double r = ServerConfig.radius();
                    e[0] = fx.stillPig(c[0].add(2, 3, 0)); // A1
                    e[1] = fx.stillPig(c[0].add(-2, 3, 0)); // B1: inside, after A1
                    e[2] = fx.stillPig(c[0].add(r + 3, 3, 3)); // C: outside, after A1
                    e[3] = fx.stillPig(c[0].add(0, 3, 2)); // B2: inside, before A2
                    e[4] = fx.stillPig(c[0].add(0, 3, -2)); // A2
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
        fx.activate(owner, FAST);
        Entity[] e = new Entity[4]; // P, V, V2 (vanilla's order), then N, which joins during the window
        Vec3[] spot = new Vec3[1];
        int[] seen = {-1, -1};
        boolean[] mounted = new boolean[2];
        int[] newcomer = {-1, -1};
        Samples[] s = new Samples[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> fx.fieldCentre(10)))
                .thenWaitUntil(fx::assertFootprintTicking)
                .thenExecute(fx.step(() -> {
                    Vec3 c = fx.fieldCentre(10);
                    e[0] = fx.stillPig(c.add(2, 3, 0)); // P
                    e[1] = fx.stillPig(c.add(-2, 3, 0)); // V
                    e[2] = fx.stillPig(c.add(0, 3, 3)); // V2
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
                            e[3] = fx.stillPig(spot[0]);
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
        fx.activate(owner, QUARTER);
        Entity[] e = new Entity[2]; // E, V
        Vec3[] c = new Vec3[1];
        int[] phaseBefore = {-1};
        int[] phaseOutside = {-1};
        int[] phaseBack = {-1};
        boolean[] ok = new boolean[3];
        Samples[] s = new Samples[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> fx.fieldCentre(10)))
                .thenWaitUntil(fx::assertFootprintTicking)
                .thenExecute(fx.step(() -> {
                    c[0] = fx.fieldCentre(10);
                    e[0] = fx.stillPig(c[0].add(2, 3, 0));
                    e[1] = fx.stillPig(c[0].add(-2, 3, 0));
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
        fx.activate(owner, QUARTER);
        Entity[] e = new Entity[2]; // P, R
        int[] phases = {-1, -1, -1, -1, -1, -1, -1, -1, -1};
        Samples[] s = new Samples[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> fx.fieldCentre(10)))
                .thenWaitUntil(fx::assertFootprintTicking)
                .thenExecute(fx.step(() -> {
                    Vec3 c = fx.fieldCentre(10);
                    e[0] = fx.stillPig(c.add(2, 3, 0));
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
     * Review 0014, point 3 (replaces the round-2 test {@code rootOutsideTheTickListKeepsItsPhase}, which asserted that
     * such a root keeps its phase). A root with a phase is parked in a loaded chunk that is not entity-ticking (the
     * neighbour of a force-loaded chunk 41 chunks away) and outside every field. It is not ticked, and since it has
     * left every field its phase is dropped at the first snapshot there; back inside it starts from phase 0 (steps 0,
     * 0, 0, 1 at 1/4x) instead of spending its pre-exit credit.
     */
    @GameTest(template = "empty", batch = "localtime_step_untracked_root", timeoutTicks = 4 * TIMEOUT)
    public static void parkedRootThatLeftEveryFieldLosesItsPhase(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        fx.activate(owner, QUARTER);
        Entity[] e = new Entity[1];
        Vec3[] c = new Vec3[1];
        Vec3[] far = new Vec3[2]; // in the forced chunk, in its non-entity-ticking neighbour
        int[] phase = {-1, -1, -1};
        int[] away = {-1};
        boolean[] parked = new boolean[2];
        Samples[] s = new Samples[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> fx.fieldCentre(10)))
                .thenWaitUntil(fx::assertFootprintTicking)
                .thenExecute(fx.step(() -> {
                    c[0] = fx.fieldCentre(10);
                    e[0] = fx.stillPig(c[0].add(2, 3, 0));
                    loadFarChunks(fx, c[0], far);
                }))
                .thenWaitUntil(() -> assertFarChunksReady(fx, far))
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
                        ++ticks[0];
                        if (ticks[0] == 1) {
                            // End of the first tick parked: that tick's snapshot saw it outside every field.
                            parked[1] = fx.index().resolve(e[0].getX(), e[0].getY(), e[0].getZ()) == null;
                            phase[1] = LevelStepper.phaseOf(fx.level(), e[0]);
                        }
                        if (ticks[0] < 6) {
                            return false;
                        }
                        away[0] = e[0].tickCount - base;
                        phase[2] = LevelStepper.phaseOf(fx.level(), e[0]);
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
                    helper.assertTrue(phase[0] > 0, "the pig had a non-zero phase when it was parked");
                    helper.assertTrue(parked[0], "the pig was parked outside entity-ticking range, still in the level");
                    helper.assertTrue(parked[1], "the parked pig is outside every field (a resolve miss)");
                    helper.assertValueEqual(away[0], 0, "steps while outside the tick list");
                    helper.assertValueEqual(phase[1], 0, "phase after the first snapshot outside every field");
                    helper.assertValueEqual(phase[2], 0, "phase after six ticks parked outside every field");
                    for (int k = 1; k <= 4; k++) {
                        helper.assertValueEqual(s[0].delta(k - 1, 0), k == 4 ? 1 : 0,
                                "steps in tick " + k + " back, starting from phase 0");
                    }
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    /**
     * Review 0014, point 3, the continued-coverage case. A root with a phase is parked in a loaded chunk that is not
     * entity-ticking and that a field still covers: the owner is moved next to it ({@code moveTo} moves the field, which
     * follows the owner's feet, but not the owner's chunk tickets). It is not ticked, keeps its phase without accruing,
     * and when both come back it resumes from that phase.
     */
    @GameTest(template = "empty", batch = "localtime_step_covered_parked_root", timeoutTicks = 4 * TIMEOUT)
    public static void parkedRootStillCoveredKeepsItsPhase(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        fx.activate(owner, QUARTER);
        Entity[] e = new Entity[1];
        Vec3[] c = new Vec3[1];
        Vec3[] home = new Vec3[1];
        Vec3[] far = new Vec3[2];
        int[] phase = {-1, -1};
        int[] away = {-1};
        boolean[] parked = new boolean[2];
        Samples[] s = new Samples[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> fx.fieldCentre(10)))
                .thenWaitUntil(fx::assertFootprintTicking)
                .thenExecute(fx.step(() -> {
                    c[0] = fx.fieldCentre(10);
                    home[0] = owner.position();
                    e[0] = fx.stillPig(c[0].add(2, 3, 0));
                    loadFarChunks(fx, c[0], far);
                }))
                .thenWaitUntil(() -> assertFarChunksReady(fx, far))
                .thenExecute(fx.step(() -> TickProbe.everyLevelTick(fx.level(), true, () -> {
                    int p = LevelStepper.phaseOf(fx.level(), e[0]);
                    if (p == 0) {
                        return false;
                    }
                    phase[0] = p;
                    int base = e[0].tickCount;
                    e[0].moveTo(far[1].x, far[1].y, far[1].z);
                    owner.moveTo(far[1].x + 2, far[1].y - 3, far[1].z);
                    int[] ticks = {0};
                    boolean[] covered = {true};
                    TickProbe.everyLevelTick(fx.level(), true, () -> {
                        ++ticks[0];
                        // Every tick parked: this tick's snapshot index covers the pig, which is not in the tick list.
                        covered[0] &= fx.index().resolve(e[0].getX(), e[0].getY(), e[0].getZ()) != null
                                && !((StepLevel) fx.level()).localtime$isInTickList(e[0])
                                && !fx.level().isPositionEntityTicking(e[0].blockPosition())
                                && fx.level().getEntity(e[0].getId()) == e[0];
                        if (ticks[0] < 6) {
                            return false;
                        }
                        parked[0] = covered[0];
                        away[0] = e[0].tickCount - base;
                        phase[1] = LevelStepper.phaseOf(fx.level(), e[0]);
                        Vec3 back = c[0].add(2, 3, 0);
                        e[0].moveTo(back.x, back.y, back.z);
                        owner.moveTo(home[0].x, home[0].y, home[0].z);
                        s[0] = Samples.startNow(fx, 4, null, e);
                        return true;
                    });
                    return true;
                })))
                .thenWaitUntil(() -> Samples.assertDone(helper, s[0]))
                .thenExecute(fx.step(() -> {
                    helper.assertTrue(TickProbe.takeError() == null, "probe task failed");
                    helper.assertTrue(parked[0],
                            "the pig was parked covered by the field, outside the tick list, still in the level");
                    helper.assertTrue(fx.index().resolve(e[0].getX(), e[0].getY(), e[0].getZ()) != null,
                            "the pig is back inside the field");
                    helper.assertValueEqual(away[0], 0, "steps while parked");
                    helper.assertValueEqual(phase[1], phase[0], "phase after six ticks parked inside the field");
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
        fx.activate(owner, QUARTER);
        Entity[] e = new Entity[1];
        int[] phase = {-1, -1};
        int[] during = {-1};
        boolean[] mounted = new boolean[1];
        Samples[] s = new Samples[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> fx.fieldCentre(10)))
                .thenWaitUntil(fx::assertFootprintTicking)
                .thenExecute(fx.step(() -> e[0] = fx.stillPig(fx.fieldCentre(10).add(3, 3, 0))))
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

    /**
     * Review 0014, point 1. An allowance belongs to the snapshot group: an entity that earned 0 steps keeps that zero
     * when a vehicle with a larger allowance picks it up later in the same tick. 1/4x field; each vehicle V is at phase
     * 3 (allowance 1), each P at phase 0 (allowance 0). (a) Order P1, A, V1: A (an ordinary entity outside the field)
     * mounts P1 onto V1 in its round-one tick, after P1's visit and before V1's. (b) Order V2, P2: V2 mounts P2 in its
     * own round-one {@code EntityTickEvent.Post}, before P2's visit, so P2 is dispatched as a passenger before its own
     * plan was resolved. Both P take 0 steps in that tick.
     */
    @GameTest(template = "empty", batch = "localtime_step_committed_zero", timeoutTicks = TIMEOUT)
    public static void committedZeroIsKeptWhenAVehicleLaterPicksItUp(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        fx.activate(owner, QUARTER);
        Entity[] e = new Entity[5]; // vanilla's order (order of joining): P1, A, V1, V2, P2
        Vec3[] c = new Vec3[1];
        int[] stage = {0};
        int[] phases = {-1, -1, -1, -1};
        int[] seen = {-1, -1, -1};
        boolean[] mounted = new boolean[2];
        int[][] order = new int[1][];
        Samples[] s = new Samples[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> fx.fieldCentre(10)))
                .thenWaitUntil(fx::assertFootprintTicking)
                .thenExecute(fx.step(() -> {
                    c[0] = fx.fieldCentre(10);
                    double r = ServerConfig.radius();
                    e[0] = fx.stillPig(c[0].add(2, 3, 0)); // P1
                    e[1] = fx.stillPig(c[0].add(r + 4, 3, 0)); // A, outside the field: one vanilla step every tick
                    e[2] = fx.stillPig(c[0].add(-2, 3, 0)); // V1
                    e[3] = fx.stillPig(c[0].add(0, 3, 2)); // V2
                    e[4] = fx.stillPig(c[0].add(0, 3, -2)); // P2
                }))
                .thenWaitUntil(() -> fx.assertEntityTicking(e))
                .thenExecute(fx.step(() -> TickProbe.everyLevelTick(fx.level(), true, () -> {
                    double r = ServerConfig.radius();
                    if (stage[0] == 0) {
                        if (LevelStepper.phaseOf(fx.level(), e[0]) != 0) {
                            return false;
                        }
                        // Both V spend one tick outside the field, so their clocks lag the P's by one quarter.
                        Vec3 out1 = c[0].add(-(r + 4), 3, 2);
                        Vec3 out2 = c[0].add(-(r + 4), 3, -2);
                        e[2].moveTo(out1.x, out1.y, out1.z);
                        e[3].moveTo(out2.x, out2.y, out2.z);
                        stage[0] = 1;
                        return false;
                    }
                    if (stage[0] == 1) {
                        Vec3 in1 = c[0].add(-2, 3, 0);
                        Vec3 in2 = c[0].add(0, 3, 2);
                        e[2].moveTo(in1.x, in1.y, in1.z);
                        e[3].moveTo(in2.x, in2.y, in2.z);
                        stage[0] = 2;
                        return false;
                    }
                    ServerLevel level = fx.level();
                    phases[0] = LevelStepper.phaseOf(level, e[0]);
                    phases[1] = LevelStepper.phaseOf(level, e[2]);
                    phases[2] = LevelStepper.phaseOf(level, e[3]);
                    phases[3] = LevelStepper.phaseOf(level, e[4]);
                    if (phases[0] != 0 || phases[1] != 3 || phases[2] != 3 || phases[3] != 0) {
                        return false;
                    }
                    order[0] = tickListOrder(fx, e);
                    int p1 = e[0].tickCount;
                    int v1 = e[2].tickCount;
                    int p2 = e[4].tickCount;
                    TickProbe.everyEntityTick(e[1], true, () -> {
                        seen[0] = e[0].tickCount - p1;
                        seen[1] = e[2].tickCount - v1; // 0: V1 has not been visited yet
                        mounted[0] = e[0].startRiding(e[2], true);
                        return true;
                    });
                    TickProbe.everyEntityTick(e[3], true, () -> {
                        seen[2] = e[4].tickCount - p2;
                        mounted[1] = e[4].startRiding(e[3], true);
                        return true;
                    });
                    s[0] = Samples.startNow(fx, 1, null, e);
                    return true;
                })))
                .thenWaitUntil(() -> Samples.assertDone(helper, s[0]))
                .thenExecute(fx.step(() -> {
                    helper.assertTrue(TickProbe.takeError() == null, "probe task failed");
                    int[] o = order[0];
                    helper.assertTrue(o[0] < o[1] && o[1] < o[2], "tick-list order P1, A, V1: " + orderString(o));
                    helper.assertTrue(o[3] < o[4], "tick-list order V2, P2: " + orderString(o));
                    helper.assertTrue(mounted[0] && e[0].getVehicle() == e[2], "A mounted P1 onto V1");
                    helper.assertTrue(mounted[1] && e[4].getVehicle() == e[3], "V2 mounted P2");
                    helper.assertValueEqual(seen[1], 0, "V1 had not stepped when A mounted P1 (V1 after A)");
                    helper.assertValueEqual(seen[0], 0, "P1's steps when A mounted it");
                    helper.assertValueEqual(seen[2], 0, "P2's steps when V2 mounted it");
                    helper.assertValueEqual(s[0].delta(0, 1), 1, "A (ordinary) in that tick");
                    helper.assertValueEqual(s[0].delta(0, 2), 1, "V1 (phase 3 at 1/4x) in that tick");
                    helper.assertValueEqual(s[0].delta(0, 3), 1, "V2 (phase 3 at 1/4x) in that tick");
                    helper.assertValueEqual(s[0].delta(0, 0), 0, "P1 (phase 0 at 1/4x) picked up by V1 after its visit");
                    helper.assertValueEqual(s[0].delta(0, 4), 0, "P2 (phase 0 at 1/4x) picked up by V2 before its visit");
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    /**
     * Review 0014, point 2. A passenger visited before its vehicle does not commit the vehicle's clock. 1/4x field,
     * each vehicle at phase 1 (allowance 0). Order P1, A1, V1, P2, A2, V2, each P riding its V; the A are ordinary
     * entities outside the field. (a) A1's tick puts a player in V1's free seat: V1's group (V1, P1, the player) is
     * ordinary from then on, so V1's plan is never committed, its phase is unchanged and it takes exactly one ordinary
     * step. (b) A2's tick moves V2 into a loaded chunk that is not entity-ticking (out of the tick list and of
     * entity-ticking range): V2's phase is unchanged and it takes no step.
     */
    @GameTest(template = "empty", batch = "localtime_step_passenger_first", timeoutTicks = 4 * TIMEOUT)
    public static void passengerVisitedFirstDoesNotCommitItsVehicle(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        ServerPlayer rider = fx.player(false);
        fx.activate(owner, QUARTER);
        Entity[] e = new Entity[6]; // vanilla's order: P1, A1, V1, P2, A2, V2
        Vec3[] c = new Vec3[1];
        Vec3[] far = new Vec3[2];
        int[] before = {-1, -1};
        int[] after = {-1, -1};
        int[] seen = {-1, -1};
        boolean[] done = new boolean[3];
        int[][] order = new int[1][];
        Samples[] s = new Samples[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> fx.fieldCentre(10)))
                .thenWaitUntil(fx::assertFootprintTicking)
                .thenExecute(fx.step(() -> {
                    c[0] = fx.fieldCentre(10);
                    double r = ServerConfig.radius();
                    e[0] = fx.stillPig(c[0].add(2, 5, 0)); // P1
                    e[1] = fx.stillPig(c[0].add(r + 4, 3, 0)); // A1
                    e[2] = fx.stillPig(c[0].add(2, 3, 0)); // V1
                    e[3] = fx.stillPig(c[0].add(-2, 5, 0)); // P2
                    e[4] = fx.stillPig(c[0].add(r + 4, 3, 3)); // A2
                    e[5] = fx.stillPig(c[0].add(-2, 3, 0)); // V2
                    helper.assertTrue(e[0].startRiding(e[2], true), "P1 should mount V1");
                    helper.assertTrue(e[3].startRiding(e[5], true), "P2 should mount V2");
                    loadFarChunks(fx, c[0], far);
                }))
                .thenWaitUntil(() -> {
                    fx.assertEntityTicking(e);
                    assertFarChunksReady(fx, far);
                })
                .thenExecute(fx.step(() -> TickProbe.everyLevelTick(fx.level(), true, () -> {
                    int p1 = LevelStepper.phaseOf(fx.level(), e[2]);
                    int p2 = LevelStepper.phaseOf(fx.level(), e[5]);
                    if (p1 != 1 || p2 != 1) {
                        return false;
                    }
                    before[0] = p1;
                    before[1] = p2;
                    order[0] = tickListOrder(fx, e);
                    int v1 = e[2].tickCount;
                    int v2 = e[5].tickCount;
                    TickProbe.everyEntityTick(e[1], true, () -> {
                        seen[0] = e[2].tickCount - v1; // 0: V1 not visited yet
                        done[0] = rider.startRiding(e[2], true);
                        return true;
                    });
                    TickProbe.everyEntityTick(e[4], true, () -> {
                        seen[1] = e[5].tickCount - v2;
                        e[5].moveTo(far[1].x, far[1].y, far[1].z);
                        done[1] = !((StepLevel) fx.level()).localtime$isInTickList(e[5])
                                && !fx.level().isPositionEntityTicking(e[5].blockPosition());
                        return true;
                    });
                    s[0] = Samples.startNow(fx, 1, i -> {
                        if (i == 1) {
                            // End of the tick, before the next snapshot (which drops V2's phase: it left the field).
                            after[0] = LevelStepper.phaseOf(fx.level(), e[2]);
                            after[1] = LevelStepper.phaseOf(fx.level(), e[5]);
                            done[2] = e[0].getVehicle() == e[2] && e[3].getVehicle() == e[5];
                            rider.stopRiding();
                        }
                    }, e);
                    return true;
                })))
                .thenWaitUntil(() -> Samples.assertDone(helper, s[0]))
                .thenExecute(fx.step(() -> {
                    helper.assertTrue(TickProbe.takeError() == null, "probe task failed");
                    int[] o = order[0];
                    helper.assertTrue(o[0] < o[1] && o[1] < o[2] && o[2] < o[3] && o[3] < o[4] && o[4] < o[5],
                            "tick-list order P1, A1, V1, P2, A2, V2: " + orderString(o));
                    helper.assertTrue(done[0], "the player mounted V1");
                    helper.assertTrue(done[1], "V2 was moved out of the tick list and of entity-ticking range");
                    helper.assertTrue(done[2], "both P still ride their V");
                    helper.assertValueEqual(seen[0], 0, "V1's steps before A1's tick");
                    helper.assertValueEqual(seen[1], 0, "V2's steps before A2's tick");
                    // (a)
                    helper.assertValueEqual(after[0], before[0], "V1's phase after a player boarded it mid-tick");
                    helper.assertValueEqual(s[0].delta(0, 2), 1, "V1: one ordinary step");
                    helper.assertValueEqual(s[0].delta(0, 0), 1, "P1: one ordinary step as V1's passenger");
                    // (b)
                    helper.assertValueEqual(after[1], before[1], "V2's phase after it left entity-ticking range");
                    helper.assertValueEqual(s[0].delta(0, 5), 0, "V2: no step (vanilla does not tick it)");
                    helper.assertValueEqual(s[0].delta(0, 3), 0, "P2: no step (its vehicle is not ticked)");
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    /**
     * Review 0014, point 4. Order V, A, P at 4x. In round 2, V picks up P in its own tick ({@code EntityTickEvent.Post})
     * and P takes its round-2 step as V's passenger; then A's round-2 tick dismounts P, before P's own slot. P is a root
     * again: it takes no second step in round 2, and its own slot still gives it rounds 3 and 4. P takes exactly four
     * steps in that tick, one of them in round 2.
     */
    @GameTest(template = "empty", batch = "localtime_step_rider_then_root", timeoutTicks = TIMEOUT)
    public static void riderDismountedBeforeItsSlotStillTakesItsLaterRounds(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        fx.activate(owner, FAST);
        Entity[] e = new Entity[3]; // vanilla's order: V, A, P
        Vec3[] spot = new Vec3[1];
        int[] p = {-1, -1, -1};
        boolean[] ok = new boolean[2];
        int[][] order = new int[1][];
        Samples[] s = new Samples[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> fx.fieldCentre(10)))
                .thenWaitUntil(fx::assertFootprintTicking)
                .thenExecute(fx.step(() -> {
                    Vec3 c = fx.fieldCentre(10);
                    e[0] = fx.stillPig(c.add(-2, 3, 0)); // V
                    e[1] = fx.stillPig(c.add(0, 3, 2)); // A
                    spot[0] = c.add(2, 3, 0);
                    e[2] = fx.stillPig(spot[0]); // P
                }))
                .thenWaitUntil(() -> fx.assertEntityTicking(e))
                .thenExecute(fx.step(() -> {
                    order[0] = tickListOrder(fx, e);
                    s[0] = Samples.startNow(fx, 1, i -> {
                        if (i != 0) {
                            return;
                        }
                        int base = e[2].tickCount;
                        int[] vTicks = {0};
                        TickProbe.everyEntityTick(e[0], true, () -> {
                            ++vTicks[0];
                            if (vTicks[0] == 2) { // V's round-2 tick
                                p[0] = e[2].tickCount - base;
                                ok[0] = e[2].startRiding(e[0], true);
                                return false;
                            }
                            if (vTicks[0] == 3) { // V's round-3 tick, before P's round-3 slot
                                p[2] = e[2].tickCount - base;
                                return true;
                            }
                            return false;
                        });
                        int[] aTicks = {0};
                        TickProbe.everyEntityTick(e[1], true, () -> {
                            if (++aTicks[0] < 2) {
                                return false;
                            }
                            p[1] = e[2].tickCount - base; // A's round-2 tick
                            e[2].stopRiding();
                            e[2].moveTo(spot[0].x, spot[0].y, spot[0].z);
                            ok[1] = !e[2].isPassenger();
                            return true;
                        });
                    }, e);
                }))
                .thenWaitUntil(() -> Samples.assertDone(helper, s[0]))
                .thenExecute(fx.step(() -> {
                    helper.assertTrue(TickProbe.takeError() == null, "probe task failed");
                    int[] o = order[0];
                    helper.assertTrue(o[0] < o[1] && o[1] < o[2], "tick-list order V, A, P: " + orderString(o));
                    helper.assertTrue(ok[0], "V picked up P in round 2");
                    helper.assertTrue(ok[1], "A dismounted P in round 2");
                    helper.assertValueEqual(p[0], 1, "P's steps when V picked it up (round 1 only)");
                    helper.assertValueEqual(p[1], 2, "P's steps when A dismounted it (its round-2 step as a rider)");
                    helper.assertValueEqual(p[2], 2, "P's steps at V's round-3 tick (no second step in round 2)");
                    helper.assertValueEqual(s[0].delta(0, 2), 4, "P in that tick");
                    helper.assertValueEqual(s[0].delta(0, 0), 4, "V in that tick");
                    helper.assertValueEqual(s[0].delta(0, 1), 4, "A in that tick");
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    /**
     * A passenger of the snapshot group that dismounts during the extra rounds keeps its remaining steps through its
     * own slot. Order V, P at 4x, P riding V: V's round-2 tick dismounts P before V ticks its passengers, so P's round
     * 2, 3 and 4 come from its own slot. P takes four steps in that tick.
     */
    @GameTest(template = "empty", batch = "localtime_step_passenger_dismounts", timeoutTicks = TIMEOUT)
    public static void snapshotPassengerDismountedDuringTheExtraRoundsKeepsItsSteps(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        fx.activate(owner, FAST);
        Entity[] e = new Entity[2]; // vanilla's order: V, P
        Vec3[] spot = new Vec3[1];
        int[] p = {-1};
        boolean[] ok = new boolean[1];
        int[][] order = new int[1][];
        Samples[] s = new Samples[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> fx.fieldCentre(10)))
                .thenWaitUntil(fx::assertFootprintTicking)
                .thenExecute(fx.step(() -> {
                    Vec3 c = fx.fieldCentre(10);
                    e[0] = fx.stillPig(c.add(-2, 3, 0)); // V
                    spot[0] = c.add(2, 3, 0);
                    e[1] = fx.stillPig(c.add(-2, 5, 0)); // P
                    helper.assertTrue(e[1].startRiding(e[0], true), "P should mount V");
                }))
                .thenWaitUntil(() -> fx.assertEntityTicking(e))
                .thenExecute(fx.step(() -> {
                    order[0] = tickListOrder(fx, e);
                    s[0] = Samples.startNow(fx, 1, i -> {
                        if (i != 0) {
                            return;
                        }
                        int base = e[1].tickCount;
                        int[] vTicks = {0};
                        TickProbe.everyEntityTick(e[0], true, () -> {
                            if (++vTicks[0] < 2) {
                                return false;
                            }
                            p[0] = e[1].tickCount - base; // V's round-2 tick, before it ticks its passengers
                            e[1].stopRiding();
                            e[1].moveTo(spot[0].x, spot[0].y, spot[0].z);
                            ok[0] = !e[1].isPassenger();
                            return true;
                        });
                    }, e);
                }))
                .thenWaitUntil(() -> Samples.assertDone(helper, s[0]))
                .thenExecute(fx.step(() -> {
                    helper.assertTrue(TickProbe.takeError() == null, "probe task failed");
                    int[] o = order[0];
                    helper.assertTrue(o[0] < o[1], "tick-list order V, P: " + orderString(o));
                    helper.assertTrue(ok[0], "P dismounted in V's round-2 tick");
                    helper.assertValueEqual(p[0], 1, "P's steps when it dismounted (round 1, as V's passenger)");
                    helper.assertValueEqual(s[0].delta(0, 1), 4, "P in that tick");
                    helper.assertValueEqual(s[0].delta(0, 0), 4, "V in that tick");
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    /**
     * Review 0016, point 1. A stable 4x group V, P (P riding V, V visited first) in which P's own
     * {@code MobDespawnEvent} handler calls {@code P.stopRiding()}: vanilla's body then dispatches P as a root right
     * after its despawn check. (1) Group V1, P1: in round one, after V1 dispatched P1. (2) Group V2, P2: in round 2,
     * at P2's own slot, after V2 dispatched P2 in that round. P takes one step in that round, not two, and four in
     * the tick, one per round.
     */
    @GameTest(template = "empty", batch = "localtime_step_despawn_dismount", timeoutTicks = TIMEOUT)
    public static void dismountInsideTheDespawnCheckNeverStepsTwiceInARound(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        fx.activate(owner, FAST);
        Entity[] e = new Entity[4]; // vanilla's order: V1, P1, V2, P2
        Vec3[] spot = new Vec3[2];
        int[] before = {-1, -1};
        int[] after = {-1, -1};
        boolean[] ok = new boolean[2];
        int[][] order = new int[1][];
        TickProbe.DispatchLog[] log = new TickProbe.DispatchLog[1];
        Samples[] s = new Samples[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> fx.fieldCentre(10)))
                .thenWaitUntil(fx::assertFootprintTicking)
                .thenExecute(fx.step(() -> {
                    Vec3 c = fx.fieldCentre(10);
                    e[0] = fx.stillPig(c.add(-2, 3, 0)); // V1
                    e[1] = fx.stillPig(c.add(-2, 5, 0)); // P1
                    e[2] = fx.stillPig(c.add(2, 3, 0)); // V2
                    e[3] = fx.stillPig(c.add(2, 5, 0)); // P2
                    spot[0] = c.add(-2, 3, 3);
                    spot[1] = c.add(2, 3, 3);
                    helper.assertTrue(e[1].startRiding(e[0], true), "P1 should mount V1");
                    helper.assertTrue(e[3].startRiding(e[2], true), "P2 should mount V2");
                }))
                .thenWaitUntil(() -> fx.assertEntityTicking(e))
                .thenExecute(fx.step(() -> {
                    order[0] = tickListOrder(fx, e);
                    s[0] = Samples.startNow(fx, 1, i -> {
                        if (i == 1) {
                            log[0].stop();
                            return;
                        }
                        log[0] = TickProbe.dispatches(e);
                        for (int g = 0; g < 2; g++) {
                            int k = g + 1; // the round in which P's despawn check dismounts it
                            Entity v = e[2 * g];
                            Entity p = e[2 * g + 1];
                            Vec3 to = spot[g];
                            int base = p.tickCount;
                            int gg = g;
                            int[] checks = {0};
                            TickProbe.everyDespawnCheck(p, () -> {
                                if (++checks[0] < k) {
                                    return false;
                                }
                                before[gg] = p.tickCount - base;
                                p.stopRiding();
                                p.moveTo(to.x, to.y, to.z);
                                ok[gg] = !p.isPassenger();
                                return true;
                            });
                            int[] vTicks = {0};
                            TickProbe.everyEntityTick(v, false, () -> {
                                if (++vTicks[0] < k + 1) {
                                    return false;
                                }
                                after[gg] = p.tickCount - base; // at V's tick of the next round
                                return true;
                            });
                        }
                    }, e);
                }))
                .thenWaitUntil(() -> Samples.assertDone(helper, s[0]))
                .thenExecute(fx.step(() -> {
                    helper.assertTrue(TickProbe.takeError() == null, "probe task failed");
                    int[] o = order[0];
                    helper.assertTrue(o[0] < o[1] && o[1] < o[2] && o[2] < o[3],
                            "tick-list order V1, P1, V2, P2: " + orderString(o));
                    helper.assertTrue(ok[0] && ok[1], "both P were dismounted by their despawn check");
                    helper.assertValueEqual(before[0], 1, "P1's steps at its round-one despawn check");
                    helper.assertValueEqual(before[1], 2, "P2's steps at its round-2 despawn check");
                    helper.assertValueEqual(after[0], 1, "P1's steps when V1 starts round 2 (one in round one)");
                    helper.assertValueEqual(after[1], 2, "P2's steps when V2 starts round 3 (one in round 2)");
                    for (int k = 0; k < 4; k++) {
                        helper.assertValueEqual(s[0].delta(0, k), 4, "steps of entity " + k + " in that tick");
                        helper.assertValueEqual(log[0].rounds(e[k]), List.of(1, 2, 3, 4),
                                "rounds of entity " + k + " in that tick");
                    }
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    /**
     * Review 0016, point 1, the reverse case. A root whose own {@code MobDespawnEvent} handler mounts it on a vehicle
     * visited later still takes that round's step, through the vehicle's {@code tickPassenger}. 4x, order R1, W1, R2,
     * W2, all roots: R1 mounts W1 in round one, R2 mounts W2 in round 2. Every entity takes four steps, one per round.
     */
    @GameTest(template = "empty", batch = "localtime_step_despawn_mount", timeoutTicks = TIMEOUT)
    public static void mountInsideTheDespawnCheckKeepsTheStep(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        fx.activate(owner, FAST);
        Entity[] e = new Entity[4]; // vanilla's order: R1, W1, R2, W2
        int[] before = {-1, -1};
        boolean[] ok = new boolean[2];
        int[][] order = new int[1][];
        TickProbe.DispatchLog[] log = new TickProbe.DispatchLog[1];
        Samples[] s = new Samples[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> fx.fieldCentre(10)))
                .thenWaitUntil(fx::assertFootprintTicking)
                .thenExecute(fx.step(() -> {
                    Vec3 c = fx.fieldCentre(10);
                    e[0] = fx.stillPig(c.add(-2, 3, 3)); // R1
                    e[1] = fx.stillPig(c.add(-2, 3, 0)); // W1
                    e[2] = fx.stillPig(c.add(2, 3, 3)); // R2
                    e[3] = fx.stillPig(c.add(2, 3, 0)); // W2
                }))
                .thenWaitUntil(() -> fx.assertEntityTicking(e))
                .thenExecute(fx.step(() -> {
                    order[0] = tickListOrder(fx, e);
                    s[0] = Samples.startNow(fx, 1, i -> {
                        if (i == 1) {
                            log[0].stop();
                            return;
                        }
                        log[0] = TickProbe.dispatches(e);
                        for (int g = 0; g < 2; g++) {
                            int k = g + 1; // the round in which R's despawn check mounts it
                            Entity r = e[2 * g];
                            Entity w = e[2 * g + 1];
                            int base = r.tickCount;
                            int gg = g;
                            int[] checks = {0};
                            TickProbe.everyDespawnCheck(r, () -> {
                                if (++checks[0] < k) {
                                    return false;
                                }
                                before[gg] = r.tickCount - base;
                                ok[gg] = r.startRiding(w, true);
                                return true;
                            });
                        }
                    }, e);
                }))
                .thenWaitUntil(() -> Samples.assertDone(helper, s[0]))
                .thenExecute(fx.step(() -> {
                    helper.assertTrue(TickProbe.takeError() == null, "probe task failed");
                    int[] o = order[0];
                    helper.assertTrue(o[0] < o[1] && o[1] < o[2] && o[2] < o[3],
                            "tick-list order R1, W1, R2, W2: " + orderString(o));
                    helper.assertTrue(ok[0] && e[0].getVehicle() == e[1], "R1 mounted W1 in its despawn check");
                    helper.assertTrue(ok[1] && e[2].getVehicle() == e[3], "R2 mounted W2 in its despawn check");
                    helper.assertValueEqual(before[0], 0, "R1's steps at its round-one despawn check");
                    helper.assertValueEqual(before[1], 1, "R2's steps at its round-2 despawn check");
                    for (int k = 0; k < 4; k++) {
                        helper.assertValueEqual(s[0].delta(0, k), 4, "steps of entity " + k + " in that tick");
                        helper.assertValueEqual(log[0].rounds(e[k]), List.of(1, 2, 3, 4),
                                "rounds of entity " + k + " in that tick");
                    }
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    /**
     * Review 0016, point 2. A vehicle that vanilla does not dispatch does not change its ex-passenger's allowance. 1/4x
     * field, each V at phase 1 (allowance 0), each P riding its V at the snapshot. Order A, V1, P1, P2, V2; A is an
     * ordinary entity outside the field. A's round-one tick dismounts both P (they stay inside the field and in
     * entity-ticking range) and moves both V into the loaded, non-entity-ticking neighbour chunk. In both orders (V1
     * before P1, P2 before V2) P takes 0 steps, V takes none and V's phase stays 1.
     */
    @GameTest(template = "empty", batch = "localtime_step_parked_vehicle", timeoutTicks = 4 * TIMEOUT)
    public static void parkedVehicleDoesNotChangeItsExPassengersAllowance(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        fx.activate(owner, QUARTER);
        Entity[] e = new Entity[5]; // vanilla's order: A, V1, P1, P2, V2
        Vec3[] c = new Vec3[1];
        Vec3[] far = new Vec3[2];
        int[] after = {-1, -1};
        boolean[] done = new boolean[2];
        int[][] order = new int[1][];
        TickProbe.DispatchLog[] log = new TickProbe.DispatchLog[1];
        Samples[] s = new Samples[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> fx.fieldCentre(10)))
                .thenWaitUntil(fx::assertFootprintTicking)
                .thenExecute(fx.step(() -> {
                    c[0] = fx.fieldCentre(10);
                    double r = ServerConfig.radius();
                    e[0] = fx.stillPig(c[0].add(r + 4, 3, 0)); // A
                    e[1] = fx.stillPig(c[0].add(2, 3, 0)); // V1
                    e[2] = fx.stillPig(c[0].add(2, 5, 0)); // P1
                    e[3] = fx.stillPig(c[0].add(-2, 5, 0)); // P2
                    e[4] = fx.stillPig(c[0].add(-2, 3, 0)); // V2
                    helper.assertTrue(e[2].startRiding(e[1], true), "P1 should mount V1");
                    helper.assertTrue(e[3].startRiding(e[4], true), "P2 should mount V2");
                    loadFarChunks(fx, c[0], far);
                }))
                .thenWaitUntil(() -> {
                    fx.assertEntityTicking(e);
                    assertFarChunksReady(fx, far);
                })
                .thenExecute(fx.step(() -> TickProbe.everyLevelTick(fx.level(), true, () -> {
                    if (LevelStepper.phaseOf(fx.level(), e[1]) != 1 || LevelStepper.phaseOf(fx.level(), e[4]) != 1) {
                        return false;
                    }
                    order[0] = tickListOrder(fx, e);
                    TickProbe.everyEntityTick(e[0], true, () -> {
                        Vec3 p1 = c[0].add(2, 3, 3);
                        Vec3 p2 = c[0].add(-2, 3, 3);
                        e[2].stopRiding();
                        e[2].moveTo(p1.x, p1.y, p1.z);
                        e[3].stopRiding();
                        e[3].moveTo(p2.x, p2.y, p2.z);
                        e[1].moveTo(far[1].x, far[1].y, far[1].z);
                        e[4].moveTo(far[1].x, far[1].y, far[1].z + 3);
                        StepLevel sl = (StepLevel) fx.level();
                        done[0] = !e[2].isPassenger() && !e[3].isPassenger()
                                && sl.localtime$isInTickList(e[2]) && sl.localtime$isInTickList(e[3])
                                && fx.level().isPositionEntityTicking(e[2].blockPosition())
                                && fx.level().isPositionEntityTicking(e[3].blockPosition())
                                && fx.index().resolve(e[2].getX(), e[2].getY(), e[2].getZ()) != null
                                && fx.index().resolve(e[3].getX(), e[3].getY(), e[3].getZ()) != null;
                        done[1] = !sl.localtime$isInTickList(e[1]) && !sl.localtime$isInTickList(e[4])
                                && !fx.level().isPositionEntityTicking(e[1].blockPosition())
                                && !fx.level().isPositionEntityTicking(e[4].blockPosition());
                        return true;
                    });
                    log[0] = TickProbe.dispatches(e);
                    s[0] = Samples.startNow(fx, 1, i -> {
                        if (i == 1) {
                            // End of the tick, before the next snapshot (which drops the V's phases: they left).
                            log[0].stop();
                            after[0] = LevelStepper.phaseOf(fx.level(), e[1]);
                            after[1] = LevelStepper.phaseOf(fx.level(), e[4]);
                        }
                    }, e);
                    return true;
                })))
                .thenWaitUntil(() -> Samples.assertDone(helper, s[0]))
                .thenExecute(fx.step(() -> {
                    helper.assertTrue(TickProbe.takeError() == null, "probe task failed");
                    int[] o = order[0];
                    helper.assertTrue(o[0] < o[1] && o[1] < o[2] && o[2] < o[3] && o[3] < o[4],
                            "tick-list order A, V1, P1, P2, V2: " + orderString(o));
                    helper.assertTrue(done[0], "both P were dismounted and stay in the field, ticking");
                    helper.assertTrue(done[1], "both V were parked out of the tick list and of entity-ticking range");
                    helper.assertValueEqual(s[0].delta(0, 0), 1, "A (ordinary) in that tick");
                    helper.assertValueEqual(s[0].delta(0, 2), 0, "P1 (visited after V1): allowance 0");
                    helper.assertValueEqual(s[0].delta(0, 3), 0, "P2 (visited before V2): allowance 0");
                    helper.assertValueEqual(s[0].delta(0, 1), 0, "V1: not dispatched");
                    helper.assertValueEqual(s[0].delta(0, 4), 0, "V2: not dispatched");
                    helper.assertValueEqual(after[0], 1, "V1's phase after that tick");
                    helper.assertValueEqual(after[1], 1, "V2's phase after that tick");
                    for (int k = 1; k < 5; k++) {
                        helper.assertValueEqual(log[0].rounds(e[k]), List.of(), "dispatches of entity " + k);
                    }
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    /**
     * The player exception applies only to the group that actually carries the player. 1/4x field, V at phase 1
     * (allowance 0) carrying Q and P at the snapshot; order A, V, Q, P. A's round-one tick dismounts P (it stays
     * inside the field) and seats a player on V. V and Q, still one group with the player, take one ordinary step each
     * and V's phase is unchanged; P, which left the group before the player boarded, keeps its allowance of 0.
     */
    @GameTest(template = "empty", batch = "localtime_step_player_local", timeoutTicks = TIMEOUT)
    public static void playerExceptionAppliesOnlyToTheGroupCarryingThePlayer(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        ServerPlayer rider = fx.player(false);
        fx.activate(owner, QUARTER);
        Entity[] e = new Entity[4]; // vanilla's order: A, V, Q, P
        Vec3[] c = new Vec3[1];
        int[] after = {-1};
        boolean[] done = new boolean[2];
        int[][] order = new int[1][];
        TickProbe.DispatchLog[] log = new TickProbe.DispatchLog[1];
        Samples[] s = new Samples[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> fx.fieldCentre(10)))
                .thenWaitUntil(fx::assertFootprintTicking)
                .thenExecute(fx.step(() -> {
                    c[0] = fx.fieldCentre(10);
                    double r = ServerConfig.radius();
                    e[0] = fx.stillPig(c[0].add(r + 4, 3, 0)); // A
                    e[1] = fx.stillPig(c[0].add(2, 3, 0)); // V
                    e[2] = fx.stillPig(c[0].add(2, 5, 0)); // Q
                    e[3] = fx.stillPig(c[0].add(2, 6, 0)); // P
                    helper.assertTrue(e[2].startRiding(e[1], true), "Q should mount V");
                    helper.assertTrue(e[3].startRiding(e[1], true), "P should mount V");
                }))
                .thenWaitUntil(() -> fx.assertEntityTicking(e))
                .thenExecute(fx.step(() -> TickProbe.everyLevelTick(fx.level(), true, () -> {
                    if (LevelStepper.phaseOf(fx.level(), e[1]) != 1) {
                        return false;
                    }
                    order[0] = tickListOrder(fx, e);
                    TickProbe.everyEntityTick(e[0], true, () -> {
                        Vec3 to = c[0].add(-2, 3, 0);
                        e[3].stopRiding();
                        e[3].moveTo(to.x, to.y, to.z);
                        done[0] = !e[3].isPassenger()
                                && fx.index().resolve(e[3].getX(), e[3].getY(), e[3].getZ()) != null;
                        done[1] = rider.startRiding(e[1], true) && e[2].getVehicle() == e[1];
                        return true;
                    });
                    log[0] = TickProbe.dispatches(e);
                    s[0] = Samples.startNow(fx, 1, i -> {
                        if (i == 1) {
                            log[0].stop();
                            after[0] = LevelStepper.phaseOf(fx.level(), e[1]);
                            rider.stopRiding();
                        }
                    }, e);
                    return true;
                })))
                .thenWaitUntil(() -> Samples.assertDone(helper, s[0]))
                .thenExecute(fx.step(() -> {
                    helper.assertTrue(TickProbe.takeError() == null, "probe task failed");
                    int[] o = order[0];
                    helper.assertTrue(o[0] < o[1] && o[1] < o[2] && o[2] < o[3],
                            "tick-list order A, V, Q, P: " + orderString(o));
                    helper.assertTrue(done[0], "P left V and stays inside the field");
                    helper.assertTrue(done[1], "the player boarded V, Q still riding");
                    helper.assertValueEqual(s[0].delta(0, 1), 1, "V: one ordinary step");
                    helper.assertValueEqual(s[0].delta(0, 2), 1, "Q: one ordinary step as V's passenger");
                    helper.assertValueEqual(s[0].delta(0, 3), 0, "P (left before the player boarded): allowance 0");
                    helper.assertValueEqual(after[0], 1, "V's phase after that tick");
                    helper.assertValueEqual(log[0].rounds(e[1]), List.of(1), "V's dispatches");
                    helper.assertValueEqual(log[0].rounds(e[2]), List.of(1), "Q's dispatches");
                    helper.assertValueEqual(log[0].rounds(e[3]), List.of(), "P's dispatches");
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    /**
     * Review 0018, point 1, phase 1. While the game is frozen a covered solo pig P (1/4x, verified phase 1) is forced
     * onto a vehicle V that carries a player, in V's own {@code EntityTickEvent.Post}, before vanilla walks V's
     * passengers. V is exempt from the freeze and vanilla's {@code tickPassenger} has no freeze check, so vanilla gives
     * P exactly one step (as V's passenger) and none in its own frozen visit. P's phase must still be 1 at the end of
     * that tick, and after it is dismounted and the game unfrozen it must step exactly when phase 1 says (third tick).
     */
    @GameTest(template = "empty", batch = "localtime_step_frozen_pickup_1", timeoutTicks = TIMEOUT)
    public static void frozenRootPickedUpByAPlayersVehicleKeepsPhaseOne(GameTestHelper helper) {
        frozenPickup(helper, 1, false, new int[] {0, 0, 1, 0});
    }

    /** As {@link #frozenRootPickedUpByAPlayersVehicleKeepsPhaseOne}, at phase 3: P steps in the first tick after. */
    @GameTest(template = "empty", batch = "localtime_step_frozen_pickup_3", timeoutTicks = TIMEOUT)
    public static void frozenRootPickedUpByAPlayersVehicleKeepsPhaseThree(GameTestHelper helper) {
        frozenPickup(helper, 3, false, new int[] {1, 0, 0, 0});
    }

    /**
     * Review 0018, point 1, freeze switched on in the middle of a tick: after the snapshot (which made P's plan) and
     * before P's dispatch. An ordinary pig A, visited first, freezes the game in its own {@code EntityTickEvent.Post}
     * through the server's tick-rate manager ({@code setFrozen(true)} followed by the manager's own {@code tick()},
     * which is what makes {@code runsNormally()} false; vanilla calls it once at the start of each server tick, so a
     * real {@code /tick freeze} takes effect only at the next snapshot). V, carrying a player, then picks P up as in
     * the frozen case. P takes vanilla's one step, its phase (1) does not change, and it keeps no credit.
     */
    @GameTest(template = "empty", batch = "localtime_step_midtick_freeze", timeoutTicks = TIMEOUT)
    public static void freezeAfterTheSnapshotCommitsNoClock(GameTestHelper helper) {
        frozenPickup(helper, 1, true, new int[] {0, 0, 1, 0});
    }

    /**
     * The body of the three tests above. Order (A,) V, P; V carries a player; P is a covered solo pig at 1/4x. At the
     * end of a tick that leaves P at {@code phase}, the game is frozen for the next tick (or, with {@code midTick}, A
     * freezes it during the next tick, after the snapshot). In that tick V's {@code Post} handler mounts P on V; at
     * its end P's steps and phase are sampled, P is dismounted back to its spot and the game is unfrozen. Then P's
     * steps in the next four ticks must be {@code next}.
     */
    private static void frozenPickup(GameTestHelper helper, int phase, boolean midTick, int[] next) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        ServerPlayer rider = fx.player(false);
        fx.activate(owner, QUARTER);
        Entity[] e = new Entity[3]; // vanilla's order: A, V, P
        Vec3[] spot = new Vec3[1];
        int[] frozen = {-1, -1, -1}; // P's steps, P's phase at the end of the frozen tick; runsNormally then (0/1)
        boolean[] ok = new boolean[3]; // A froze the game (mid-tick only), P mounted V, P dismounted after
        int[][] order = new int[1][];
        TickProbe.DispatchLog[] log = new TickProbe.DispatchLog[1];
        Samples[] s = new Samples[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> fx.fieldCentre(10)))
                .thenWaitUntil(fx::assertFootprintTicking)
                .thenExecute(fx.step(() -> {
                    Vec3 c = fx.fieldCentre(10);
                    e[0] = fx.stillPig(c.add(ServerConfig.radius() + 4, 3, 0)); // A, outside the field
                    e[1] = fx.stillPig(c.add(-2, 3, 0)); // V
                    spot[0] = c.add(2, 3, 0);
                    e[2] = fx.stillPig(spot[0]); // P
                    helper.assertTrue(rider.startRiding(e[1], true), "the player should ride V");
                }))
                .thenWaitUntil(() -> fx.assertEntityTicking(e))
                .thenExecute(fx.step(() -> TickProbe.everyLevelTick(fx.level(), true, () -> {
                    Entity v = e[1];
                    Entity p = e[2];
                    if (LevelStepper.phaseOf(fx.level(), p) != phase || rider.getVehicle() != v) {
                        return false;
                    }
                    order[0] = tickListOrder(fx, e);
                    int base = p.tickCount;
                    if (midTick) {
                        TickProbe.everyEntityTick(e[0], true, () -> {
                            fx.freeze();
                            fx.server.tickRateManager().tick();
                            ok[0] = !fx.level().tickRateManager().runsNormally();
                            return true;
                        });
                    } else {
                        fx.freeze(); // from the next tick on
                        ok[0] = true;
                    }
                    TickProbe.everyEntityTick(v, true, () -> {
                        ok[1] = p.startRiding(v, true) && p.getVehicle() == v;
                        return true;
                    });
                    log[0] = TickProbe.dispatches(p);
                    TickProbe.everyLevelTick(fx.level(), true, () -> {
                        frozen[0] = p.tickCount - base;
                        frozen[1] = LevelStepper.phaseOf(fx.level(), p);
                        frozen[2] = fx.level().tickRateManager().runsNormally() ? 1 : 0;
                        log[0].stop();
                        p.stopRiding();
                        p.moveTo(spot[0].x, spot[0].y, spot[0].z);
                        ok[2] = !p.isPassenger();
                        fx.unfreezeNow();
                        s[0] = Samples.startNow(fx, next.length, null, p);
                        return true;
                    });
                    return true;
                })))
                .thenWaitUntil(() -> Samples.assertDone(helper, s[0]))
                .thenExecute(fx.step(() -> {
                    Throwable err = TickProbe.takeError();
                    helper.assertTrue(err == null, "probe task failed: " + err);
                    int[] o = order[0];
                    helper.assertTrue(o[0] < o[1], "tick-list order A before V: " + orderString(o));
                    helper.assertTrue(ok[0], "the game was frozen");
                    helper.assertValueEqual(frozen[2], 0, "runsNormally() at the end of the frozen tick (0 = false)");
                    helper.assertTrue(ok[1], "P was mounted on V in V's Post handler");
                    helper.assertTrue(ok[2], "P was dismounted after the frozen tick");
                    helper.assertValueEqual(frozen[1], phase, "P's phase right after V's passenger walk (tick end)");
                    helper.assertValueEqual(frozen[0], 1, "P's steps in the frozen tick (vanilla: one, as V's rider)");
                    helper.assertValueEqual(log[0].rounds(e[2]), List.of(1), "P's dispatches in the frozen tick");
                    for (int i = 0; i < next.length; i++) {
                        helper.assertValueEqual(s[0].delta(i, 0), next[i],
                                "P's steps in tick " + (i + 1) + " after unfreezing (phase " + phase + ")");
                    }
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    /**
     * Review 0018, point 2. 4x, P riding V at the snapshot, both pigs. P's own {@code EntityTickEvent.Post} of its
     * first step (round one, as V's passenger) detaches it; in P's next {@code MobDespawnEvent} (its round-2 slot) a
     * player is seated on P. P's group then carries a player, so P takes no step in round 2 or later: the observer sees
     * P only in round one while the player stays aboard (until the end of the tick). V keeps its four steps.
     */
    @GameTest(template = "empty", batch = "localtime_step_despawn_board", timeoutTicks = TIMEOUT)
    public static void playerBoardingInTheRoundTwoDespawnCheckGetsNoExtraStep(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        ServerPlayer rider = fx.player(false);
        fx.activate(owner, FAST);
        Entity[] e = new Entity[2]; // V, P
        Vec3[] spot = new Vec3[1];
        boolean[] detached = new boolean[1];
        boolean[] boarded = new boolean[2]; // boarded in a despawn check; still aboard at the end of the tick
        int[] atBoarding = {-1};
        TickProbe.DispatchLog[] log = new TickProbe.DispatchLog[1];
        Samples[] s = new Samples[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> fx.fieldCentre(10)))
                .thenWaitUntil(fx::assertFootprintTicking)
                .thenExecute(fx.step(() -> {
                    Vec3 c = fx.fieldCentre(10);
                    e[0] = fx.stillPig(c.add(-2, 3, 0)); // V
                    e[1] = fx.stillPig(c.add(-2, 5, 0)); // P
                    spot[0] = c.add(2, 3, 0);
                    helper.assertTrue(e[1].startRiding(e[0], true), "P should mount V");
                }))
                .thenWaitUntil(() -> fx.assertEntityTicking(e))
                .thenExecute(fx.step(() -> {
                    Entity p = e[1];
                    s[0] = Samples.startNow(fx, 1, i -> {
                        if (i == 1) {
                            log[0].stop();
                            boarded[1] = rider.getVehicle() == p;
                            rider.stopRiding();
                            return;
                        }
                        log[0] = TickProbe.dispatches(e);
                        int base = p.tickCount;
                        TickProbe.everyEntityTick(p, true, () -> {
                            p.stopRiding();
                            p.moveTo(spot[0].x, spot[0].y, spot[0].z);
                            detached[0] = !p.isPassenger();
                            return true;
                        });
                        TickProbe.everyDespawnCheck(p, () -> {
                            if (!detached[0]) {
                                return false; // a round-one despawn check while still riding V
                            }
                            atBoarding[0] = p.tickCount - base;
                            boarded[0] = rider.startRiding(p, true);
                            return true;
                        });
                    }, e);
                }))
                .thenWaitUntil(() -> Samples.assertDone(helper, s[0]))
                .thenExecute(fx.step(() -> {
                    helper.assertTrue(TickProbe.takeError() == null, "probe task failed");
                    helper.assertTrue(detached[0], "P was detached after its first step");
                    helper.assertTrue(boarded[0], "the player boarded P in P's despawn check");
                    helper.assertTrue(boarded[1], "the player stayed aboard P until the end of the tick");
                    helper.assertValueEqual(atBoarding[0], 1, "P's steps when the player boarded (round 2)");
                    helper.assertValueEqual(log[0].rounds(e[1]), List.of(1), "P's dispatches in that tick");
                    helper.assertValueEqual(s[0].delta(0, 1), 1, "P's steps in that tick");
                    helper.assertValueEqual(log[0].rounds(e[0]), List.of(1, 2, 3, 4), "V's dispatches in that tick");
                    helper.assertValueEqual(s[0].delta(0, 0), 4, "V's steps in that tick");
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    /**
     * The round-one cap of a detached member that a player boards, allowance 0. 1/4x, V at phase 1 (allowance 0)
     * carrying P at the snapshot; order A, V, P; A is an ordinary pig outside the field. A member with allowance 0 never
     * runs a despawn check (round one gives it only the discard rule), so the player is seated on P from A's own
     * {@code EntityTickEvent.Post}, right after A's tick detaches P (P stays in the field), before P's visit. P keeps its
     * snapshot cap: 0 steps and no dispatch, with the player aboard. V commits its zero as usual (phase 1 to 2).
     */
    @GameTest(template = "empty", batch = "localtime_step_detached_player_zero", timeoutTicks = TIMEOUT)
    public static void detachedMemberWithAllowanceZeroStaysAtZeroWhenAPlayerBoards(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        ServerPlayer rider = fx.player(false);
        fx.activate(owner, QUARTER);
        Entity[] e = new Entity[3]; // vanilla's order: A, V, P
        Vec3[] c = new Vec3[1];
        boolean[] done = new boolean[2];
        int[] after = {-1};
        int[][] order = new int[1][];
        TickProbe.DispatchLog[] log = new TickProbe.DispatchLog[1];
        Samples[] s = new Samples[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> fx.fieldCentre(10)))
                .thenWaitUntil(fx::assertFootprintTicking)
                .thenExecute(fx.step(() -> {
                    c[0] = fx.fieldCentre(10);
                    e[0] = fx.stillPig(c[0].add(ServerConfig.radius() + 4, 3, 0)); // A
                    e[1] = fx.stillPig(c[0].add(2, 3, 0)); // V
                    e[2] = fx.stillPig(c[0].add(2, 5, 0)); // P
                    helper.assertTrue(e[2].startRiding(e[1], true), "P should mount V");
                }))
                .thenWaitUntil(() -> fx.assertEntityTicking(e))
                .thenExecute(fx.step(() -> TickProbe.everyLevelTick(fx.level(), true, () -> {
                    if (LevelStepper.phaseOf(fx.level(), e[1]) != 1) {
                        return false;
                    }
                    order[0] = tickListOrder(fx, e);
                    TickProbe.everyEntityTick(e[0], true, () -> {
                        Vec3 to = c[0].add(-2, 3, 0);
                        e[2].stopRiding();
                        e[2].moveTo(to.x, to.y, to.z);
                        done[0] = !e[2].isPassenger()
                                && fx.index().resolve(e[2].getX(), e[2].getY(), e[2].getZ()) != null;
                        done[1] = rider.startRiding(e[2], true);
                        return true;
                    });
                    log[0] = TickProbe.dispatches(e);
                    s[0] = Samples.startNow(fx, 1, i -> {
                        if (i == 1) {
                            log[0].stop();
                            after[0] = LevelStepper.phaseOf(fx.level(), e[1]);
                            done[1] &= rider.getVehicle() == e[2];
                            rider.stopRiding();
                        }
                    }, e);
                    return true;
                })))
                .thenWaitUntil(() -> Samples.assertDone(helper, s[0]))
                .thenExecute(fx.step(() -> {
                    helper.assertTrue(TickProbe.takeError() == null, "probe task failed");
                    int[] o = order[0];
                    helper.assertTrue(o[0] < o[1] && o[1] < o[2], "tick-list order A, V, P: " + orderString(o));
                    helper.assertTrue(done[0], "P left V and stays inside the field");
                    helper.assertTrue(done[1], "the player boarded P and stayed aboard for the tick");
                    helper.assertValueEqual(s[0].delta(0, 2), 0, "P (allowance 0, a player aboard)");
                    helper.assertValueEqual(log[0].rounds(e[2]), List.of(), "P's dispatches");
                    helper.assertValueEqual(s[0].recorder.despawnChecks(e[2]), 0, "P's despawn checks");
                    helper.assertValueEqual(s[0].delta(0, 1), 0, "V (allowance 0)");
                    helper.assertValueEqual(after[0], 2, "V's phase after that tick (its zero committed)");
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    /**
     * The round-one cap of a detached member that a player boards, allowance 4. 4x, P riding V at the snapshot; order
     * A, V, P; A is an ordinary pig outside the field. A's {@code EntityTickEvent.Post} detaches P (it stays in the
     * field); P's round-one {@code MobDespawnEvent} seats a player on P. P takes exactly one step (round one), none in
     * rounds 2 and up while the player is aboard; V keeps its four.
     */
    @GameTest(template = "empty", batch = "localtime_step_detached_player_four", timeoutTicks = TIMEOUT)
    public static void detachedMemberWithAllowanceFourTakesOneStepWhenAPlayerBoards(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        ServerPlayer rider = fx.player(false);
        fx.activate(owner, FAST);
        Entity[] e = new Entity[3]; // vanilla's order: A, V, P
        Vec3[] c = new Vec3[1];
        boolean[] done = new boolean[3];
        int[][] order = new int[1][];
        TickProbe.DispatchLog[] log = new TickProbe.DispatchLog[1];
        Samples[] s = new Samples[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> fx.fieldCentre(10)))
                .thenWaitUntil(fx::assertFootprintTicking)
                .thenExecute(fx.step(() -> {
                    c[0] = fx.fieldCentre(10);
                    e[0] = fx.stillPig(c[0].add(ServerConfig.radius() + 4, 3, 0)); // A
                    e[1] = fx.stillPig(c[0].add(2, 3, 0)); // V
                    e[2] = fx.stillPig(c[0].add(2, 5, 0)); // P
                    helper.assertTrue(e[2].startRiding(e[1], true), "P should mount V");
                }))
                .thenWaitUntil(() -> fx.assertEntityTicking(e))
                .thenExecute(fx.step(() -> {
                    order[0] = tickListOrder(fx, e);
                    s[0] = Samples.startNow(fx, 1, i -> {
                        if (i == 1) {
                            log[0].stop();
                            done[2] = rider.getVehicle() == e[2];
                            rider.stopRiding();
                            return;
                        }
                        log[0] = TickProbe.dispatches(e);
                        TickProbe.everyEntityTick(e[0], true, () -> {
                            Vec3 to = c[0].add(-2, 3, 0);
                            e[2].stopRiding();
                            e[2].moveTo(to.x, to.y, to.z);
                            done[0] = !e[2].isPassenger()
                                    && fx.index().resolve(e[2].getX(), e[2].getY(), e[2].getZ()) != null;
                            return true;
                        });
                        TickProbe.everyDespawnCheck(e[2], () -> {
                            done[1] = e[2].tickCount == s[0].counts[0][2] && rider.startRiding(e[2], true);
                            return true;
                        });
                    }, e);
                }))
                .thenWaitUntil(() -> Samples.assertDone(helper, s[0]))
                .thenExecute(fx.step(() -> {
                    helper.assertTrue(TickProbe.takeError() == null, "probe task failed");
                    int[] o = order[0];
                    helper.assertTrue(o[0] < o[1] && o[1] < o[2], "tick-list order A, V, P: " + orderString(o));
                    helper.assertTrue(done[0], "P left V and stays inside the field");
                    helper.assertTrue(done[1], "the player boarded P in P's round-one despawn check, before its step");
                    helper.assertTrue(done[2], "the player stayed aboard P for the tick");
                    helper.assertValueEqual(s[0].delta(0, 2), 1, "P (allowance 4, a player aboard): one step");
                    helper.assertValueEqual(log[0].rounds(e[2]), List.of(1), "P's dispatches");
                    helper.assertValueEqual(s[0].delta(0, 1), 4, "V's steps");
                    helper.assertValueEqual(log[0].rounds(e[1]), List.of(1, 2, 3, 4), "V's dispatches");
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    /**
     * Seeded stress test of invariants I1 and I2. Six pigs across a 4x field, a 1/4x field and the space outside both
     * mount, dismount, pick each other up and teleport, from their own {@code EntityTickEvent.Post} handlers and from
     * their own {@code MobDespawnEvent} handlers (inside vanilla's per-entity body, before its vehicle check), for 40
     * ticks.
     *
     * <p>Reproducibility: the pigs have no AI, no gravity and are spawned only once every spot is entity-ticking, so they
     * join the tick list at once, in spawn order; the run starts at a fixed 1/4x phase; and every random decision of a
     * tick is drawn at the start of that tick, for each pig in a fixed order (which occurrence of its tick event and of
     * its despawn event acts, and how), so the random sequence never depends on how many steps anything takes. A
     * fingerprint of the actions performed is logged so runs can be compared.
     *
     * <p>Before each tick the test computes each pig's allowance from what the snapshot will see (its root's field rate
     * and stored phase). At the end of the tick, using the dispatch observer: every step of every pig went through the
     * dispatch rule (observed steps equal the {@code tickCount} delta); a pig with a plan never stepped twice in one
     * round, never in a round above its allowance and never more often than its allowance; a pig without a plan
     * stepped only in round one. Vanilla itself may step a pig without a plan twice in round one (visited as a root,
     * then picked up by a vehicle visited later); such ticks are logged, not asserted.
     */
    @GameTest(template = "empty", batch = "localtime_step_stress", timeoutTicks = TIMEOUT)
    public static void seededRegroupingNeverExceedsTheAllowance(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer fast = fx.player(true);
        ServerPlayer slow = fx.player(true);
        helper.assertValueEqual(fx.manager.activate(fast, FAST), ActivationResult.ACTIVATED, "activation (4x)");
        int pigs = 6;
        int ticks = 40;
        Entity[] e = new Entity[pigs];
        Vec3[] spots = new Vec3[3]; // centres: 4x field, 1/4x field, outside both
        Random rnd = new Random(0x5EEDL);
        int[] allowance = new int[pigs];
        int[] last = new int[pigs];
        int[] tick = {0};
        int[] actions = new int[5]; // mounts, pick-ups, dismounts, teleports; and how many came from despawn checks
        int[] seenAllowance = new int[5]; // ticks with allowance 0, 1, 2, 3, 4 or more
        int[][] decision = new int[2 * pigs][]; // per pig: [tick event], [despawn event]; see draw()
        Vec3[] target = new Vec3[2 * pigs];
        int[] occurrences = new int[2 * pigs];
        long[] fingerprint = {17};
        List<String> violations = new ArrayList<>();
        List<String> vanillaMultiSteps = new ArrayList<>();
        TickProbe.DispatchLog[] log = new TickProbe.DispatchLog[1];
        boolean[] started = new boolean[1];
        boolean[] finished = new boolean[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> {
                    Vec3 c = fx.fieldCentre(10);
                    double r = ServerConfig.radius();
                    Vec3 c2 = c.add(3 * r, 0, 0);
                    spots[0] = c;
                    spots[1] = c2;
                    spots[2] = c.add(1.5 * r, 0, -1.5 * r);
                    fx.forceChunksAround(c2, (int) r + 10);
                    fx.forceChunksAround(spots[2], 10);
                    slow.moveTo(c2.x, c2.y, c2.z);
                }))
                .thenIdle(1)
                .thenExecute(fx.step(() -> helper.assertValueEqual(fx.manager.activate(slow, QUARTER),
                        ActivationResult.ACTIVATED, "activation (1/4x)")))
                .thenWaitUntil(() -> {
                    helper.assertValueEqual(fx.index().size(), 2, "fields in the index");
                    fx.assertFootprintTicking(); // all three spots, with every pig position and target around them
                })
                .thenExecute(fx.step(() -> {
                    FieldIndex index = fx.index();
                    helper.assertTrue(index.resolve(spots[0].x, spots[0].y + 3, spots[0].z) != null, "4x field");
                    helper.assertTrue(index.resolve(spots[1].x, spots[1].y + 3, spots[1].z) != null, "1/4x field");
                    helper.assertTrue(index.resolve(spots[2].x, spots[2].y + 3, spots[2].z) == null, "outside");
                    for (int k = 0; k < pigs; k++) {
                        e[k] = fx.stillPig(spot(spots[k < 3 ? 0 : k < 5 ? 1 : 2], rnd));
                    }
                    StepLevel sl = (StepLevel) fx.level();
                    for (int k = 0; k < pigs; k++) {
                        helper.assertTrue(sl.localtime$isInTickList(e[k]), "pig " + k + " joined the tick list at once");
                    }
                    int[] o = tickListOrder(fx, e);
                    for (int k = 1; k < pigs; k++) {
                        helper.assertTrue(o[k - 1] < o[k], "tick-list order is spawn order: " + orderString(o));
                    }
                    // Start at the end of a tick that leaves the 1/4x pigs at phase 3, so every run starts alike.
                    TickProbe.everyLevelTick(fx.level(), true, () -> {
                        ServerLevel level = fx.level();
                        if (LevelStepper.phaseOf(level, e[3]) != 3 || LevelStepper.phaseOf(level, e[4]) != 3) {
                            return false;
                        }
                        started[0] = true;
                        for (int k = 0; k < pigs; k++) {
                            Entity self = e[k];
                            int tk = 2 * k;
                            int dk = 2 * k + 1;
                            TickProbe.everyEntityTick(self, true, () -> {
                                if (finished[0]) {
                                    return true;
                                }
                                if (decision[tk] != null && ++occurrences[tk] == decision[tk][0]) {
                                    int code = act(self, e, decision[tk], target[tk], actions, false);
                                    fingerprint[0] = fingerprint[0] * 31 + code + 10_000L * tk + 1_000_000L * tick[0];
                                }
                                return false;
                            });
                            TickProbe.everyDespawnCheck(self, () -> {
                                if (finished[0]) {
                                    return true;
                                }
                                if (decision[dk] != null && ++occurrences[dk] == decision[dk][0]) {
                                    int code = act(self, e, decision[dk], target[dk], actions, true);
                                    fingerprint[0] = fingerprint[0] * 31 + code + 10_000L * dk + 1_000_000L * tick[0];
                                }
                                return false;
                            });
                        }
                        // Every decision of a tick is drawn at its start, pig by pig, whatever then happens.
                        TickProbe.everyLevelTick(level, false, () -> {
                            if (finished[0]) {
                                return true;
                            }
                            for (int i = 0; i < 2 * pigs; i++) {
                                decision[i] = new int[] {1 + rnd.nextInt(4), rnd.nextInt(12), rnd.nextInt(pigs)};
                                target[i] = spot(spots[rnd.nextInt(spots.length)], rnd);
                                occurrences[i] = 0;
                            }
                            return false;
                        });
                        log[0] = TickProbe.dispatches(e);
                        predictAllowances(fx, e, allowance, last);
                        TickProbe.everyLevelTick(level, true, () -> {
                            tick[0]++;
                            long now = level.getGameTime();
                            for (int k = 0; k < pigs; k++) {
                                int d = e[k].tickCount - last[k];
                                List<Integer> rounds = log[0].rounds(e[k], now);
                                String at = "tick " + tick[0] + ", pig " + k + ": ";
                                if (rounds.size() != d) {
                                    violations.add(at + d + " steps but " + rounds + " dispatched");
                                }
                                if (allowance[k] == ORDINARY) {
                                    for (int round : rounds) {
                                        if (round != 1) {
                                            violations.add(at + "no plan, but stepped in round " + round);
                                        }
                                    }
                                    if (d > 1) {
                                        vanillaMultiSteps.add(at + d);
                                    }
                                    continue;
                                }
                                seenAllowance[Math.min(allowance[k], 4)]++;
                                if (d > allowance[k]) {
                                    violations.add(at + d + " steps, allowance " + allowance[k]);
                                }
                                Set<Integer> distinct = new java.util.HashSet<>();
                                for (int round : rounds) {
                                    if (!distinct.add(round)) {
                                        violations.add(at + "two steps in round " + round + " " + rounds);
                                    }
                                    if (round > allowance[k]) {
                                        violations.add(at + "a step in round " + round + ", allowance "
                                                + allowance[k]);
                                    }
                                }
                            }
                            log[0].dispatches.clear();
                            if (tick[0] >= ticks) {
                                finished[0] = true;
                                log[0].stop();
                                return true;
                            }
                            predictAllowances(fx, e, allowance, last);
                            return false;
                        });
                        return true;
                    });
                }))
                .thenWaitUntil(() -> helper.assertTrue(finished[0], "waiting for the stress ticks"))
                .thenExecute(fx.step(() -> {
                    Throwable err = TickProbe.takeError();
                    helper.assertTrue(err == null, "probe task failed: " + err);
                    helper.assertTrue(started[0], "the stress run started");
                    helper.assertTrue(violations.isEmpty(), "invariant violations: " + violations);
                    helper.assertTrue(actions[0] + actions[1] >= 10 && actions[2] >= 5 && actions[3] >= 5
                                    && actions[4] >= 5,
                            "too little regrouping to be meaningful: " + Arrays.toString(actions));
                    helper.assertTrue(seenAllowance[0] > 0 && seenAllowance[4] > 0,
                            "allowances 0 and 4 should both occur: " + Arrays.toString(seenAllowance));
                    LocalTime.LOGGER.info("LocalTime stress test: actions (mount, pick-up, dismount, teleport; from "
                                    + "despawn checks) {}, fingerprint {}, planned entity-ticks by allowance 0..4+ {}, "
                                    + "vanilla multi-steps of unplanned entities {}",
                            Arrays.toString(actions), Long.toHexString(fingerprint[0]),
                            Arrays.toString(seenAllowance), vanillaMultiSteps);
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    /**
     * One pre-drawn regrouping action of {@code self} (stress test): {@code d} is {occurrence, roll, other}. Returns a
     * code of what was done, for the run's fingerprint (0 if nothing).
     */
    private static int act(Entity self, Entity[] all, int[] d, Vec3 to, int[] actions, boolean fromDespawn) {
        int roll = d[1];
        int otherIndex = d[2];
        Entity other = all[otherIndex];
        int done = 0;
        if (roll < 2) {
            if (other != self && self.startRiding(other, true)) {
                actions[0]++;
                done = 1;
            }
        } else if (roll < 4) {
            if (other != self && other.startRiding(self, true)) {
                actions[1]++;
                done = 2;
            }
        } else if (roll < 6) {
            if (self.isPassenger()) {
                self.stopRiding();
                actions[2]++;
                done = 3;
            } else if (self.isVehicle()) {
                self.ejectPassengers();
                actions[2]++;
                done = 4;
            }
        } else if (roll < 8 && !self.isPassenger()) {
            self.moveTo(to.x, to.y, to.z);
            actions[3]++;
            done = 5;
        }
        if (done != 0 && fromDespawn) {
            actions[4]++;
        }
        return done == 0 ? 0 : done * 100 + otherIndex * 10 + (fromDespawn ? 1 : 2);
    }

    /** A random spot 3 blocks above {@code centre}, within 3 blocks horizontally. */
    private static Vec3 spot(Vec3 centre, Random rnd) {
        return centre.add(rnd.nextInt(7) - 3, 3, rnd.nextInt(7) - 3);
    }

    /** Stress test: "no plan this tick" (vanilla). */
    private static final int ORDINARY = -1;

    /**
     * Each entity's allowance for the next tick as its snapshot will compute it (the index does not change: the owners
     * stand still): from its root's field rate and stored phase, or {@link #ORDINARY} if no field covers the root.
     */
    private static void predictAllowances(TestFixture fx, Entity[] e, int[] allowance, int[] last) {
        FieldIndex index = fx.index();
        for (int k = 0; k < e.length; k++) {
            Entity root = e[k].getRootVehicle();
            Field f = index.resolve(root.getX(), root.getY(), root.getZ());
            allowance[k] = f == null
                    ? ORDINARY
                    : StepClock.steps(LevelStepper.phaseOf(fx.level(), root), f.rateQuarters());
            last[k] = e[k].tickCount;
        }
    }

    // ---------------------------------------------------------------------------------------------------------------

    /**
     * Picks a chunk 40 chunks east of {@code c}, force-loads it, and loads it and its eastern neighbour now (test set-up
     * only: the server ticks faster than real time, so waiting for asynchronous generation could outlast the timeout).
     * {@code far[0]} is in the forced chunk, {@code far[1]} in the neighbour, which is loaded but not entity-ticking.
     */
    private static void loadFarChunks(TestFixture fx, Vec3 c, Vec3[] far) {
        int cx = SectionPos.blockToSectionCoord(Mth.floor(c.x)) + 40;
        int cz = SectionPos.blockToSectionCoord(Mth.floor(c.z));
        far[0] = new Vec3(cx * 16 + 8, c.y + 3, cz * 16 + 8);
        far[1] = new Vec3((cx + 1) * 16 + 8, c.y + 3, cz * 16 + 8);
        fx.forceChunksAround(far[0], 0);
        fx.level().getChunk(cx, cz);
        fx.level().getChunk(cx + 1, cz);
    }

    /** Fails (so a sequence wait retries) until the far chunks of {@link #loadFarChunks} are ready. */
    private static void assertFarChunksReady(TestFixture fx, Vec3[] far) {
        fx.assertPositionsTicking(far[0]);
        BlockPos n = BlockPos.containing(far[1]);
        fx.helper.assertTrue(fx.level().areEntitiesLoaded(ChunkPos.asLong(n)), "neighbour not loaded");
        fx.helper.assertFalse(fx.level().isPositionEntityTicking(n), "neighbour is entity-ticking");
    }

    /**
     * The position of each entity in the level's entity tick list, which is the order vanilla's entity loop visits
     * them (-1 if absent). Must be called outside the entity loop.
     */
    private static int[] tickListOrder(TestFixture fx, Entity... es) {
        Map<Entity, Integer> at = new IdentityHashMap<>();
        int[] n = {0};
        ((StepLevel) fx.level()).localtime$forEachInTickList(x -> at.put(x, n[0]++));
        int[] o = new int[es.length];
        for (int i = 0; i < es.length; i++) {
            o[i] = at.getOrDefault(es[i], -1);
        }
        return o;
    }

    private static String orderString(int[] o) {
        return Arrays.toString(o);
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
