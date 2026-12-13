package localtime.gametest;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import localtime.LocalTime;
import localtime.config.ServerConfig;
import localtime.field.ActivationResult;
import localtime.field.Field;
import localtime.field.FieldIndex;
import localtime.step.BlockEntityStepper;
import localtime.step.LevelStepper;
import localtime.step.RandomTickStepper;
import localtime.step.ScheduledTickLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestListener;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.BlockEventData;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.ObserverBlock;
import net.minecraft.world.level.block.RedstoneTorchBlock;
import net.minecraft.world.level.block.RedstoneWallTorchBlock;
import net.minecraft.world.level.block.RepeaterBlock;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * GameTests for unit W4c: scheduled block and fluid ticks, block events and new piston block entities inside a field.
 *
 * <p><b>Method.</b> Most tests build the same machine twice: once inside the field (centred four blocks west of the
 * owner, {@link #HEIGHT} above its feet) and once as a control far outside it. Both are started by the same block
 * changes at the same <em>local</em> times, applied between ticks (at the end of a level tick). At the end of every
 * level tick the watched blocks of both are recorded together with the field's steps that tick, so the inside machine
 * is known after every local step {@code S} and the control after every game tick. The test then requires the inside
 * machine after {@code S} local steps to be exactly the control after {@code S} game ticks, for every {@code S}
 * recorded: the same number of local ticks as vanilla game ticks, in the same order. At 1/4x it also requires that the
 * inside machine does not change on a tick in which the field takes no step.
 *
 * <p>Each test has its own batch (fields are per dimension) and removes every block of both machines (the whole box
 * around them, so water too) on every outcome.
 */
@GameTestHolder(LocalTime.MODID)
@PrefixGameTestTemplate(false)
public final class ScheduledTickGameTests {
    private static final int QUARTER = 1; // 1/4x
    private static final int FAST = 16; // 4x
    private static final int TIMEOUT = 1200;
    private static final int HEIGHT = 3;

    private static final BlockState STONE = Blocks.STONE.defaultBlockState();
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState LAMP = Blocks.REDSTONE_LAMP.defaultBlockState();

    private ScheduledTickGameTests() {
    }

    // ---------------------------------------------------------------------------------------------------------------
    // 1. Repeater chain

    /** A repeater chain (delays 1, 2, 1, 3) into a lamp, switched on and off: local ticks equal vanilla's at 4x. */
    @GameTest(template = "empty", batch = "localtime_sched_repeater_fast", timeoutTicks = TIMEOUT)
    public static void repeaterChainAtFourTimesTakesVanillaLocalTicks(GameTestHelper helper) {
        compare(helper, FAST, repeaterChain(), 44);
    }

    /** The same chain at 1/4x: local ticks equal vanilla's and nothing changes on a zero-step tick (S1). */
    @GameTest(template = "empty", batch = "localtime_sched_repeater_quarter", timeoutTicks = TIMEOUT)
    public static void repeaterChainAtQuarterSpeedTakesVanillaLocalTicks(GameTestHelper helper) {
        compare(helper, QUARTER, repeaterChain(), 44);
    }

    private static Rig repeaterChain() {
        Rig r = new Rig("repeater chain");
        int[] delays = {1, 2, 1, 3};
        for (int x = 0; x <= delays.length + 1; x++) {
            r.put(x, -1, 0, STONE);
        }
        for (int i = 0; i < delays.length; i++) {
            r.put(i + 1, 0, 0, repeater(Direction.WEST, delays[i]));
        }
        r.put(delays.length + 1, 0, 0, LAMP);
        for (int x = 1; x <= delays.length + 1; x++) {
            r.watch(x, 0, 0);
        }
        r.act(0, 0, 0, 0, Blocks.REDSTONE_BLOCK.defaultBlockState());
        r.act(20, 0, 0, 0, AIR);
        return r;
    }

    // ---------------------------------------------------------------------------------------------------------------
    // 2. Sticky piston on a 4-tick pulse (finding F1, rule S10)

    /**
     * An observer's 2-tick pulse through a repeater at delay 2 gives a sticky piston a 4-tick pulse. In vanilla the
     * moving block finishes after 2 ticks and the piston pulls its block back. At 4x the same must happen in local
     * ticks: the moving block entity created by the block event steps in the rounds after its creation (S10), so it
     * has finished before the repeater turns off.
     */
    @GameTest(template = "empty", batch = "localtime_sched_piston_fast", timeoutTicks = TIMEOUT)
    public static void stickyPistonPullsItsBlockBackAtFourTimes(GameTestHelper helper) {
        Rig r = new Rig("sticky piston");
        r.put(1, -1, 0, STONE);
        r.put(2, 0, 0, Blocks.STICKY_PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING, Direction.UP));
        r.put(2, 1, 0, Blocks.IRON_BLOCK.defaultBlockState());
        r.put(1, 0, 0, repeater(Direction.WEST, 2));
        r.put(0, 0, 0, Blocks.OBSERVER.defaultBlockState().setValue(ObserverBlock.FACING, Direction.WEST));
        r.watch(0, 0, 0);
        r.watch(1, 0, 0);
        r.watch(2, 0, 0);
        r.watch(2, 1, 0);
        r.watch(2, 2, 0);
        r.act(0, -1, 0, 0, STONE); // the observer sees it
        r.finalCheck = (s, run) -> {
            BlockPos in = s.inside;
            s.helper.assertTrue(s.level().getBlockState(in.offset(2, 1, 0)).is(Blocks.IRON_BLOCK),
                    "inside: the block was not pulled back, found " + s.level().getBlockState(in.offset(2, 1, 0)));
            s.helper.assertTrue(s.level().getBlockState(in.offset(2, 2, 0)).isAir(), "inside: a block was left behind");
            s.helper.assertTrue(run.lateSteps > 0, "no late block-entity step was taken (S10)");
        };
        compare(helper, FAST, r, 24);
    }

    // ---------------------------------------------------------------------------------------------------------------
    // 3. Water along a channel

    /** A water source in a walled channel, removed after 40 local ticks: the same flow at 4x as in vanilla. */
    @GameTest(template = "empty", batch = "localtime_sched_water_fast", timeoutTicks = TIMEOUT)
    public static void waterSpreadsAndRecedesInLocalTicksAtFourTimes(GameTestHelper helper) {
        compare(helper, FAST, waterChannel(), 60);
    }

    /** The same channel at 1/4x. */
    @GameTest(template = "empty", batch = "localtime_sched_water_quarter", timeoutTicks = TIMEOUT)
    public static void waterSpreadsAndRecedesInLocalTicksAtQuarterSpeed(GameTestHelper helper) {
        compare(helper, QUARTER, waterChannel(), 60);
    }

    private static Rig waterChannel() {
        Rig r = new Rig("water channel");
        for (int x = -1; x <= 9; x++) {
            r.put(x, -1, 0, STONE);
            r.put(x, 0, -1, STONE);
            r.put(x, 0, 1, STONE);
        }
        r.put(-1, 0, 0, STONE);
        r.put(9, 0, 0, STONE);
        for (int x = 0; x <= 8; x++) {
            r.watch(x, 0, 0);
        }
        r.act(0, 0, 0, 0, Blocks.WATER.defaultBlockState());
        r.act(40, 0, 0, 0, AIR);
        return r;
    }

    // ---------------------------------------------------------------------------------------------------------------
    // 4. Observer clock (order inside one outer tick)

    /**
     * Two observers facing each other form a clock with a 2-tick half period; one drives a lamp directly, the other a
     * repeater into a lamp. At 4x a whole cycle and more happens inside one outer tick, so every round must pull,
     * shift and order the observers', the repeater's and the lamps' ticks exactly as vanilla's ticks do.
     */
    @GameTest(template = "empty", batch = "localtime_sched_observer_fast", timeoutTicks = TIMEOUT)
    public static void observerClockKeepsVanillaOrderAtFourTimes(GameTestHelper helper) {
        Rig r = new Rig("observer clock");
        r.put(-1, -1, 0, STONE);
        r.put(-2, 0, 0, LAMP);
        r.put(2, 0, 0, LAMP);
        r.put(0, 0, 0, Blocks.OBSERVER.defaultBlockState().setValue(ObserverBlock.FACING, Direction.EAST));
        r.put(-1, 0, 0, repeater(Direction.EAST, 1));
        for (int x = -2; x <= 2; x++) {
            r.watch(x, 0, 0);
        }
        r.act(0, 1, 0, 0, Blocks.OBSERVER.defaultBlockState().setValue(ObserverBlock.FACING, Direction.WEST));
        compare(helper, FAST, r, 40);
    }

    // ---------------------------------------------------------------------------------------------------------------
    // 5. Field switched off, field arriving

    /**
     * A stone button pressed inside a 4x field keeps its remaining delay when the field is switched off after two ticks
     * (8 local ticks), and one pressed with no field takes the field's clock when the field arrives two ticks later. A
     * control button outside measures vanilla's delay {@code D} (20 for stone): the first releases {@code D - 6} ticks
     * after its press, the second {@code 2 + ceil((D - 2) / 4)} ticks after its press.
     */
    @GameTest(template = "empty", batch = "localtime_sched_switch", timeoutTicks = TIMEOUT)
    public static void entriesKeepTheirDelayWhenTheFieldGoesAndTakeItsClockWhenItComes(GameTestHelper helper) {
        Setup s = new Setup(helper, FAST);
        BlockPos[] b = new BlockPos[3]; // inside A, inside B, control C
        int[] released = {-1, -1, -1, -1}; // A, C (phase 1), B, C (phase 2)
        boolean[] phaseDone = new boolean[2];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(s.fx.step(s::origins))
                .thenWaitUntil(s::assertTicking)
                .thenExecute(s.fx.step(() -> {
                    b[0] = s.inside;
                    b[1] = s.inside.offset(3, 0, 0);
                    b[2] = s.control;
                    for (BlockPos p : b) {
                        s.place(p.below(), STONE);
                        s.place(p, Blocks.STONE_BUTTON.defaultBlockState().setValue(ButtonBlock.FACE, AttachFace.FLOOR));
                    }
                    FieldIndex index = s.fx.index();
                    helper.assertTrue(index.resolveBlock(b[0].getX(), b[0].getY(), b[0].getZ()) != null, "A inside");
                    helper.assertTrue(index.resolveBlock(b[1].getX(), b[1].getY(), b[1].getZ()) != null, "B inside");
                    helper.assertTrue(index.resolveBlock(b[2].getX(), b[2].getY(), b[2].getZ()) == null, "C outside");
                }))
                .thenIdle(2)
                .thenExecute(s.fx.step(() -> {
                    int[] n = {-1};
                    TickProbe.everyLevelTick(s.level(), true, () -> {
                        if (s.done) {
                            return true;
                        }
                        n[0]++;
                        if (n[0] == 0) {
                            s.press(b[0]);
                            s.press(b[2]);
                            return false;
                        }
                        if (n[0] == 2) {
                            helper.assertTrue(s.fx.manager.deactivate(s.owner), "field was on");
                        }
                        if (released[0] < 0 && !s.pressed(b[0])) {
                            released[0] = n[0];
                        }
                        if (released[1] < 0 && !s.pressed(b[2])) {
                            released[1] = n[0];
                        }
                        if (released[0] >= 0 && released[1] >= 0) {
                            phaseDone[0] = true;
                            return true;
                        }
                        return n[0] > 100;
                    });
                }))
                .thenWaitUntil(() -> {
                    s.assertProbe();
                    helper.assertTrue(phaseDone[0], "phase 1 running");
                })
                .thenExecute(s.fx.step(() -> {
                    helper.assertTrue(!LevelStepper.isActive(s.level()), "stepper dropped after switch-off");
                    int[] n = {-1};
                    TickProbe.everyLevelTick(s.level(), true, () -> {
                        if (s.done) {
                            return true;
                        }
                        n[0]++;
                        if (n[0] == 0) {
                            s.press(b[1]);
                            s.press(b[2]);
                            return false;
                        }
                        if (n[0] == 2) {
                            ActivationResult res = s.fx.manager.activate(s.owner, FAST);
                            if (res != ActivationResult.ACTIVATED) {
                                throw new IllegalStateException("re-activation: " + res);
                            }
                        }
                        if (released[2] < 0 && !s.pressed(b[1])) {
                            released[2] = n[0];
                        }
                        if (released[3] < 0 && !s.pressed(b[2])) {
                            released[3] = n[0];
                        }
                        if (released[2] >= 0 && released[3] >= 0) {
                            phaseDone[1] = true;
                            return true;
                        }
                        return n[0] > 100;
                    });
                }))
                .thenWaitUntil(() -> {
                    s.assertProbe();
                    helper.assertTrue(phaseDone[1], "phase 2 running");
                })
                .thenExecute(s.fx.step(() -> {
                    int d = released[1];
                    LocalTime.LOGGER.info("W4c switch test: control {} / {}, inside A {}, inside B {}", released[1],
                            released[3], released[0], released[2]);
                    helper.assertValueEqual(d, 20, "vanilla stone button delay (control)");
                    helper.assertValueEqual(released[3], d, "control delay in phase 2");
                    helper.assertValueEqual(released[0], d - 6, "A: 8 local ticks in the field, then vanilla");
                    helper.assertValueEqual(released[2], 2 + (d - 2 + 3) / 4, "B: 2 vanilla ticks, then 4x");
                }))
                .thenExecute(s::cleanup)
                .thenSucceed();
    }

    // ---------------------------------------------------------------------------------------------------------------
    // 6. Outside a field nothing changes (finding F2)

    /**
     * A piston outside every field is powered from the entity phase (a block placed next to it while an entity ticks,
     * as a pressure plate would) while a 4x field elsewhere in the level runs extra rounds. As in vanilla its block event
     * stays queued through the rest of that tick (no extra round runs it) and the piston extends in the next tick.
     */
    @GameTest(template = "empty", batch = "localtime_sched_outside", timeoutTicks = TIMEOUT)
    public static void outsidePistonPoweredFromTheEntityPhaseMovesNextTickAsInVanilla(GameTestHelper helper) {
        Setup s = new Setup(helper, FAST);
        Pig[] pig = new Pig[1];
        long[] t = {-1};
        boolean[] checked = new boolean[2];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(s.fx.step(s::origins))
                .thenWaitUntil(s::assertTicking)
                .thenExecute(s.fx.step(() -> {
                    s.place(s.control, Blocks.PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING, Direction.UP));
                    s.box(s.control.offset(-1, -1, -1), s.control.offset(1, 2, 4));
                    Pig p = EntityType.PIG.create(s.level());
                    p.setNoAi(true);
                    p.setNoGravity(true);
                    p.moveTo(s.control.getX() + 0.5, s.control.getY(), s.control.getZ() + 3.5, 0.0F, 0.0F);
                    pig[0] = s.fx.add(p);
                    helper.assertTrue(s.fx.index().resolveBlock(s.control.getX(), s.control.getY(),
                            s.control.getZ()) == null, "piston outside every field");
                }))
                .thenWaitUntil(() -> s.fx.assertEntityTicking(pig[0]))
                .thenIdle(2)
                .thenExecute(s.fx.step(() -> {
                    TickProbe.everyEntityTick(pig[0], false, () -> {
                        if (s.done) {
                            return true;
                        }
                        t[0] = s.level().getGameTime();
                        s.place(s.control.east(), Blocks.REDSTONE_BLOCK.defaultBlockState());
                        return true;
                    });
                    TickProbe.everyLevelTick(s.level(), true, () -> {
                        if (s.done) {
                            return true;
                        }
                        long now = s.level().getGameTime();
                        if (t[0] < 0 || now < t[0]) {
                            return false;
                        }
                        BlockState piston = s.level().getBlockState(s.control);
                        if (now == t[0]) {
                            if (s.steps() != 4) {
                                throw new IllegalStateException("field steps in the event tick: " + s.steps());
                            }
                            if (piston.getValue(PistonBaseBlock.EXTENDED)) {
                                throw new IllegalStateException("outside piston moved in the tick it was powered");
                            }
                            boolean queued = false;
                            for (BlockEventData e : ((ScheduledTickLevel) s.level()).localtime$blockEvents()) {
                                queued |= e.pos().equals(s.control);
                            }
                            if (!queued) {
                                throw new IllegalStateException("outside piston's block event is not queued");
                            }
                            if (LevelStepper.extraBlockEvents(s.level()) != 0) {
                                throw new IllegalStateException("an extra round ran a block event");
                            }
                            checked[0] = true;
                            return false;
                        }
                        if (!piston.getValue(PistonBaseBlock.EXTENDED)) {
                            throw new IllegalStateException("outside piston did not extend in the next tick");
                        }
                        checked[1] = true;
                        return true;
                    });
                }))
                .thenWaitUntil(() -> {
                    s.assertProbe();
                    helper.assertTrue(checked[0] && checked[1], "waiting for the event tick and the next");
                })
                .thenExecute(s::cleanup)
                .thenSucceed();
    }

    // ---------------------------------------------------------------------------------------------------------------
    // 6b. A block event at a zero-step position waits in vanilla's drain (rule S6, round one)

    /**
     * A piston inside a 1/4x field and an identical control piston outside are powered at the end of a tick in which
     * the field took a step, so both block events are queued before the field's zero-step ticks. The control extends in
     * the next tick, as in vanilla. The inside piston's event stays queued, exactly once, through every following tick
     * on which the field takes no step (counted from the field's steps as they happen): the piston is unchanged and no
     * moving piston appears at its head. Re-queuing the same event on those ticks does not duplicate it. The piston
     * extends in the first tick on which the field takes a step.
     */
    @GameTest(template = "empty", batch = "localtime_sched_event_quarter", timeoutTicks = TIMEOUT)
    public static void pistonEventInAQuarterFieldWaitsForTheFieldsNextStep(GameTestHelper helper) {
        Setup s = new Setup(helper, QUARTER);
        BlockState piston = Blocks.PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING, Direction.UP);
        int[] held = {0};
        long[] powered = {-1};
        boolean[] checked = new boolean[2];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(s.fx.step(s::origins))
                .thenWaitUntil(s::assertTicking)
                .thenExecute(s.fx.step(() -> {
                    for (BlockPos p : new BlockPos[] {s.inside, s.control}) {
                        s.box(p.offset(-1, -1, -1), p.offset(1, 2, 1));
                        s.place(p.below(), STONE);
                        s.place(p, piston);
                    }
                    FieldIndex index = s.fx.index();
                    helper.assertTrue(index.resolveBlock(s.inside.getX(), s.inside.getY(), s.inside.getZ()) != null,
                            "inside piston in the field");
                    helper.assertTrue(index.resolveBlock(s.control.getX(), s.control.getY(), s.control.getZ()) == null,
                            "control piston outside every field");
                }))
                .thenIdle(2)
                .thenExecute(s.fx.step(() -> TickProbe.everyLevelTick(s.level(), true, () -> {
                    if (s.done) {
                        return true;
                    }
                    int steps = s.steps();
                    if (steps < 0) {
                        throw new IllegalStateException("no field stepper");
                    }
                    if (powered[0] < 0) {
                        if (steps == 0) {
                            return false; // power after a tick with a step, so zero-step ticks follow
                        }
                        powered[0] = s.level().getGameTime();
                        s.place(s.inside.east(), Blocks.REDSTONE_BLOCK.defaultBlockState());
                        s.place(s.control.east(), Blocks.REDSTONE_BLOCK.defaultBlockState());
                        for (BlockPos p : new BlockPos[] {s.inside, s.control}) {
                            if (s.level().getBlockState(p) != piston || queued(s, p) != 1) {
                                throw new IllegalStateException("piston at " + p + " not powered as expected: "
                                        + s.level().getBlockState(p) + ", events " + queued(s, p));
                            }
                        }
                        return false;
                    }
                    long now = s.level().getGameTime();
                    if (now == powered[0] + 1) {
                        if (!s.level().getBlockState(s.control).getValue(PistonBaseBlock.EXTENDED)) {
                            throw new IllegalStateException("control piston did not extend in the next tick");
                        }
                        checked[0] = true;
                    }
                    BlockState in = s.level().getBlockState(s.inside);
                    if (steps == 0) {
                        held[0]++;
                        if (in != piston || !s.level().getBlockState(s.inside.above()).isAir()) {
                            throw new IllegalStateException("inside piston moved on a zero-step tick (held "
                                    + held[0] + "): " + in + ", head " + s.level().getBlockState(s.inside.above()));
                        }
                        if (queued(s, s.inside) != 1) {
                            throw new IllegalStateException("inside event queued " + queued(s, s.inside) + " times");
                        }
                        for (BlockEventData e : List.copyOf(((ScheduledTickLevel) s.level()).localtime$blockEvents())) {
                            if (e.pos().equals(s.inside)) {
                                s.level().blockEvent(e.pos(), e.block(), e.paramA(), e.paramB()); // the same event
                            }
                        }
                        if (queued(s, s.inside) != 1) {
                            throw new IllegalStateException("re-queued inside event duplicated");
                        }
                        return false;
                    }
                    if (!in.getValue(PistonBaseBlock.EXTENDED) || queued(s, s.inside) != 0) {
                        throw new IllegalStateException("inside piston did not extend on the field's step after "
                                + held[0] + " held ticks: " + in + ", events " + queued(s, s.inside));
                    }
                    if (held[0] < 1) {
                        throw new IllegalStateException("no zero-step tick between powering and the step");
                    }
                    LocalTime.LOGGER.info("W4c block event: inside piston held {} zero-step ticks, extended at {}",
                            held[0], now - powered[0]);
                    checked[1] = true;
                    return true;
                })))
                .thenWaitUntil(() -> {
                    s.assertProbe();
                    helper.assertTrue(checked[0] && checked[1], "waiting for both pistons");
                })
                .thenExecute(s::cleanup)
                .thenSucceed();
    }

    /**
     * A shulker box inside a 1/4x field: on three ticks whose block events drain on zero-step ticks, viewer A opens it,
     * viewer B opens it and A closes it; after the next tick with a step, B closes it. Its block events carry the viewer
     * count (1, 2, 1, 0), so they
     * must not be held: a held {@code (1, 1)} would swallow the later identical one by de-duplication and the box would
     * end open with no viewer. After enough local steps for the lid, it is closed and its count is 0.
     */
    @GameTest(template = "empty", batch = "localtime_sched_shulker_quarter", timeoutTicks = TIMEOUT)
    public static void shulkerBoxInAQuarterFieldClosesAfterViewersLeaveOnZeroStepTicks(GameTestHelper helper) {
        Setup s = new Setup(helper, QUARTER);
        ServerPlayer a = s.fx.player(false);
        ServerPlayer b = s.fx.player(false);
        int[] n = {-1};
        int[] drainSteps = new int[3];
        int[] closedB = {-1};
        boolean[] done = {false};
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(s.fx.step(s::origins))
                .thenWaitUntil(s::assertTicking)
                .thenExecute(s.fx.step(() -> {
                    s.box(s.inside.offset(-1, -1, -1), s.inside.offset(1, 2, 1));
                    s.place(s.inside.below(), STONE);
                    s.place(s.inside, Blocks.SHULKER_BOX.defaultBlockState());
                    helper.assertTrue(s.fx.index().resolveBlock(s.inside.getX(), s.inside.getY(), s.inside.getZ())
                            != null, "shulker box in the field");
                }))
                .thenIdle(2)
                .thenExecute(s.fx.step(() -> TickProbe.everyLevelTick(s.level(), true, () -> {
                    if (s.done) {
                        return true;
                    }
                    int steps = s.steps();
                    if (n[0] < 0 && steps == 0) {
                        return false; // start after a tick with a step, so the next events drain on zero-step ticks
                    }
                    n[0]++;
                    if (n[0] >= 1 && n[0] <= 3) {
                        drainSteps[n[0] - 1] = steps; // the tick that drained the previous action's event
                    }
                    ShulkerBoxBlockEntity box = shulker(s);
                    switch (n[0]) {
                        case 0 -> box.startOpen(a);
                        case 1 -> box.startOpen(b);
                        case 2 -> box.stopOpen(a);
                        default -> {
                        }
                    }
                    if (closedB[0] < 0 && n[0] >= 3 && steps >= 1) {
                        // After a tick with a step has drained the three events: B closes now, as in the review.
                        box.stopOpen(b);
                        closedB[0] = n[0];
                    }
                    if (closedB[0] < 0 || n[0] < closedB[0] + 80) {
                        return false;
                    }
                    for (int i = 0; i < 3; i++) {
                        if (drainSteps[i] != 0) {
                            throw new IllegalStateException("action " + i + "'s event drained on a tick with "
                                    + drainSteps[i] + " steps; the sequence needs zero-step ticks");
                        }
                    }
                    int count = openCount(box);
                    if (box.getAnimationStatus() != ShulkerBoxBlockEntity.AnimationStatus.CLOSED || count != 0) {
                        throw new IllegalStateException("shulker box left " + box.getAnimationStatus()
                                + " with open count " + count + " after every viewer closed it");
                    }
                    done[0] = true;
                    return true;
                })))
                .thenWaitUntil(() -> {
                    s.assertProbe();
                    helper.assertTrue(done[0], "waiting for the shulker box sequence");
                })
                .thenExecute(s::cleanup)
                .thenSucceed();
    }

    private static ShulkerBoxBlockEntity shulker(Setup s) {
        if (s.level().getBlockEntity(s.inside) instanceof ShulkerBoxBlockEntity box) {
            return box;
        }
        throw new IllegalStateException("no shulker box at " + s.inside);
    }

    /** The box's private viewer count (Mojang names at run time in this development environment). */
    private static int openCount(ShulkerBoxBlockEntity box) {
        try {
            java.lang.reflect.Field f = ShulkerBoxBlockEntity.class.getDeclaredField("openCount");
            f.setAccessible(true);
            return f.getInt(box);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("cannot read openCount", e);
        }
    }

    /** How many queued block events are at {@code pos}. */
    private static int queued(Setup s, BlockPos pos) {
        int n = 0;
        for (BlockEventData e : ((ScheduledTickLevel) s.level()).localtime$blockEvents()) {
            if (e.pos().equals(pos)) {
                n++;
            }
        }
        return n;
    }

    // ---------------------------------------------------------------------------------------------------------------
    // 7. Torch clock (rule S11)

    /**
     * A wall torch on a block, fed back into that block through two repeaters at delay 2 and redstone dust: a clock of
     * period 20 ticks, three turn-offs per 60 ticks, stable in vanilla. At 4x it makes twelve turn-offs per 60 outer
     * ticks, so with vanilla's game-time window it would burn out after about 40 outer ticks; with the window counted
     * in the field's local steps (S11) it runs exactly as vanilla for 200 local ticks.
     */
    @GameTest(template = "empty", batch = "localtime_sched_torch_fast", timeoutTicks = TIMEOUT)
    public static void torchClockStableInVanillaStaysStableAtFourTimes(GameTestHelper helper) {
        Rig r = new Rig("torch clock");
        for (int x = 0; x <= 3; x++) {
            for (int z = 0; z <= 2; z++) {
                r.put(x, -1, z, STONE);
            }
        }
        r.put(0, 0, 0, STONE); // the torch's block
        r.put(2, 0, 0, repeater(Direction.WEST, 2)); // input from the torch at x = 1
        BlockState dust = Blocks.REDSTONE_WIRE.defaultBlockState();
        r.put(3, 0, 0, dust);
        r.put(3, 0, 1, dust);
        r.put(3, 0, 2, dust);
        r.put(2, 0, 2, dust);
        r.put(1, 0, 2, dust);
        r.put(0, 0, 2, dust);
        r.put(0, 0, 1, repeater(Direction.SOUTH, 2)); // input from z = 2, output into the torch's block
        r.watch(1, 0, 0);
        r.watch(2, 0, 0);
        r.watch(0, 0, 1);
        r.act(0, 1, 0, 0, Blocks.REDSTONE_WALL_TORCH.defaultBlockState()
                .setValue(RedstoneWallTorchBlock.FACING, Direction.EAST));
        r.finalCheck = (s, run) -> {
            int offs = 0;
            BlockState last = null;
            for (int t = 0; t <= run.length; t++) {
                BlockState torch = run.control.get(t).get(0);
                if (last != null && last.getValue(RedstoneTorchBlock.LIT)
                        && !torch.getValue(RedstoneTorchBlock.LIT)) {
                    offs++;
                }
                last = torch;
            }
            s.helper.assertTrue(offs >= 9, "the control torch clock turned off only " + offs + " times");
        };
        compare(helper, FAST, r, 200);
    }

    // ---------------------------------------------------------------------------------------------------------------

    private static BlockState repeater(Direction facing, int delay) {
        return Blocks.REPEATER.defaultBlockState().setValue(RepeaterBlock.FACING, facing)
                .setValue(RepeaterBlock.DELAY, delay);
    }

    /** Builds {@code rig} inside and outside the field, runs it, and compares the two in local ticks. */
    private static void compare(GameTestHelper helper, int rate, Rig rig, int controlTicks) {
        Setup s = new Setup(helper, rate);
        Run run = new Run(s, rig, controlTicks);
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(s.fx.step(s::origins))
                .thenWaitUntil(s::assertTicking)
                .thenExecute(s.fx.step(() -> {
                    run.checkPlacement();
                    s.build(rig, s.inside);
                    s.build(rig, s.control);
                }))
                .thenIdle(4)
                .thenExecute(s.fx.step(run::start))
                .thenWaitUntil(run::assertDone)
                .thenExecute(s.fx.step(run::check))
                .thenExecute(s::cleanup)
                .thenSucceed();
    }

    private interface FinalCheck {
        void check(Setup s, Run run);
    }

    private record Put(BlockPos rel, BlockState state) {
    }

    private record Act(int local, BlockPos rel, BlockState state) {
    }

    /** A machine: blocks to build, positions to watch, and block changes at given local times. */
    private static final class Rig {
        final String name;
        final List<Put> build = new ArrayList<>();
        final List<BlockPos> watched = new ArrayList<>();
        final List<Act> acts = new ArrayList<>();
        FinalCheck finalCheck;

        Rig(String name) {
            this.name = name;
        }

        void put(int x, int y, int z, BlockState state) {
            build.add(new Put(new BlockPos(x, y, z), state));
        }

        void watch(int x, int y, int z) {
            watched.add(new BlockPos(x, y, z));
        }

        void act(int local, int x, int y, int z, BlockState state) {
            acts.add(new Act(local, new BlockPos(x, y, z), state));
        }

        /** Every position the machine can touch, as min and max corners, one block wider on each side. */
        BlockPos[] box() {
            List<BlockPos> all = new ArrayList<>(watched);
            build.forEach(p -> all.add(p.rel()));
            acts.forEach(a -> all.add(a.rel()));
            int x0 = Integer.MAX_VALUE;
            int y0 = Integer.MAX_VALUE;
            int z0 = Integer.MAX_VALUE;
            int x1 = Integer.MIN_VALUE;
            int y1 = Integer.MIN_VALUE;
            int z1 = Integer.MIN_VALUE;
            for (BlockPos p : all) {
                x0 = Math.min(x0, p.getX());
                y0 = Math.min(y0, p.getY());
                z0 = Math.min(z0, p.getZ());
                x1 = Math.max(x1, p.getX());
                y1 = Math.max(y1, p.getY());
                z1 = Math.max(z1, p.getZ());
            }
            return new BlockPos[] {new BlockPos(x0 - 1, y0 - 1, z0 - 1), new BlockPos(x1 + 1, y1 + 1, z1 + 1)};
        }
    }

    /** One comparison run: records both machines at the end of each level tick and applies their block changes. */
    private static final class Run {
        final Setup s;
        final Rig rig;
        final int length;
        /** Inside machine by local time (the field's cumulative steps). */
        final Map<Integer, List<BlockState>> inside = new HashMap<>();
        /** Control machine by game ticks since the start. */
        final List<List<BlockState>> control = new ArrayList<>();
        final List<Integer> stepsSeen = new ArrayList<>();
        int insideLocal;
        int controlLocal;
        int lateSteps;
        boolean finished;

        Run(Setup s, Rig rig, int length) {
            this.s = s;
            this.rig = rig;
            this.length = length;
        }

        void checkPlacement() {
            FieldIndex index = s.fx.index();
            for (BlockPos rel : rig.watched) {
                BlockPos in = s.inside.offset(rel);
                BlockPos out = s.control.offset(rel);
                s.helper.assertTrue(index.resolveBlock(in.getX(), in.getY(), in.getZ()) != null,
                        rig.name + ": " + in + " is not inside the field");
                s.helper.assertTrue(index.resolveBlock(out.getX(), out.getY(), out.getZ()) == null,
                        rig.name + ": control " + out + " is inside a field");
            }
            BlockPos[] box = rig.box();
            s.box(s.inside.offset(box[0]), s.inside.offset(box[1]));
            s.box(s.control.offset(box[0]), s.control.offset(box[1]));
        }

        void start() {
            boolean[] first = {true};
            TickProbe.everyLevelTick(s.level(), true, () -> {
                if (s.done || finished) {
                    return true;
                }
                if (first[0]) {
                    first[0] = false;
                    apply(s.inside, 0, 0);
                    apply(s.control, 0, 0);
                    inside.put(0, snapshot(s.inside));
                    control.add(snapshot(s.control));
                    return false;
                }
                int steps = s.steps();
                if (steps < 0) {
                    throw new IllegalStateException("no field stepper in a recorded tick");
                }
                stepsSeen.add(steps);
                lateSteps += BlockEntityStepper.lateSteps(s.level());
                int before = insideLocal;
                insideLocal += steps;
                controlLocal++;
                if (steps > 0) {
                    apply(s.inside, before + 1, insideLocal);
                }
                apply(s.control, controlLocal, controlLocal);
                List<BlockState> in = snapshot(s.inside);
                List<BlockState> known = inside.get(insideLocal);
                if (known == null) {
                    inside.put(insideLocal, in);
                } else if (!known.equals(in)) {
                    throw new IllegalStateException(rig.name + ": inside changed on a tick without a step, local "
                            + insideLocal + ": " + known + " -> " + in);
                }
                control.add(snapshot(s.control));
                if (controlLocal >= length && insideLocal >= length) {
                    finished = true;
                    return true;
                }
                return false;
            });
        }

        /** Applies the block changes due at local times {@code from..to}; a change skipped over is an error. */
        private void apply(BlockPos origin, int from, int to) {
            for (Act a : rig.acts) {
                if (a.local() >= from && a.local() < to) {
                    throw new IllegalStateException(rig.name + ": local time " + a.local() + " was skipped");
                }
                if (a.local() == to) {
                    s.level().setBlock(origin.offset(a.rel()), a.state(), Block.UPDATE_ALL);
                }
            }
        }

        private List<BlockState> snapshot(BlockPos origin) {
            List<BlockState> out = new ArrayList<>(rig.watched.size());
            for (BlockPos rel : rig.watched) {
                out.add(s.level().getBlockState(origin.offset(rel)));
            }
            return out;
        }

        void assertDone() {
            s.assertProbe();
            if (!finished) {
                throw new GameTestAssertException("recorded " + control.size() + " of " + (length + 1));
            }
        }

        void check() {
            int compared = 0;
            for (Map.Entry<Integer, List<BlockState>> e : inside.entrySet()) {
                int t = e.getKey();
                if (t > length) {
                    continue;
                }
                List<BlockState> in = e.getValue();
                List<BlockState> ctl = control.get(t);
                for (int i = 0; i < in.size(); i++) {
                    if (in.get(i) != ctl.get(i)) {
                        throw new GameTestAssertException(rig.name + " differs after " + t + " local ticks at "
                                + rig.watched.get(i) + ": inside " + in.get(i) + ", vanilla " + ctl.get(i)
                                + " (steps per tick " + stepsSeen + ")");
                    }
                }
                compared++;
            }
            s.helper.assertTrue(compared >= length / 4 + 1, rig.name + ": only " + compared + " local times compared");
            boolean changed = false;
            for (int t = 1; t < control.size(); t++) {
                changed |= !control.get(t).equals(control.get(0));
            }
            s.helper.assertTrue(changed, rig.name + ": the control machine never changed");
            LocalTime.LOGGER.info("W4c {}: {} local times compared, steps {}", rig.name, compared, stepsSeen);
            if (rig.finalCheck != null) {
                rig.finalCheck.check(s, this);
            }
        }
    }

    /** One test's fixture: the shared {@link TestFixture}, the owner with an active field, the two origins, blocks. */
    private static final class Setup {
        final GameTestHelper helper;
        final TestFixture fx;
        final ServerPlayer owner;
        final List<BlockPos[]> boxes = new ArrayList<>();
        BlockPos inside;
        BlockPos control;
        Vec3 centre;
        boolean done;

        Setup(GameTestHelper helper, int rate) {
            this.helper = helper;
            // Registered before the fixture's own listener: removes the machines on every outcome.
            helper.testInfo.addListener(new GameTestListener() {
                @Override
                public void testStructureLoaded(GameTestInfo testInfo) {
                }

                @Override
                public void testPassed(GameTestInfo test, GameTestRunner runner) {
                    cleanupOwn();
                }

                @Override
                public void testFailed(GameTestInfo test, GameTestRunner runner) {
                    cleanupOwn();
                }

                @Override
                public void testAddedForRerun(GameTestInfo oldTest, GameTestInfo newTest, GameTestRunner runner) {
                }
            });
            this.fx = new TestFixture(helper);
            this.owner = fx.player(true);
            helper.assertValueEqual(fx.manager.activate(owner, rate), ActivationResult.ACTIVATED, "activation");
        }

        ServerLevel level() {
            return helper.getLevel();
        }

        /** The machines' origins: four blocks west of the field centre, and far east of it; force-loads the chunks. */
        void origins() {
            FieldIndex index = fx.index();
            helper.assertValueEqual(index.size(), 1, "fields in the index");
            Field f = index.fields().get(0);
            centre = new Vec3(f.x(), f.y(), f.z());
            inside = BlockPos.containing(centre.x - 4, centre.y + HEIGHT, centre.z);
            control = inside.offset(2 * ServerConfig.radius() + 12, 0, 0);
            fx.forceChunksAround(centre, 2 * ServerConfig.radius() + 30);
        }

        void assertTicking() {
            for (BlockPos p : new BlockPos[] {inside, control, inside.offset(-4, 0, 0), control.offset(12, 0, 0)}) {
                helper.assertTrue(level().shouldTickBlocksAt(p) && level().isPositionEntityTicking(p),
                        "waiting for ticking chunks at " + p);
            }
        }

        /** Field steps this tick ({@code RandomTickStepper.fieldSteps}); -1 without a stepper. */
        int steps() {
            FieldIndex index = fx.index();
            return index.isEmpty() ? -1 : RandomTickStepper.fieldSteps(level(), index.fields().get(0));
        }

        /** Records a box to clear on cleanup; every block in it must be air now. */
        void box(BlockPos min, BlockPos max) {
            for (BlockPos p : BlockPos.betweenClosed(min, max)) {
                BlockState st = level().getBlockState(p);
                if (!st.isAir() && !boxed(p)) {
                    throw new IllegalStateException("test position " + p + " is not air: " + st);
                }
            }
            boxes.add(new BlockPos[] {min.immutable(), max.immutable()});
        }

        private boolean boxed(BlockPos p) {
            for (BlockPos[] b : boxes) {
                if (new AABB(b[0].getX(), b[0].getY(), b[0].getZ(), b[1].getX() + 1, b[1].getY() + 1, b[1].getZ() + 1)
                        .contains(Vec3.atCenterOf(p))) {
                    return true;
                }
            }
            return false;
        }

        void build(Rig rig, BlockPos origin) {
            for (Put p : rig.build) {
                level().setBlock(origin.offset(p.rel()), p.state(), Block.UPDATE_ALL);
            }
        }

        /** Places one block at an air position, cleared on cleanup. */
        void place(BlockPos pos, BlockState state) {
            if (!boxed(pos)) {
                box(pos, pos);
            }
            level().setBlock(pos, state, Block.UPDATE_ALL);
        }

        void press(BlockPos pos) {
            BlockState st = level().getBlockState(pos);
            ((ButtonBlock) st.getBlock()).press(st, level(), pos, null);
        }

        boolean pressed(BlockPos pos) {
            return level().getBlockState(pos).getValue(ButtonBlock.POWERED);
        }

        void assertProbe() {
            Throwable e = TickProbe.takeError();
            if (e != null) {
                throw new GameTestAssertException("probe failed: " + e);
            }
        }

        void cleanup() {
            cleanupOwn();
            fx.cleanup();
        }

        private void cleanupOwn() {
            done = true;
            for (BlockPos[] b : boxes) {
                for (BlockPos p : BlockPos.betweenClosed(b[0], b[1])) {
                    level().setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
                AABB box = new AABB(b[0].getX(), b[0].getY(), b[0].getZ(), b[1].getX() + 1, b[1].getY() + 1,
                        b[1].getZ() + 1).inflate(2.0);
                for (Entity e : level().getEntitiesOfClass(Entity.class, box, e -> e instanceof ItemEntity)) {
                    e.discard();
                }
            }
            boxes.clear();
        }
    }
}
