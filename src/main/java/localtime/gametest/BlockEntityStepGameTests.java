package localtime.gametest;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import localtime.LocalTime;
import localtime.config.ServerConfig;
import localtime.field.ActivationResult;
import localtime.field.Field;
import localtime.field.FieldIndex;
import localtime.step.BlockEntityStepper;
import localtime.step.LevelStepper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestListener;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * GameTests for unit W4a: server-side stepping of block entities inside a field.
 *
 * <p>Steps are counted with {@link BlockEntityStepper#setObserver}, which is called once per block-entity step (round
 * one and every extra step) while a field is active in the level; counts are sampled at the end of level ticks
 * ({@code LevelTickEvent.Post}, see {@link TickProbe}), so a window of {@code n} samples spans exactly {@code n} level
 * ticks. Machines are compared against an identical control outside the field (Local-Time.md, page 6).
 *
 * <p>Blocks are placed in the air three blocks above the field owner's feet (and the same height outside the field)
 * and removed, with their contents cleared, on every outcome. Each test has its own batch: fields are per dimension.
 */
@GameTestHolder(LocalTime.MODID)
@PrefixGameTestTemplate(false)
public final class BlockEntityStepGameTests {
    private static final int QUARTER = 1; // 1/4x
    private static final int FAST = 16; // 4x
    private static final int TIMEOUT = 1200;
    private static final int HEIGHT = 3;

    private BlockEntityStepGameTests() {
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Step counts

    /** Page 6, "Clock and boundary": over 80 ticks a block entity at 1/4x steps 20 times; one outside steps 80. */
    @GameTest(template = "empty", batch = "localtime_be_quarter", timeoutTicks = TIMEOUT)
    public static void quarterSpeedBlockEntityStepsTwentyInEighty(GameTestHelper helper) {
        Setup s = new Setup(helper, QUARTER);
        BlockPos[] p = new BlockPos[2];
        BlockEntity[] be = new BlockEntity[2];
        Window[] w = new Window[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(s.fx.step(() -> {
                    Vec3 c = s.centre();
                    p[0] = at(c, 2, 0);
                    p[1] = at(c, ServerConfig.radius() + 6, 0);
                }))
                .thenWaitUntil(() -> s.assertTicking(p))
                .thenExecute(s.fx.step(() -> {
                    be[0] = s.blocks.place(p[0], Blocks.FURNACE.defaultBlockState());
                    be[1] = s.blocks.place(p[1], Blocks.FURNACE.defaultBlockState());
                }))
                .thenIdle(2)
                .thenExecute(s.fx.step(() -> w[0] = Window.start(s, 80, be)))
                .thenWaitUntil(() -> Window.assertDone(helper, w[0]))
                .thenExecute(s.fx.step(() -> {
                    helper.assertValueEqual(w[0].total(0), 20, "steps inside at 1/4x over 80 ticks");
                    helper.assertValueEqual(w[0].total(1), 80, "steps outside over 80 ticks");
                    for (int i = 0; i < 80; i++) {
                        int d = w[0].delta(i, 0);
                        helper.assertTrue(d == 0 || d == 1, "per-tick steps at 1/4x must be 0 or 1, got " + d);
                        helper.assertValueEqual(w[0].delta(i, 1), 1, "steps outside in tick " + i);
                    }
                    for (int i = 0; i + 4 <= 80; i++) {
                        int window = w[0].delta(i, 0) + w[0].delta(i + 1, 0) + w[0].delta(i + 2, 0)
                                + w[0].delta(i + 3, 0);
                        helper.assertValueEqual(window, 1, "steps in ticks " + i + " to " + (i + 3));
                    }
                }))
                .thenExecute(s::cleanup)
                .thenSucceed();
    }

    /** Page 6, "Clock and boundary": over 80 ticks a block entity at 4x steps 320 times; one outside steps 80. */
    @GameTest(template = "empty", batch = "localtime_be_fast", timeoutTicks = TIMEOUT)
    public static void fourTimesBlockEntityStepsThreeHundredTwentyInEighty(GameTestHelper helper) {
        Setup s = new Setup(helper, FAST);
        BlockPos[] p = new BlockPos[2];
        BlockEntity[] be = new BlockEntity[2];
        Window[] w = new Window[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(s.fx.step(() -> {
                    Vec3 c = s.centre();
                    p[0] = at(c, 2, 0);
                    p[1] = at(c, ServerConfig.radius() + 6, 0);
                }))
                .thenWaitUntil(() -> s.assertTicking(p))
                .thenExecute(s.fx.step(() -> {
                    be[0] = s.blocks.place(p[0], Blocks.FURNACE.defaultBlockState());
                    be[1] = s.blocks.place(p[1], Blocks.FURNACE.defaultBlockState());
                }))
                .thenIdle(2)
                .thenExecute(s.fx.step(() -> w[0] = Window.start(s, 80, be)))
                .thenWaitUntil(() -> Window.assertDone(helper, w[0]))
                .thenExecute(s.fx.step(() -> {
                    helper.assertValueEqual(w[0].total(0), 320, "steps inside at 4x over 80 ticks");
                    helper.assertValueEqual(w[0].total(1), 80, "steps outside over 80 ticks");
                    for (int i = 0; i < 80; i++) {
                        helper.assertValueEqual(w[0].delta(i, 0), 4, "steps inside in tick " + i);
                        helper.assertValueEqual(w[0].delta(i, 1), 1, "steps outside in tick " + i);
                    }
                }))
                .thenExecute(s::cleanup)
                .thenSucceed();
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Furnace

    /**
     * A furnace in a 4x field and an identical control outside are loaded with the same input and fuel at the end of
     * the same tick. After 100 ticks the inside furnace has made four times the control's cooking and fuel progress,
     * and its whole state (fuel left, burn time, cook time, input, output) equals the control's after 400 ticks.
     */
    @GameTest(template = "empty", batch = "localtime_be_furnace_fast", timeoutTicks = TIMEOUT)
    public static void furnaceAtFourTimesMatchesControlRunFourTimesAsLong(GameTestHelper helper) {
        furnaceAgainstControl(helper, FAST, 100, 400);
    }

    /** The same at 1/4x: the inside furnace after 400 ticks equals the control after 100. */
    @GameTest(template = "empty", batch = "localtime_be_furnace_quarter", timeoutTicks = TIMEOUT)
    public static void furnaceAtQuarterSpeedMatchesControlRunAQuarterAsLong(GameTestHelper helper) {
        furnaceAgainstControl(helper, QUARTER, 400, 100);
    }

    private static void furnaceAgainstControl(GameTestHelper helper, int rate, int insideTicks, int controlTicks) {
        Setup s = new Setup(helper, rate);
        BlockPos[] p = new BlockPos[2];
        AbstractFurnaceBlockEntity[] f = new AbstractFurnaceBlockEntity[2];
        FurnaceState[] inside = new FurnaceState[1];
        FurnaceState[] controlSame = new FurnaceState[1]; // control after insideTicks
        FurnaceState[] controlEquivalent = new FurnaceState[1]; // control after controlTicks
        int last = Math.max(insideTicks, controlTicks);
        boolean[] done = new boolean[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(s.fx.step(() -> {
                    Vec3 c = s.centre();
                    p[0] = at(c, 2, 0);
                    p[1] = at(c, ServerConfig.radius() + 6, 0);
                }))
                .thenWaitUntil(() -> s.assertTicking(p))
                .thenExecute(s.fx.step(() -> {
                    f[0] = (AbstractFurnaceBlockEntity) s.blocks.place(p[0], Blocks.FURNACE.defaultBlockState());
                    f[1] = (AbstractFurnaceBlockEntity) s.blocks.place(p[1], Blocks.FURNACE.defaultBlockState());
                }))
                .thenIdle(2)
                .thenExecute(s.fx.step(() -> {
                    int[] k = {0};
                    TickProbe.everyLevelTick(s.level(), true, () -> {
                        if (k[0] == 0) {
                            for (AbstractFurnaceBlockEntity furnace : f) {
                                furnace.setItem(0, new ItemStack(Items.COBBLESTONE, 16));
                                furnace.setItem(1, new ItemStack(Items.COAL, 4));
                            }
                        }
                        if (k[0] == insideTicks) {
                            inside[0] = FurnaceState.of(f[0]);
                            controlSame[0] = FurnaceState.of(f[1]);
                        }
                        if (k[0] == controlTicks) {
                            controlEquivalent[0] = FurnaceState.of(f[1]);
                        }
                        if (k[0] == last) {
                            done[0] = true;
                            return true;
                        }
                        k[0]++;
                        return false;
                    });
                }))
                .thenWaitUntil(() -> helper.assertTrue(done[0], "waiting for the furnaces"))
                .thenExecute(s.fx.step(() -> {
                    helper.assertTrue(TickProbe.takeError() == null, "probe task failed");
                    helper.assertValueEqual(inside[0], controlEquivalent[0],
                            "inside furnace after " + insideTicks + " ticks vs control after " + controlTicks);
                    // Cooking and fuel progress in the same number of outer ticks, inside vs control.
                    int in = inside[0].cookProgress();
                    int out = controlSame[0].cookProgress();
                    int inFuel = inside[0].burnSteps();
                    int outFuel = controlSame[0].burnSteps();
                    if (rate == FAST) {
                        helper.assertValueEqual(in, 4 * out, "cooking progress inside vs 4 x control");
                        helper.assertValueEqual(inFuel, 4 * outFuel, "fuel burnt inside vs 4 x control");
                    } else {
                        helper.assertValueEqual(4 * in, out, "4 x cooking progress inside vs control");
                        helper.assertValueEqual(4 * inFuel, outFuel, "4 x fuel burnt inside vs control");
                    }
                    helper.assertTrue(in > 0 && out > 0, "both furnaces cooked: " + in + ", " + out);
                }))
                .thenExecute(s::cleanup)
                .thenSucceed();
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Hopper

    /**
     * Hopper chains (hopper, hopper, chest) in a 4x field after 30 ticks equal identical control chains outside after
     * 120 ticks: the same items in every container and the same transfer cooldowns. No item is lost or made, and the
     * inside chains have moved more than the controls in the same 30 ticks.
     *
     * <p>The first hopper of each chain starts with transfer cooldown 2, so its pushes fall on the second step of an
     * outer tick (round 2): that is where the cooldown synchronisation between chained hoppers must compare rounds,
     * not game time (with cooldown 0 at 4x every push would fall on round 1). Chain A places the pushing hopper first
     * in vanilla's ticker order, so the receiver has not yet taken the current round when the item arrives (vanilla
     * gives 8); chain B places the receiver first, so it has (vanilla gives 7).
     */
    @GameTest(template = "empty", batch = "localtime_be_hopper", timeoutTicks = TIMEOUT)
    public static void hopperChainAtFourTimesMatchesControlRunFourTimesAsLong(GameTestHelper helper) {
        Setup s = new Setup(helper, FAST);
        // Chains: 0 = inside A, 1 = inside B, 2 = control A, 3 = control B; each is pusher, receiver, chest.
        BlockPos[][] p = new BlockPos[4][3];
        Container[][] box = new Container[4][3];
        ChainState[][] state = new ChainState[4][2]; // [chain][0 = after n ticks, 1 = after 4n ticks]
        boolean[] done = new boolean[1];
        int n = 30;
        int total = 20;
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(s.fx.step(() -> {
                    Vec3 c = s.centre();
                    int out = ServerConfig.radius() + 6;
                    for (int i = 0; i < 3; i++) {
                        p[0][i] = at(c, 1 + i, 0);
                        p[1][i] = at(c, 1 + i, 2);
                        p[2][i] = at(c, out + i, 0);
                        p[3][i] = at(c, out + i, 2);
                    }
                }))
                .thenWaitUntil(() -> {
                    for (BlockPos[] chain : p) {
                        s.assertTicking(chain);
                    }
                })
                .thenExecute(s.fx.step(() -> {
                    // Same placement order inside and outside, so vanilla's ticker order is the same.
                    for (int chain = 0; chain < 4; chain++) {
                        boolean receiverFirst = chain % 2 == 1;
                        if (receiverFirst) {
                            box[chain][1] = (Container) s.blocks.place(p[chain][1], hopper(Direction.EAST));
                        }
                        box[chain][0] = (Container) s.blocks.place(p[chain][0], hopper(Direction.EAST));
                        if (!receiverFirst) {
                            box[chain][1] = (Container) s.blocks.place(p[chain][1], hopper(Direction.EAST));
                        }
                        box[chain][2] = (Container) s.blocks.place(p[chain][2], Blocks.CHEST.defaultBlockState());
                    }
                }))
                .thenIdle(2)
                .thenExecute(s.fx.step(() -> {
                    int[] k = {0};
                    TickProbe.everyLevelTick(s.level(), true, () -> {
                        for (int chain = 0; chain < 4; chain++) {
                            if (k[0] == 0) {
                                box[chain][0].setItem(0, new ItemStack(Items.COBBLESTONE, total));
                                ((HopperBlockEntity) box[chain][0]).setCooldown(2);
                            }
                            if (k[0] == n) {
                                state[chain][0] = ChainState.of(box[chain]);
                            }
                            if (k[0] == 4 * n) {
                                state[chain][1] = ChainState.of(box[chain]);
                            }
                        }
                        if (k[0] == 4 * n) {
                            done[0] = true;
                            return true;
                        }
                        k[0]++;
                        return false;
                    });
                }))
                .thenWaitUntil(() -> helper.assertTrue(done[0], "waiting for the hopper chains"))
                .thenExecute(s.fx.step(() -> {
                    helper.assertTrue(TickProbe.takeError() == null, "probe task failed");
                    for (int chain = 0; chain < 2; chain++) {
                        String name = chain == 0 ? "chain A" : "chain B";
                        ChainState inside = state[chain][0];
                        ChainState controlSame = state[chain + 2][0];
                        ChainState controlEquivalent = state[chain + 2][1];
                        helper.assertValueEqual(inside, controlEquivalent,
                                name + " inside after " + n + " ticks vs control after " + (4 * n));
                        helper.assertValueEqual(inside.total(), total, name + ": items in the inside chain");
                        helper.assertValueEqual(controlSame.total(), total, name + ": items in the control chain");
                        helper.assertValueEqual(controlEquivalent.total(), total, name + ": items in the control later");
                        helper.assertTrue(inside.chest() > controlSame.chest(),
                                name + " inside moved more in the same ticks: " + inside + " vs " + controlSame);
                        helper.assertTrue(inside.chest() > 0 && inside.chest() < total,
                                name + " inside is mid-transfer: " + inside);
                    }
                }))
                .thenExecute(s::cleanup)
                .thenSucceed();
    }

    /** A fast hopper stops when its destination is full: exactly the free room is filled, nothing is lost or made. */
    @GameTest(template = "empty", batch = "localtime_be_hopper_full", timeoutTicks = TIMEOUT)
    public static void fastHopperStopsWhenDestinationIsFull(GameTestHelper helper) {
        Setup s = new Setup(helper, FAST);
        BlockPos[] p = new BlockPos[2];
        Container[] box = new Container[2];
        Window[] w = new Window[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(s.fx.step(() -> {
                    Vec3 c = s.centre();
                    p[0] = at(c, 1, 0);
                    p[1] = at(c, 2, 0);
                }))
                .thenWaitUntil(() -> s.assertTicking(p))
                .thenExecute(s.fx.step(() -> {
                    box[0] = (Container) s.blocks.place(p[0], hopper(Direction.EAST));
                    box[1] = (Container) s.blocks.place(p[1], Blocks.CHEST.defaultBlockState());
                    for (int i = 0; i < box[1].getContainerSize() - 1; i++) {
                        box[1].setItem(i, new ItemStack(Items.DIRT, 64));
                    }
                    box[1].setItem(box[1].getContainerSize() - 1, new ItemStack(Items.COBBLESTONE, 61));
                    box[0].setItem(0, new ItemStack(Items.COBBLESTONE, 10));
                    w[0] = Window.start(s, 40, (BlockEntity) box[0]);
                }))
                .thenWaitUntil(() -> Window.assertDone(helper, w[0]))
                .thenExecute(s.fx.step(() -> {
                    helper.assertValueEqual(w[0].total(0), 160, "hopper steps at 4x over 40 ticks");
                    helper.assertValueEqual(count(box[0], Items.COBBLESTONE), 7, "cobblestone left in the hopper");
                    helper.assertValueEqual(count(box[1], Items.COBBLESTONE), 64, "cobblestone in the full chest");
                    helper.assertValueEqual(count(box[1], Items.DIRT), 64 * (box[1].getContainerSize() - 1),
                            "dirt in the chest");
                }))
                .thenExecute(s::cleanup)
                .thenSucceed();
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Boundary

    /** Block centre just inside the radius is affected; the neighbouring block, centre just outside, is not. */
    @GameTest(template = "empty", batch = "localtime_be_boundary", timeoutTicks = TIMEOUT)
    public static void boundaryIsExactAtBlockCentres(GameTestHelper helper) {
        Setup s = new Setup(helper, FAST);
        BlockPos[] p = new BlockPos[2];
        BlockEntity[] be = new BlockEntity[2];
        Window[] w = new Window[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(s.fx.step(() -> {
                    s.centre();
                    BlockPos[] pair = s.boundaryPair();
                    p[0] = pair[0];
                    p[1] = pair[1];
                }))
                .thenWaitUntil(() -> s.assertTicking(p))
                .thenExecute(s.fx.step(() -> {
                    be[0] = s.blocks.place(p[0], Blocks.FURNACE.defaultBlockState());
                    be[1] = s.blocks.place(p[1], Blocks.FURNACE.defaultBlockState());
                }))
                .thenIdle(2)
                .thenExecute(s.fx.step(() -> w[0] = Window.start(s, 10, be)))
                .thenWaitUntil(() -> Window.assertDone(helper, w[0]))
                .thenExecute(s.fx.step(() -> {
                    helper.assertValueEqual(w[0].total(0), 40, "block centre just inside");
                    helper.assertValueEqual(w[0].total(1), 10, "block centre just outside");
                }))
                .thenExecute(s::cleanup)
                .thenSucceed();
    }

    /**
     * Boundary rule: a fast hopper just inside the field pushes into a hopper just outside, which pushes into a chest.
     * The inside hopper moves items at its local rate; the outside hopper keeps one step per tick and its own cooldown.
     */
    @GameTest(template = "empty", batch = "localtime_be_boundary_feed", timeoutTicks = TIMEOUT)
    public static void fastHopperFeedsOutsideContainerWithoutSpeedingItUp(GameTestHelper helper) {
        Setup s = new Setup(helper, FAST);
        BlockPos[] p = new BlockPos[3];
        Container[] box = new Container[3];
        Window[] w = new Window[1];
        int total = 20;
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(s.fx.step(() -> {
                    s.centre();
                    BlockPos[] pair = s.boundaryPair();
                    p[0] = pair[0];
                    p[1] = pair[1];
                    p[2] = pair[1].east();
                }))
                .thenWaitUntil(() -> s.assertTicking(p))
                .thenExecute(s.fx.step(() -> {
                    box[0] = (Container) s.blocks.place(p[0], hopper(Direction.EAST));
                    box[1] = (Container) s.blocks.place(p[1], hopper(Direction.EAST));
                    box[2] = (Container) s.blocks.place(p[2], Blocks.CHEST.defaultBlockState());
                }))
                .thenIdle(2)
                .thenExecute(s.fx.step(() -> {
                    box[0].setItem(0, new ItemStack(Items.COBBLESTONE, total));
                    w[0] = Window.start(s, 40, (BlockEntity) box[0], (BlockEntity) box[1]);
                }))
                .thenWaitUntil(() -> Window.assertDone(helper, w[0]))
                .thenExecute(s.fx.step(() -> {
                    helper.assertValueEqual(w[0].total(0), 160, "inside hopper steps over 40 ticks");
                    helper.assertValueEqual(w[0].total(1), 40, "outside hopper steps over 40 ticks");
                    int left = count(box[0], Items.COBBLESTONE);
                    int middle = count(box[1], Items.COBBLESTONE);
                    int chest = count(box[2], Items.COBBLESTONE);
                    helper.assertValueEqual(left + middle + chest, total, "items in the three containers");
                    // The inside hopper pushes one item per 8 local steps (2 ticks); far more than an outside one could.
                    helper.assertTrue(total - left > 10, "inside hopper pushed at its local rate: " + (total - left));
                    // The outside hopper passes on at most one item per 8 ordinary ticks.
                    helper.assertTrue(chest >= 4 && chest <= 6, "outside hopper kept its own rate: " + chest);
                }))
                .thenExecute(s::cleanup)
                .thenSucceed();
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Stale tickers

    /**
     * Three furnaces are removed or replaced in the middle of an outer tick by another block entity's step (at that
     * block entity's round 2, after the victim's round 2): removed by breaking the block, replaced by placing a new
     * furnace block, and replaced in place by a new block entity on the same live wrapper. None of the stale tickers
     * takes a further step that tick; the new block entities take none that tick (new tickers wait) and four the next;
     * nothing throws.
     */
    @GameTest(template = "empty", batch = "localtime_be_stale", timeoutTicks = TIMEOUT)
    public static void removedOrReplacedTickerTakesNoFurtherSteps(GameTestHelper helper) {
        Setup s = new Setup(helper, FAST);
        BlockPos[] p = new BlockPos[6];
        BlockEntity[] be = new BlockEntity[6];
        BlockEntity[] fresh = new BlockEntity[2];
        int[][] counts = new int[2][];
        Throwable[] failure = new Throwable[1];
        boolean[] done = new boolean[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(s.fx.step(() -> {
                    Vec3 c = s.centre();
                    for (int i = 0; i < 6; i++) {
                        p[i] = at(c, 1 + i, 1);
                    }
                }))
                .thenWaitUntil(() -> s.assertTicking(p))
                .thenExecute(s.fx.step(() -> {
                    // Victims first, so each victim is earlier than its trigger in vanilla's ticker order.
                    for (int i = 0; i < 6; i++) {
                        be[i] = s.blocks.place(p[i], Blocks.FURNACE.defaultBlockState());
                    }
                }))
                .thenIdle(2)
                .thenExecute(s.fx.step(() -> {
                    ServerLevel level = s.level();
                    int[] start = new int[6];
                    boolean[] fired = new boolean[3];
                    int[] ticks = {0};
                    // At the start of the next tick (after the snapshot), arm the triggers.
                    TickProbe.everyLevelTick(level, false, () -> {
                        for (int i = 0; i < 6; i++) {
                            start[i] = s.counter.count(be[i]);
                        }
                        s.counter.after = stepped -> {
                            try {
                                for (int pair = 0; pair < 3; pair++) {
                                    BlockEntity trigger = be[3 + pair];
                                    if (stepped == trigger && !fired[pair]
                                            && s.counter.count(trigger) - start[3 + pair] == 2) {
                                        fired[pair] = true;
                                        act(level, pair, p[pair], fresh);
                                    }
                                }
                            } catch (RuntimeException | Error e) {
                                if (failure[0] == null) {
                                    failure[0] = e;
                                }
                            }
                        };
                        return true;
                    });
                    TickProbe.everyLevelTick(level, true, () -> {
                        ticks[0]++;
                        int[] row = new int[8];
                        for (int i = 0; i < 6; i++) {
                            row[i] = s.counter.count(be[i]) - start[i];
                            start[i] = s.counter.count(be[i]);
                        }
                        row[6] = fresh[0] == null ? -1 : s.counter.count(fresh[0]);
                        row[7] = fresh[1] == null ? -1 : s.counter.count(fresh[1]);
                        counts[ticks[0] - 1] = row;
                        if (ticks[0] == 1) {
                            s.counter.after = null;
                            return false;
                        }
                        done[0] = true;
                        return true;
                    });
                }))
                .thenWaitUntil(() -> helper.assertTrue(done[0], "waiting for the stale-ticker ticks"))
                .thenExecute(s.fx.step(() -> {
                    helper.assertTrue(failure[0] == null, "trigger failed: " + failure[0]);
                    helper.assertTrue(TickProbe.takeError() == null, "probe task failed");
                    int[] first = counts[0];
                    int[] second = counts[1];
                    helper.assertValueEqual(first[0], 2, "removed furnace's steps in the tick it was broken");
                    helper.assertValueEqual(first[1], 2, "replaced furnace's steps in the tick it was replaced");
                    helper.assertValueEqual(first[2], 2, "furnace replaced in place: old block entity's steps");
                    for (int i = 3; i < 6; i++) {
                        helper.assertValueEqual(first[i], 4, "trigger " + (i - 3) + " steps");
                        helper.assertValueEqual(second[i], 4, "trigger " + (i - 3) + " steps in the next tick");
                    }
                    helper.assertValueEqual(first[6], 0, "new furnace block's steps in the tick it was placed");
                    helper.assertValueEqual(first[7], 0, "new in-place block entity's steps in that tick");
                    helper.assertValueEqual(second[6], 4, "new furnace block's steps (cumulative) after the next tick");
                    helper.assertValueEqual(second[7], 4, "new in-place block entity's steps after the next tick");
                    helper.assertValueEqual(second[0], 0, "removed furnace in the next tick");
                    helper.assertValueEqual(second[1], 0, "replaced furnace in the next tick");
                    helper.assertValueEqual(second[2], 0, "replaced-in-place block entity in the next tick");
                    helper.assertTrue(s.level().getBlockState(p[0]).isAir(), "victim 0 was broken");
                    helper.assertTrue(s.level().getBlockEntity(p[1]) == fresh[0], "victim 1 is the new furnace");
                    helper.assertTrue(s.level().getBlockEntity(p[2]) == fresh[1], "victim 2 has the new entity");
                }))
                .thenExecute(s::cleanup)
                .thenSucceed();
    }

    private static void act(ServerLevel level, int pair, BlockPos victim, BlockEntity[] fresh) {
        switch (pair) {
            case 0 -> level.removeBlock(victim, false);
            case 1 -> {
                level.removeBlock(victim, false);
                level.setBlock(victim, Blocks.FURNACE.defaultBlockState(), Block.UPDATE_ALL);
                fresh[0] = level.getBlockEntity(victim);
            }
            default -> {
                BlockState state = level.getBlockState(victim);
                FurnaceBlockEntity replacement = new FurnaceBlockEntity(victim, state);
                level.setBlockEntity(replacement);
                fresh[1] = replacement;
            }
        }
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Interleaving

    /**
     * Within one outer tick in a 4x field, a pig and two furnaces step in rounds: P F1 F2, P F1 F2, ... Entities step
     * before block entities within a round, and block entities keep vanilla's round-one order.
     */
    @GameTest(template = "empty", batch = "localtime_be_interleave", timeoutTicks = TIMEOUT)
    public static void blockEntitiesStepInRoundsAfterEntities(GameTestHelper helper) {
        Setup s = new Setup(helper, FAST);
        BlockPos[] p = new BlockPos[2];
        BlockEntity[] be = new BlockEntity[2];
        Entity[] pig = new Entity[1];
        List<List<Object>> ticks = new ArrayList<>();
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(s.fx.step(() -> {
                    Vec3 c = s.centre();
                    p[0] = at(c, 2, 0);
                    p[1] = at(c, -2, 0);
                    pig[0] = pig(s.fx, c.add(0, HEIGHT, 2.5));
                }))
                .thenWaitUntil(() -> {
                    s.assertTicking(p);
                    s.fx.assertEntityTicking(pig);
                })
                .thenExecute(s.fx.step(() -> {
                    be[0] = s.blocks.place(p[0], Blocks.FURNACE.defaultBlockState());
                    be[1] = s.blocks.place(p[1], Blocks.FURNACE.defaultBlockState());
                }))
                .thenIdle(2)
                .thenExecute(s.fx.step(() -> {
                    s.counter.watchSequence(pig[0], be[0], be[1]);
                    TickProbe.everyLevelTick(s.level(), true, () -> {
                        ticks.add(s.counter.takeSequence());
                        return ticks.size() == 4; // the first sample may be partial; the next three are whole ticks
                    });
                }))
                .thenWaitUntil(() -> helper.assertTrue(ticks.size() == 4, "waiting for the ticks"))
                .thenExecute(s.fx.step(() -> {
                    List<Object> expected = new ArrayList<>();
                    for (int round = 0; round < 4; round++) {
                        expected.add(pig[0]);
                        expected.add(be[0]);
                        expected.add(be[1]);
                    }
                    for (int t = 1; t < 4; t++) {
                        helper.assertTrue(ticks.get(t).equals(expected), "tick " + t + " order: "
                                + names(ticks.get(t), pig[0], be[0], be[1]));
                    }
                }))
                .thenExecute(s::cleanup)
                .thenSucceed();
    }

    // ---------------------------------------------------------------------------------------------------------------
    // New tickers, exit, freeze

    /**
     * A furnace placed inside a 4x field at the start of a tick (after the snapshot, before the block entities tick)
     * takes one step in that tick and four in the next.
     */
    @GameTest(template = "empty", batch = "localtime_be_newcomer", timeoutTicks = TIMEOUT)
    public static void newTickerWaitsUntilTheNextTick(GameTestHelper helper) {
        Setup s = new Setup(helper, FAST);
        BlockPos[] p = new BlockPos[1];
        BlockEntity[] be = new BlockEntity[1];
        int[] seen = {-1, -1};
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(s.fx.step(() -> p[0] = at(s.centre(), 2, 0)))
                .thenWaitUntil(() -> s.assertTicking(p))
                .thenExecute(s.fx.step(() -> {
                    TickProbe.everyLevelTick(s.level(), false, () -> {
                        be[0] = s.blocks.place(p[0], Blocks.FURNACE.defaultBlockState());
                        return true;
                    });
                    int[] calls = {0};
                    TickProbe.everyLevelTick(s.level(), true, () -> {
                        seen[calls[0]] = s.counter.count(be[0]);
                        calls[0]++;
                        return calls[0] == 2;
                    });
                }))
                .thenWaitUntil(() -> helper.assertTrue(seen[1] >= 0, "waiting for two ticks"))
                .thenExecute(s.fx.step(() -> {
                    helper.assertTrue(TickProbe.takeError() == null, "probe task failed");
                    helper.assertValueEqual(seen[0], 1, "new furnace's steps in the tick it was placed");
                    helper.assertValueEqual(seen[1] - seen[0], 4, "its steps in the next tick");
                }))
                .thenExecute(s::cleanup)
                .thenSucceed();
    }

    /** After the field is turned off, a block entity is back to exactly one step per tick and no clock remains. */
    @GameTest(template = "empty", batch = "localtime_be_exit", timeoutTicks = TIMEOUT)
    public static void turningTheFieldOffRestoresOneStepPerTick(GameTestHelper helper) {
        Setup s = new Setup(helper, FAST);
        BlockPos[] p = new BlockPos[1];
        BlockEntity[] be = new BlockEntity[1];
        Window[] w = new Window[2];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(s.fx.step(() -> p[0] = at(s.centre(), 2, 0)))
                .thenWaitUntil(() -> s.assertTicking(p))
                .thenExecute(s.fx.step(() -> be[0] = s.blocks.place(p[0], Blocks.FURNACE.defaultBlockState())))
                .thenIdle(2)
                .thenExecute(s.fx.step(() -> w[0] = Window.start(s, 10, be)))
                .thenWaitUntil(() -> Window.assertDone(helper, w[0]))
                .thenExecute(s.fx.step(() -> {
                    helper.assertValueEqual(w[0].total(0), 40, "steps inside at 4x");
                    helper.assertTrue(BlockEntityStepper.hasClockAt(s.level(), p[0]), "a clock while inside");
                    helper.assertTrue(s.fx.manager.deactivate(s.owner), "field was on");
                    // The observer only sees steps while a stepper exists, so count the furnace's progress instead.
                    s.loadFurnace((AbstractFurnaceBlockEntity) be[0]);
                    w[1] = Window.startProgress(s, 10, (AbstractFurnaceBlockEntity) be[0]);
                }))
                .thenWaitUntil(() -> Window.assertDone(helper, w[1]))
                .thenExecute(s.fx.step(() -> {
                    for (int i = 0; i < 10; i++) {
                        helper.assertValueEqual(w[1].delta(i, 0), 1, "cooking progress in tick " + i + " after off");
                    }
                    helper.assertFalse(LevelStepper.isActive(s.level()), "no stepper state left without a field");
                    helper.assertValueEqual(BlockEntityStepper.clockCount(s.level()), 0, "clocks left");
                }))
                .thenExecute(s::cleanup)
                .thenSucceed();
    }

    /**
     * {@code /tick freeze}: a block entity in a 1/4x field neither steps nor changes phase while frozen; ten frozen
     * level ticks are run by a {@code LevelTickEvent.Post} task, which then unfreezes.
     */
    @GameTest(template = "empty", batch = "localtime_be_freeze", timeoutTicks = TIMEOUT)
    public static void frozenBlockEntityNeitherStepsNorAccumulatesPhase(GameTestHelper helper) {
        Setup s = new Setup(helper, QUARTER);
        BlockPos[] p = new BlockPos[1];
        BlockEntity[] be = new BlockEntity[1];
        int[] before = new int[2];
        int[] after = {-1, -1};
        int[] frozenTicks = new int[1];
        Window[] w = new Window[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(s.fx.step(() -> p[0] = at(s.centre(), 2, 0)))
                .thenWaitUntil(() -> s.assertTicking(p))
                .thenExecute(s.fx.step(() -> be[0] = s.blocks.place(p[0], Blocks.FURNACE.defaultBlockState())))
                .thenWaitUntil(() -> helper.assertTrue(BlockEntityStepper.phaseAt(s.level(), p[0]) != 0, "phase 0"))
                .thenExecute(s.fx.step(() -> {
                    before[0] = s.counter.count(be[0]);
                    before[1] = BlockEntityStepper.phaseAt(s.level(), p[0]);
                    s.fx.freeze();
                    TickProbe.everyLevelTick(s.level(), true, () -> {
                        frozenTicks[0]++;
                        if (frozenTicks[0] < 10) {
                            return false;
                        }
                        after[0] = s.counter.count(be[0]);
                        after[1] = BlockEntityStepper.phaseAt(s.level(), p[0]);
                        s.fx.unfreezeNow();
                        return true;
                    });
                }))
                .thenWaitUntil(() -> helper.assertTrue(after[0] >= 0, "waiting for the frozen ticks"))
                .thenExecute(s.fx.step(() -> {
                    helper.assertTrue(TickProbe.takeError() == null, "probe task failed");
                    helper.assertValueEqual(frozenTicks[0], 10, "frozen level ticks");
                    helper.assertValueEqual(after[0], before[0], "steps while frozen");
                    helper.assertValueEqual(after[1], before[1], "phase while frozen");
                    w[0] = Window.start(s, 8, be);
                }))
                .thenWaitUntil(() -> Window.assertDone(helper, w[0]))
                .thenExecute(s.fx.step(() -> helper.assertValueEqual(w[0].total(0), 2,
                        "steps in 8 ticks at 1/4x after unfreezing")))
                .thenExecute(s::cleanup)
                .thenSucceed();
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Local time for the absolute-time adapters

    /**
     * The local time the absolute-time adapters read ({@link BlockEntityStepper#localGameTime}) advances by exactly
     * one per step: a 4x furnace sees four consecutive local times per outer tick, and one outside the field sees the
     * game time. A trial spawner is placed in the field as well, so its data class (and the trial spawner adapter
     * mixin, {@code require = 1}) is loaded and validated in this run, and its ticker is stepped at 4x.
     */
    @GameTest(template = "empty", batch = "localtime_be_local_time", timeoutTicks = TIMEOUT)
    public static void localTimeAdvancesOnePerStep(GameTestHelper helper) {
        Setup s = new Setup(helper, FAST);
        BlockPos[] p = new BlockPos[3];
        BlockEntity[] be = new BlockEntity[3];
        Map<BlockEntity, List<long[]>> seen = new IdentityHashMap<>();
        Window[] w = new Window[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(s.fx.step(() -> {
                    Vec3 c = s.centre();
                    p[0] = at(c, 2, 0);
                    p[1] = at(c, ServerConfig.radius() + 6, 0);
                    p[2] = at(c, -2, 0);
                }))
                .thenWaitUntil(() -> s.assertTicking(p))
                .thenExecute(s.fx.step(() -> {
                    be[0] = s.blocks.place(p[0], Blocks.FURNACE.defaultBlockState());
                    be[1] = s.blocks.place(p[1], Blocks.FURNACE.defaultBlockState());
                    be[2] = s.blocks.place(p[2], Blocks.TRIAL_SPAWNER.defaultBlockState());
                }))
                .thenIdle(2)
                .thenExecute(s.fx.step(() -> {
                    ServerLevel level = s.level();
                    s.counter.after = stepped -> {
                        if (stepped == be[0] || stepped == be[1]) {
                            long game = level.getGameTime();
                            seen.computeIfAbsent(stepped, k -> new ArrayList<>())
                                    .add(new long[] {game, BlockEntityStepper.localGameTime(level, game)});
                        }
                    };
                    w[0] = Window.start(s, 10, be);
                }))
                .thenWaitUntil(() -> Window.assertDone(helper, w[0]))
                .thenExecute(s.fx.step(() -> {
                    s.counter.after = null;
                    helper.assertValueEqual(w[0].total(2), 40, "trial spawner steps at 4x over 10 ticks");
                    List<long[]> inside = seen.get(be[0]);
                    List<long[]> outside = seen.get(be[1]);
                    helper.assertTrue(inside != null && inside.size() >= 40, "inside furnace steps observed");
                    helper.assertTrue(outside != null && outside.size() >= 10, "outside furnace steps observed");
                    for (int i = 1; i < inside.size(); i++) {
                        helper.assertValueEqual(inside.get(i)[1], inside.get(i - 1)[1] + 1,
                                "inside local time at step " + i);
                    }
                    for (int i = 0; i + 4 <= inside.size(); i += 4) {
                        helper.assertValueEqual(inside.get(i)[0], inside.get(i + 3)[0],
                                "four inside steps share one game tick at step " + i);
                    }
                    for (long[] step : outside) {
                        helper.assertValueEqual(step[1], step[0], "outside local time equals game time");
                    }
                    helper.assertValueEqual(BlockEntityStepper.localGameTime(s.level(), 123L), 123L,
                            "no local time outside a step");
                }))
                .thenExecute(s::cleanup)
                .thenSucceed();
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Fixture pieces

    /** Block position {@code dx} east and {@code dz} south of the field centre, {@link #HEIGHT} above it. */
    private static BlockPos at(Vec3 centre, double dx, double dz) {
        return BlockPos.containing(centre.x + dx, centre.y + HEIGHT, centre.z + dz);
    }

    private static BlockState hopper(Direction facing) {
        return Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, facing);
    }

    private static int count(Container c, Item item) {
        int n = 0;
        for (int i = 0; i < c.getContainerSize(); i++) {
            ItemStack stack = c.getItem(i);
            if (stack.is(item)) {
                n += stack.getCount();
            }
        }
        return n;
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

    private static String names(List<Object> order, Object... named) {
        StringBuilder sb = new StringBuilder();
        for (Object x : order) {
            for (int i = 0; i < named.length; i++) {
                if (named[i] == x) {
                    sb.append(i == 0 ? 'P' : (char) ('0' + i)).append(' ');
                }
            }
        }
        return sb.toString();
    }

    /** One test's fixture: the shared {@link TestFixture}, the owner with an active field, blocks and a step counter. */
    private static final class Setup {
        final GameTestHelper helper;
        final TestFixture fx;
        final ServerPlayer owner;
        final PlacedBlocks blocks;
        final StepCounter counter = new StepCounter();
        private Vec3 centre;

        Setup(GameTestHelper helper, int rate) {
            this.helper = helper;
            this.blocks = new PlacedBlocks(helper.getLevel());
            // Registered before the fixture's own listener runs anything: restores blocks and the observer on every
            // outcome, including a failure outside a step or a timeout.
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
            BlockEntityStepper.setObserver(counter);
            StepCounter.registerEntityListener();
        }

        ServerLevel level() {
            return helper.getLevel();
        }

        /** The centre of the test's one field in this tick's index; force-loads chunks out to the radius plus 10. */
        Vec3 centre() {
            FieldIndex index = fx.index();
            helper.assertValueEqual(index.size(), 1, "fields in the index");
            Field f = index.fields().get(0);
            centre = new Vec3(f.x(), f.y(), f.z());
            fx.forceChunksAround(centre, ServerConfig.radius() + 10);
            return centre;
        }

        /**
         * Two neighbouring block positions east of the centre, {@link #HEIGHT} above it: the first block's centre is
         * the last one inside the radius, the second's the first outside. Checked against this tick's index.
         */
        BlockPos[] boundaryPair() {
            double r = ServerConfig.radius();
            int by = (int) Math.floor(centre.y) + HEIGHT;
            int bz = (int) Math.floor(centre.z);
            double dy = by + 0.5 - centre.y;
            double dz = bz + 0.5 - centre.z;
            int bx = (int) Math.floor(centre.x + Math.sqrt(r * r - dy * dy - dz * dz) - 0.5);
            FieldIndex index = fx.index();
            while (index.resolveBlock(bx + 1, by, bz) != null) {
                bx++;
            }
            while (index.resolveBlock(bx, by, bz) == null) {
                bx--;
            }
            BlockPos inside = new BlockPos(bx, by, bz);
            BlockPos outside = inside.east();
            double din = Math.sqrt(Vec3.atCenterOf(inside).distanceToSqr(centre));
            double dout = Math.sqrt(Vec3.atCenterOf(outside).distanceToSqr(centre));
            helper.assertTrue(din <= r && din > r - 1.0, "inside block centre at " + din + " of " + r);
            helper.assertTrue(dout > r && dout < r + 1.0, "outside block centre at " + dout + " of " + r);
            return new BlockPos[] {inside, outside};
        }

        /** Fails (so a sequence wait retries) until every position ticks block entities. */
        void assertTicking(BlockPos... positions) {
            for (BlockPos p : positions) {
                helper.assertTrue(p != null && level().shouldTickBlocksAt(p), "waiting for block-ticking positions");
            }
        }

        void loadFurnace(AbstractFurnaceBlockEntity furnace) {
            furnace.setItem(0, new ItemStack(Items.COBBLESTONE, 16));
            furnace.setItem(1, new ItemStack(Items.COAL, 4));
        }

        void cleanup() {
            cleanupOwn();
            fx.cleanup();
        }

        private void cleanupOwn() {
            BlockEntityStepper.setObserver(null);
            StepCounter.sequenceWatcher = null;
            blocks.restore();
        }
    }

    /** Blocks a test placed, restored to air (contents cleared first, drops removed) on cleanup. */
    private static final class PlacedBlocks {
        private final ServerLevel level;
        private final List<BlockPos> placed = new ArrayList<>();

        PlacedBlocks(ServerLevel level) {
            this.level = level;
        }

        BlockEntity place(BlockPos pos, BlockState state) {
            if (!level.getBlockState(pos).isAir()) {
                throw new IllegalStateException("test position " + pos + " is not air: " + level.getBlockState(pos));
            }
            placed.add(pos.immutable());
            level.setBlock(pos, state, Block.UPDATE_ALL);
            return level.getBlockEntity(pos);
        }

        void restore() {
            for (BlockPos pos : placed) {
                if (level.getBlockEntity(pos) instanceof Container c) {
                    c.clearContent();
                }
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                AABB box = new AABB(pos).inflate(2.0);
                for (Entity e : level.getEntitiesOfClass(Entity.class, box,
                        e -> e instanceof ItemEntity || e instanceof ExperienceOrb)) {
                    e.discard();
                }
            }
            placed.clear();
        }
    }

    /** The step observer: cumulative steps per block entity, an optional action, and an optional step sequence. */
    private static final class StepCounter implements Consumer<BlockEntity> {
        private static boolean entityListener;
        static StepCounter sequenceWatcher;

        private final Map<BlockEntity, Integer> counts = new IdentityHashMap<>();
        private final Map<Object, Boolean> watched = new IdentityHashMap<>();
        private List<Object> sequence = new ArrayList<>();
        Consumer<BlockEntity> after;

        @Override
        public void accept(BlockEntity be) {
            counts.merge(be, 1, Integer::sum);
            if (watched.containsKey(be)) {
                sequence.add(be);
            }
            Consumer<BlockEntity> a = after;
            if (a != null) {
                a.accept(be);
            }
        }

        int count(BlockEntity be) {
            return be == null ? 0 : counts.getOrDefault(be, 0);
        }

        void watchSequence(Object... targets) {
            for (Object t : targets) {
                watched.put(t, Boolean.TRUE);
            }
            sequence = new ArrayList<>();
            sequenceWatcher = this;
        }

        List<Object> takeSequence() {
            List<Object> s = sequence;
            sequence = new ArrayList<>();
            return s;
        }

        static void registerEntityListener() {
            if (!entityListener) {
                entityListener = true;
                NeoForge.EVENT_BUS.addListener(EntityTickEvent.Pre.class, StepCounter::onEntityTick);
            }
        }

        private static void onEntityTick(EntityTickEvent.Pre event) {
            StepCounter c = sequenceWatcher;
            if (c != null && c.watched.containsKey(event.getEntity())) {
                c.sequence.add(event.getEntity());
            }
        }
    }

    /** Cumulative per-target values at the end of {@code n + 1} consecutive level ticks (sample 0 is the baseline). */
    private static final class Window {
        final int ticks;
        final int[][] values;
        int taken;

        private Window(int ticks, int targets) {
            this.ticks = ticks;
            this.values = new int[ticks + 1][targets];
        }

        /** Block-entity steps counted by the observer. */
        static Window start(Setup s, int ticks, BlockEntity... targets) {
            Window w = new Window(ticks, targets.length);
            TickProbe.everyLevelTick(s.level(), true, () -> w.take(i -> s.counter.count(targets[i])));
            return w;
        }

        /** Total cooking progress (completed items x 200 + cook time) of furnaces, independent of the observer. */
        static Window startProgress(Setup s, int ticks, AbstractFurnaceBlockEntity... furnaces) {
            Window w = new Window(ticks, furnaces.length);
            TickProbe.everyLevelTick(s.level(), true,
                    () -> w.take(i -> FurnaceState.of(furnaces[i]).cookProgress()));
            return w;
        }

        private boolean take(java.util.function.IntUnaryOperator value) {
            int i = taken++;
            for (int k = 0; k < values[i].length; k++) {
                values[i][k] = value.applyAsInt(k);
            }
            return i == ticks;
        }

        static void assertDone(GameTestHelper helper, Window w) {
            helper.assertTrue(w != null && w.taken > w.ticks, "sampling not finished");
        }

        int total(int k) {
            return values[ticks][k] - values[0][k];
        }

        int delta(int i, int k) {
            return values[i + 1][k] - values[i][k];
        }
    }

    /** The observable state of a furnace loaded with cobblestone and coal. */
    private record FurnaceState(int burnTime, int cookTime, int cookTimeTotal, int input, int fuel, int output) {
        static final int COAL_BURN = 1600;

        static FurnaceState of(AbstractFurnaceBlockEntity f) {
            CompoundTag tag = f.saveWithoutMetadata(f.getLevel().registryAccess());
            return new FurnaceState(tag.getInt("BurnTime"), tag.getInt("CookTime"), tag.getInt("CookTimeTotal"),
                    f.getItem(0).getCount(), f.getItem(1).getCount(), f.getItem(2).getCount());
        }

        /** Cooking steps so far: completed items times the cook time, plus the current progress. */
        int cookProgress() {
            return output * cookTimeTotal + cookTime;
        }

        /**
         * Steps the furnace has been burning, from 4 coal: each coal lights for 1600 steps and the burn time drops by
         * one per step after the step that lit it.
         */
        int burnSteps() {
            int lit = 4 - fuel;
            return lit == 0 ? 0 : (lit - 1) * COAL_BURN + (COAL_BURN - burnTime) + 1;
        }
    }

    /** Items in a hopper, hopper, chest chain, and the two hoppers' transfer cooldowns. */
    private record ChainState(int first, int second, int chest, int firstCooldown, int secondCooldown) {
        /** {@code chain} is pusher, receiver, chest. */
        static ChainState of(Container[] chain) {
            return new ChainState(count(chain[0], Items.COBBLESTONE), count(chain[1], Items.COBBLESTONE),
                    count(chain[2], Items.COBBLESTONE), cooldown(chain[0]), cooldown(chain[1]));
        }

        private static int cooldown(Container hopper) {
            HopperBlockEntity h = (HopperBlockEntity) hopper;
            return h.saveWithoutMetadata(h.getLevel().registryAccess()).getInt("TransferCooldown");
        }

        int total() {
            return first + second + chest;
        }
    }
}
