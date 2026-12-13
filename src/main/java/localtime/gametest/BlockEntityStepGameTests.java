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
import localtime.step.TickerViews;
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
import net.minecraft.world.level.block.entity.ConduitBlockEntity;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.border.WorldBorder;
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
                    be[0] = s.placeBusyFurnace(p[0]);
                    be[1] = s.placeBusyFurnace(p[1]);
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
                    be[0] = s.placeBusyFurnace(p[0]);
                    be[1] = s.placeBusyFurnace(p[1]);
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

    /**
     * A fast hopper stops when its destination is full: exactly the free room is filled, nothing is lost or made. The
     * hopper takes all 160 steps of the 40 ticks; next to a mod that puts the idle hopper to sleep (Lithium) it takes
     * at least the steps its three pushes need, and no more than 160.
     */
    @GameTest(template = "empty", batch = "localtime_be_hopper_full", timeoutTicks = TIMEOUT)
    public static void fastHopperStopsWhenDestinationIsFull(GameTestHelper helper) {
        Setup s = new Setup(helper, FAST);
        BlockPos[] p = new BlockPos[2];
        Container[] box = new Container[2];
        Window[] w = new Window[1];
        boolean[] slept = new boolean[1];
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
                    int[] k = {0};
                    TickProbe.everyLevelTick(s.level(), true, () -> {
                        slept[0] |= !awake(s.level(), p[0]);
                        return ++k[0] > 40;
                    });
                }))
                .thenWaitUntil(() -> Window.assertDone(helper, w[0]))
                .thenExecute(s.fx.step(() -> {
                    if (!slept[0]) {
                        helper.assertValueEqual(w[0].total(0), 160, "hopper steps at 4x over 40 ticks");
                    } else {
                        int steps = w[0].total(0);
                        helper.assertTrue(steps >= 17 && steps < 160, "steps of a hopper that slept: " + steps);
                    }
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
                    be[0] = s.placeBusyFurnace(p[0]);
                    be[1] = s.placeBusyFurnace(p[1]);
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
        // More than the inside hopper can push in the window (one per 8 local steps, 20 in 160), so it never runs dry
        // and goes idle (a mod that puts idle hoppers to sleep would stop it before the window ends).
        int total = 64;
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
     * takes a further step that tick; the new block entities, created during round 2's block-entity group, take the
     * steps of rounds 3 and 4 that tick (unit W4c, rule S10, which replaced "new tickers wait" at positions earning two
     * or more steps) and four the next; nothing throws.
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
                        be[i] = s.placeBusyFurnace(p[i]);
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
                    // W4c, S10: created in round 2's block-entity group, so rounds 3 and 4.
                    helper.assertValueEqual(first[6], 2, "new furnace block's steps in the tick it was placed");
                    helper.assertValueEqual(first[7], 2, "new in-place block entity's steps in that tick");
                    helper.assertValueEqual(second[6], 6, "new furnace block's steps (cumulative) after the next tick");
                    helper.assertValueEqual(second[7], 6, "new in-place block entity's steps after the next tick");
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
                keepBusy(fresh[0]);
            }
            default -> {
                BlockState state = level.getBlockState(victim);
                FurnaceBlockEntity replacement = new FurnaceBlockEntity(victim, state);
                level.setBlockEntity(replacement);
                fresh[1] = replacement;
                keepBusy(replacement);
            }
        }
    }

    /** Loads a furnace with 64 cobblestone and a lava bucket: lit and cooking for 12,800 steps. Other kinds: no-op. */
    private static void keepBusy(BlockEntity be) {
        if (be instanceof AbstractFurnaceBlockEntity furnace) {
            furnace.setItem(0, new ItemStack(Items.COBBLESTONE, 64));
            furnace.setItem(1, new ItemStack(Items.LAVA_BUCKET));
            furnace.setChanged();
        }
    }

    /**
     * Whether the live wrapper at {@code pos} is bound to a vanilla bound ticker now. False while another mod has
     * rebound it to a stand-in (Lithium's sleeping block entities); always true for a ticking block entity without
     * such a mod.
     */
    private static boolean awake(ServerLevel level, BlockPos pos) {
        Object wrapper = ((TickerViews.ChunkTickers) level.getChunkAt(pos)).localtime$tickersInLevel().get(pos);
        return wrapper instanceof TickingBlockEntity t && TickerViews.blockEntityOf(t) != null;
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
                    be[0] = s.placeBusyFurnace(p[0]);
                    be[1] = s.placeBusyFurnace(p[1]);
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
     * takes four steps in that tick (vanilla's call in round one, then rounds 2 to 4: unit W4c, rule S10, which
     * replaced "new tickers wait" at positions earning two or more steps) and four in the next.
     */
    @GameTest(template = "empty", batch = "localtime_be_newcomer", timeoutTicks = TIMEOUT)
    public static void newTickerInAFastFieldStepsFromItsFirstTick(GameTestHelper helper) {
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
                        be[0] = s.placeBusyFurnace(p[0]);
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
                    helper.assertValueEqual(seen[0], 4, "new furnace's steps in the tick it was placed");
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
                .thenExecute(s.fx.step(() -> be[0] = s.placeBusyFurnace(p[0])))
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
     * Review 0030, finding 3: a ticker vanilla does not visit keeps no clock once no field covers it. A furnace in a
     * 4x field has a clock; the server is frozen (so vanilla calls no ticker) and the owner moves so that the field
     * (still active) no longer covers the furnace; a few frozen ticks later the furnace has taken no step and has no
     * clock.
     */
    @GameTest(template = "empty", batch = "localtime_be_sweep_uncovered", timeoutTicks = TIMEOUT)
    public static void uncoveredTickerLosesItsClockWithoutBeingVisited(GameTestHelper helper) {
        Setup s = new Setup(helper, FAST);
        BlockPos[] p = new BlockPos[1];
        BlockEntity[] be = new BlockEntity[1];
        int[] before = new int[1];
        int[] after = {-1};
        boolean[] state = new boolean[4]; // covered, stepper active, clock, all recorded
        int[] frozenTicks = new int[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(s.fx.step(() -> p[0] = at(s.centre(), 2, 0)))
                .thenWaitUntil(() -> s.assertTicking(p))
                .thenExecute(s.fx.step(() -> be[0] = s.blocks.place(p[0], Blocks.FURNACE.defaultBlockState())))
                .thenWaitUntil(() -> helper.assertTrue(BlockEntityStepper.hasClockAt(s.level(), p[0]), "no clock yet"))
                .thenExecute(s.fx.step(() -> {
                    before[0] = s.counter.count(be[0]);
                    s.fx.freeze();
                    // Still inside the force-loaded chunks; the furnace ends up radius + 6 from the new centre.
                    Vec3 home = s.owner.position();
                    s.owner.moveTo(home.x + ServerConfig.radius() + 8, home.y, home.z);
                    TickProbe.everyLevelTick(s.level(), true, () -> {
                        frozenTicks[0]++;
                        if (frozenTicks[0] < 4) {
                            return false;
                        }
                        state[0] = s.fx.index().resolveBlock(p[0].getX(), p[0].getY(), p[0].getZ()) != null;
                        state[1] = LevelStepper.isActive(s.level());
                        state[2] = BlockEntityStepper.hasClockAt(s.level(), p[0]);
                        state[3] = true;
                        after[0] = s.counter.count(be[0]);
                        s.fx.unfreezeNow();
                        return true;
                    });
                }))
                .thenWaitUntil(() -> helper.assertTrue(state[3], "waiting for the frozen ticks"))
                .thenExecute(s.fx.step(() -> {
                    helper.assertTrue(TickProbe.takeError() == null, "probe task failed");
                    helper.assertFalse(state[0], "the field still covers the furnace");
                    helper.assertTrue(state[1], "the level has a stepper (the field is still active)");
                    helper.assertValueEqual(after[0], before[0], "furnace steps while frozen");
                    helper.assertFalse(state[2], "the uncovered furnace still has a clock");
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
                .thenExecute(s.fx.step(() -> be[0] = s.placeBusyFurnace(p[0])))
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
     * game time.
     */
    @GameTest(template = "empty", batch = "localtime_be_local_time", timeoutTicks = TIMEOUT)
    public static void localTimeAdvancesOnePerStep(GameTestHelper helper) {
        Setup s = new Setup(helper, FAST);
        BlockPos[] p = new BlockPos[2];
        BlockEntity[] be = new BlockEntity[2];
        Map<BlockEntity, List<long[]>> seen = new IdentityHashMap<>();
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
                    be[0] = s.placeBusyFurnace(p[0]);
                    be[1] = s.placeBusyFurnace(p[1]);
                }))
                .thenIdle(2)
                .thenExecute(s.fx.step(() -> {
                    ServerLevel level = s.level();
                    s.counter.after = stepped -> {
                        if (stepped == be[0] || stepped == be[1]) {
                            long game = level.getGameTime();
                            seen.computeIfAbsent(stepped, k -> new ArrayList<>())
                                    .add(new long[] {game, BlockEntityStepper.localGameTime(stepped, game)});
                        }
                    };
                    w[0] = Window.start(s, 10, be);
                }))
                .thenWaitUntil(() -> Window.assertDone(helper, w[0]))
                .thenExecute(s.fx.step(() -> {
                    s.counter.after = null;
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
                    helper.assertValueEqual(BlockEntityStepper.localGameTime(be[0], 123L), 123L,
                            "no local time outside a step");
                }))
                .thenExecute(s::cleanup)
                .thenSucceed();
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Trial spawners and vaults are exempt (review 0030, findings 1 and 2)

    /**
     * A trial spawner and a vault inside a 4x field take exactly one step per server tick, have no clock and see plain
     * game time in every step; a furnace beside them in the same field takes four steps per tick.
     */
    @GameTest(template = "empty", batch = "localtime_be_exempt_fast", timeoutTicks = TIMEOUT)
    public static void trialSpawnerAndVaultKeepOneStepPerTickAtFourTimes(GameTestHelper helper) {
        exemptBlockEntities(helper, FAST);
    }

    /** The same at 1/4x: one step per tick for the trial spawner and the vault, one every fourth tick for the furnace. */
    @GameTest(template = "empty", batch = "localtime_be_exempt_quarter", timeoutTicks = TIMEOUT)
    public static void trialSpawnerAndVaultKeepOneStepPerTickAtQuarterSpeed(GameTestHelper helper) {
        exemptBlockEntities(helper, QUARTER);
    }

    private static void exemptBlockEntities(GameTestHelper helper, int rate) {
        Setup s = new Setup(helper, rate);
        int ticks = 40;
        BlockPos[] p = new BlockPos[3]; // trial spawner, vault, furnace
        BlockEntity[] be = new BlockEntity[3];
        List<String> wrong = new ArrayList<>();
        Window[] w = new Window[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(s.fx.step(() -> {
                    Vec3 c = s.centre();
                    p[0] = at(c, 2, 0);
                    p[1] = at(c, -2, 0);
                    p[2] = at(c, 0, 2);
                }))
                .thenWaitUntil(() -> s.assertTicking(p))
                .thenExecute(s.fx.step(() -> {
                    be[0] = s.blocks.place(p[0], Blocks.TRIAL_SPAWNER.defaultBlockState());
                    be[1] = s.blocks.place(p[1], Blocks.VAULT.defaultBlockState());
                    be[2] = s.placeBusyFurnace(p[2]);
                    for (int k = 0; k < 3; k++) {
                        helper.assertTrue(s.fx.index().resolveBlock(p[k].getX(), p[k].getY(), p[k].getZ()) != null,
                                "block " + k + " is in the field");
                    }
                }))
                .thenIdle(3)
                .thenExecute(s.fx.step(() -> {
                    ServerLevel level = s.level();
                    s.counter.after = stepped -> {
                        if (stepped == be[0] || stepped == be[1]) {
                            long game = level.getGameTime();
                            check(wrong, BlockEntityStepper.localGameTime(stepped, game) == game,
                                    stepped + " sees game time");
                            check(wrong, BlockEntityStepper.stepRound(stepped) == 1
                                    && BlockEntityStepper.stepsEarned(stepped) == 1, stepped + " round 1 of 1");
                        }
                    };
                    w[0] = Window.start(s, ticks, be);
                }))
                .thenWaitUntil(() -> Window.assertDone(helper, w[0]))
                .thenExecute(s.fx.step(() -> {
                    s.counter.after = null;
                    helper.assertTrue(wrong.isEmpty(), "exempt block entities saw local values: " + wrong);
                    for (int i = 0; i < ticks; i++) {
                        helper.assertValueEqual(w[0].delta(i, 0), 1, "trial spawner steps in tick " + i);
                        helper.assertValueEqual(w[0].delta(i, 1), 1, "vault steps in tick " + i);
                    }
                    if (rate == FAST) {
                        for (int i = 0; i < ticks; i++) {
                            helper.assertValueEqual(w[0].delta(i, 2), 4, "furnace steps in tick " + i);
                        }
                    } else {
                        helper.assertValueEqual(w[0].total(2), ticks / 4, "furnace steps over " + ticks + " ticks");
                        for (int i = 0; i + 4 <= ticks; i++) {
                            int window = w[0].delta(i, 2) + w[0].delta(i + 1, 2) + w[0].delta(i + 2, 2)
                                    + w[0].delta(i + 3, 2);
                            helper.assertValueEqual(window, 1, "furnace steps in ticks " + i + " to " + (i + 3));
                        }
                    }
                    helper.assertFalse(BlockEntityStepper.hasClockAt(s.level(), p[0]), "trial spawner has a clock");
                    helper.assertFalse(BlockEntityStepper.hasClockAt(s.level(), p[1]), "vault has a clock");
                    helper.assertTrue(BlockEntityStepper.hasClockAt(s.level(), p[2]), "furnace has a clock");
                }))
                .thenExecute(s::cleanup)
                .thenSucceed();
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Field clocks (finding F1)

    /**
     * Two-hopper loops (A pushes into B, B back into A, one item) in a 1/4x field, the two hoppers of each loop placed
     * one tick apart, in both ticker orders (A first, B first). In each loop both hoppers step on the same outer ticks
     * (they share the field's phase), A pushes every 14 of its local steps, and after every number K of local steps
     * the loop equals an identical control loop outside the field after K ticks (items and both cooldowns).
     *
     * <p>Next to Lithium the empty hopper of each loop is asleep when the item arrives; then the item's first hop is
     * the case Lithium marks with {@code tickedGameTime = Long.MAX_VALUE} and "sleep until the next tick", and the
     * control loops check that LocalTime keeps vanilla's period there (14 ticks) as well. Ticks on which a hopper is
     * asleep are left out of the "same outer ticks" check.
     */
    @GameTest(template = "empty", batch = "localtime_be_loop_quarter", timeoutTicks = TIMEOUT)
    public static void hopperLoopAtQuarterSpeedKeepsTheVanillaPeriod(GameTestHelper helper) {
        hopperLoop(helper, QUARTER);
    }

    /** The same at 1/2x. */
    @GameTest(template = "empty", batch = "localtime_be_loop_half", timeoutTicks = TIMEOUT)
    public static void hopperLoopAtHalfSpeedKeepsTheVanillaPeriod(GameTestHelper helper) {
        hopperLoop(helper, 2);
    }

    private static void hopperLoop(GameTestHelper helper, int rate) {
        Setup s = new Setup(helper, rate);
        int steps = 44; // A pushes at local steps 1, 15, 29 and 43
        // Loops: 0 = inside A first, 1 = inside B first, 2 = control A first, 3 = control B first; each is A, B.
        BlockPos[][] p = new BlockPos[4][2];
        Container[][] box = new Container[4][2];
        LoopState[][] state = new LoopState[4][steps + 1];
        List<String> outOfStep = new ArrayList<>();
        boolean[] done = new boolean[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(s.fx.step(() -> {
                    Vec3 c = s.centre();
                    int out = ServerConfig.radius() + 6;
                    for (int loop = 0; loop < 4; loop++) {
                        int x = loop < 2 ? 1 : out;
                        int z = (loop % 2) * 2;
                        p[loop][0] = at(c, x, z);
                        p[loop][1] = at(c, x + 1, z);
                    }
                }))
                .thenWaitUntil(() -> {
                    for (BlockPos[] loop : p) {
                        s.assertTicking(loop);
                    }
                })
                .thenExecute(s.fx.step(() -> {
                    int[] k = {0};
                    // Tick end 0: the first hopper of every loop; tick end 1: the second (one tick apart).
                    TickProbe.everyLevelTick(s.level(), true, () -> {
                        for (int loop = 0; loop < 4; loop++) {
                            boolean aFirst = loop % 2 == 0;
                            int which = (k[0] == 0) == aFirst ? 0 : 1;
                            Direction facing = which == 0 ? Direction.EAST : Direction.WEST;
                            box[loop][which] = (Container) s.blocks.place(p[loop][which], hopper(facing));
                        }
                        k[0]++;
                        return k[0] == 2;
                    });
                }))
                .thenWaitUntil(() -> helper.assertTrue(box[3][0] != null && box[3][1] != null, "waiting for hoppers"))
                .thenIdle(12)
                .thenExecute(s.fx.step(() -> {
                    // Per loop: each hopper's step count at the last tick end, whether it was awake then, and K, the
                    // loop's local steps so far (per tick the larger of the two hoppers' steps; at least the hopper
                    // holding the item is always awake, and without a mod that puts hoppers to sleep both step
                    // together, so K is A's step count).
                    int[][] last = new int[4][2];
                    boolean[][] wasAwake = new boolean[4][2];
                    int[] localSteps = new int[4];
                    boolean[] first = {true};
                    TickProbe.everyLevelTick(s.level(), true, () -> {
                        if (first[0]) {
                            first[0] = false;
                            for (int loop = 0; loop < 4; loop++) {
                                box[loop][0].setItem(0, new ItemStack(Items.COBBLESTONE, 1));
                                for (int h = 0; h < 2; h++) {
                                    last[loop][h] = s.counter.count((BlockEntity) box[loop][h]);
                                    wasAwake[loop][h] = awake(s.level(), p[loop][h]);
                                }
                                state[loop][0] = LoopState.of(box[loop]);
                            }
                            return false;
                        }
                        boolean all = true;
                        for (int loop = 0; loop < 4; loop++) {
                            int[] d = new int[2];
                            boolean bothAwake = true;
                            for (int h = 0; h < 2; h++) {
                                int n = s.counter.count((BlockEntity) box[loop][h]);
                                d[h] = n - last[loop][h];
                                last[loop][h] = n;
                                boolean now = awake(s.level(), p[loop][h]);
                                bothAwake &= now && wasAwake[loop][h];
                                wasAwake[loop][h] = now;
                            }
                            // A hopper that another mod has put to sleep (bound to a stand-in ticker at the start or
                            // end of the tick) is idle and is not counted; without such a mod this checks every tick.
                            if (d[0] != d[1] && bothAwake && outOfStep.size() < 10) {
                                outOfStep.add("loop " + loop + " at game time " + s.level().getGameTime() + ": A "
                                        + d[0] + " steps, B " + d[1]);
                            }
                            localSteps[loop] += Math.max(d[0], d[1]);
                            int k = localSteps[loop];
                            if (k <= steps && state[loop][k] == null) {
                                state[loop][k] = LoopState.of(box[loop]);
                            }
                            all &= k >= steps;
                        }
                        if (all) {
                            done[0] = true;
                        }
                        return all;
                    });
                }))
                .thenWaitUntil(() -> helper.assertTrue(done[0], "waiting for the hopper loops"))
                .thenExecute(s.fx.step(() -> {
                    helper.assertTrue(TickProbe.takeError() == null, "probe task failed");
                    helper.assertTrue(outOfStep.isEmpty(), "hoppers of one loop out of step: " + outOfStep);
                    for (int loop = 0; loop < 2; loop++) {
                        String name = loop == 0 ? "A-first loop" : "B-first loop";
                        for (int k = 0; k <= steps; k++) {
                            helper.assertTrue(state[loop][k] != null, name + ": no sample after " + k + " steps");
                            helper.assertValueEqual(state[loop][k], state[loop + 2][k],
                                    name + " inside vs control after " + k + " local steps");
                            helper.assertValueEqual(state[loop][k].a() + state[loop][k].b(), 1, name + " items");
                        }
                        List<Integer> pushes = pushesOfA(state[loop]);
                        List<Integer> controlPushes = pushesOfA(state[loop + 2]);
                        helper.assertTrue(pushes.size() >= 3, name + ": A's pushes " + pushes);
                        for (int i = 1; i < pushes.size(); i++) {
                            helper.assertValueEqual(pushes.get(i) - pushes.get(i - 1), 14,
                                    name + ": local steps between A's pushes " + pushes);
                        }
                        for (int i = 1; i < controlPushes.size(); i++) {
                            helper.assertValueEqual(controlPushes.get(i) - controlPushes.get(i - 1), 14,
                                    name + ": ticks between the control's pushes " + controlPushes);
                        }
                    }
                }))
                .thenExecute(s::cleanup)
                .thenSucceed();
    }

    /** The local steps K at which hopper A pushed its item (A held it after K - 1 steps and not after K). */
    private static List<Integer> pushesOfA(LoopState[] states) {
        List<Integer> pushes = new ArrayList<>();
        for (int k = 1; k < states.length; k++) {
            if (states[k - 1] != null && states[k] != null && states[k - 1].a() == 1 && states[k].a() == 0) {
                pushes.add(k);
            }
        }
        return pushes;
    }

    /**
     * Fractional progress is kept across a rate change, and a ticker placed after the change starts in phase with one
     * placed before it: a furnace placed in a 1/4x field, the field changed to 1/2x while the furnace's phase is odd,
     * and a second furnace placed after the change step on the same ticks with the same phase.
     */
    @GameTest(template = "empty", batch = "localtime_be_rate_change", timeoutTicks = TIMEOUT)
    public static void tickerPlacedAfterARateChangeStaysInStep(GameTestHelper helper) {
        Setup s = new Setup(helper, QUARTER);
        BlockPos[] p = new BlockPos[2];
        BlockEntity[] be = new BlockEntity[2];
        int window = 16;
        int[][] steps = new int[window][2];
        int[][] phases = new int[window][2];
        boolean[] done = new boolean[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(s.fx.step(() -> {
                    Vec3 c = s.centre();
                    p[0] = at(c, 2, 0);
                    p[1] = at(c, -2, 0);
                }))
                .thenWaitUntil(() -> s.assertTicking(p))
                .thenExecute(s.fx.step(() -> be[0] = s.placeBusyFurnace(p[0])))
                .thenIdle(2)
                .thenExecute(s.fx.step(() -> {
                    ServerLevel level = s.level();
                    int[] after = {-1};
                    int[] start = new int[2];
                    int[] sample = {0};
                    TickProbe.everyLevelTick(level, true, () -> {
                        if (after[0] < 0) {
                            if (BlockEntityStepper.phaseAt(level, p[0]) != 1) {
                                return false;
                            }
                            helper.assertValueEqual(s.fx.manager.activate(s.owner, 2), ActivationResult.RATE_CHANGED,
                                    "rate change to 1/2x");
                            after[0] = 0;
                            return false;
                        }
                        after[0]++;
                        if (after[0] == 3) {
                            be[1] = s.placeBusyFurnace(p[1]);
                            start[0] = s.counter.count(be[0]);
                            start[1] = s.counter.count(be[1]);
                            return false;
                        }
                        if (after[0] > 3) {
                            int i = sample[0]++;
                            for (int k = 0; k < 2; k++) {
                                int n = s.counter.count(be[k]);
                                steps[i][k] = n - start[k];
                                start[k] = n;
                                phases[i][k] = BlockEntityStepper.phaseAt(level, p[k]);
                            }
                            if (sample[0] == window) {
                                done[0] = true;
                                return true;
                            }
                        }
                        return false;
                    });
                }))
                .thenWaitUntil(() -> helper.assertTrue(done[0], "waiting for the rate change and the samples"))
                .thenExecute(s.fx.step(() -> {
                    helper.assertTrue(TickProbe.takeError() == null, "probe task failed");
                    int total = 0;
                    for (int i = 0; i < window; i++) {
                        helper.assertValueEqual(steps[i][1], steps[i][0], "steps of the new furnace in tick " + i);
                        helper.assertValueEqual(phases[i][1], phases[i][0], "phase of the new furnace in tick " + i);
                        helper.assertTrue(phases[i][0] % 2 == 1, "the first furnace's phase stays odd: " + phases[i][0]);
                        total += steps[i][0];
                    }
                    helper.assertValueEqual(total, window / 2, "steps at 1/2x over " + window + " ticks");
                }))
                .thenExecute(s::cleanup)
                .thenSucceed();
    }

    // ---------------------------------------------------------------------------------------------------------------
    // The step context names the block entity (finding F2)

    /**
     * Inside a 4x furnace's step, the local-time reads answer vanilla's values for every other block entity, and a
     * hopper ticker called directly from that step (as a tick-accelerator mod would) records round 1 of 1, not the
     * furnace's round.
     */
    @GameTest(template = "empty", batch = "localtime_be_context", timeoutTicks = TIMEOUT)
    public static void stepContextAppliesOnlyToTheSteppedBlockEntity(GameTestHelper helper) {
        Setup s = new Setup(helper, FAST);
        BlockPos[] p = new BlockPos[3];
        BlockEntity[] be = new BlockEntity[3];
        List<String> wrong = new ArrayList<>();
        int[] directCalls = {0};
        int[] maxRound = {0};
        Window[] w = new Window[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(s.fx.step(() -> {
                    Vec3 c = s.centre();
                    p[0] = at(c, 2, 0); // furnace, stepped
                    p[1] = at(c, -2, 0); // furnace in the same field
                    p[2] = at(c, ServerConfig.radius() + 6, 0); // hopper outside the field
                }))
                .thenWaitUntil(() -> s.assertTicking(p))
                .thenExecute(s.fx.step(() -> {
                    be[0] = s.placeBusyFurnace(p[0]);
                    be[1] = s.placeBusyFurnace(p[1]);
                    be[2] = s.blocks.place(p[2], hopper(Direction.EAST));
                }))
                .thenIdle(3)
                .thenExecute(s.fx.step(() -> {
                    ServerLevel level = s.level();
                    HopperBlockEntity hopper = (HopperBlockEntity) be[2];
                    s.counter.after = stepped -> {
                        if (stepped != be[0]) {
                            return;
                        }
                        long game = level.getGameTime();
                        int round = BlockEntityStepper.stepRound(stepped);
                        maxRound[0] = Math.max(maxRound[0], round);
                        check(wrong, BlockEntityStepper.stepsEarned(stepped) == 4, "furnace earned 4");
                        check(wrong, BlockEntityStepper.localGameTime(stepped, Long.MIN_VALUE) != Long.MIN_VALUE,
                                "context is the furnace");
                        for (int k = 1; k < 3; k++) {
                            check(wrong, BlockEntityStepper.localGameTime(be[k], game) == game,
                                    "block entity " + k + " sees game time");
                            check(wrong, BlockEntityStepper.stepRound(be[k]) == 1, "block entity " + k + " round 1");
                            check(wrong, BlockEntityStepper.stepsEarned(be[k]) == 1, "block entity " + k + " earned 1");
                        }
                        if (round >= 2) {
                            HopperBlockEntity.pushItemsTick(level, p[2], level.getBlockState(p[2]), hopper);
                            directCalls[0]++;
                            TickerViews.HopperStep step = (TickerViews.HopperStep) hopper;
                            check(wrong, step.localtime$round() == 1 && step.localtime$earnedSteps() == 1,
                                    "hopper ticked from round " + round + " recorded " + step.localtime$round() + "/"
                                            + step.localtime$earnedSteps());
                        }
                    };
                    w[0] = Window.start(s, 5, be[0]);
                }))
                .thenWaitUntil(() -> Window.assertDone(helper, w[0]))
                .thenExecute(s.fx.step(() -> {
                    s.counter.after = null;
                    helper.assertValueEqual(w[0].total(0), 20, "furnace steps at 4x over 5 ticks");
                    helper.assertValueEqual(maxRound[0], 4, "highest round seen");
                    helper.assertTrue(directCalls[0] >= 15, "direct hopper calls from rounds 2 to 4: " + directCalls[0]);
                    helper.assertTrue(wrong.isEmpty(), "context leaked: " + wrong);
                }))
                .thenExecute(s::cleanup)
                .thenSucceed();
    }

    private static void check(List<String> failures, boolean ok, String what) {
        if (!ok && failures.size() < 10) {
            failures.add(what);
        }
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Conduit deadline (finding F3)

    /**
     * An active conduit in a 4x field keeps its short ambient-sound deadline in game time (never more than 100 ticks
     * ahead of it, while its local time runs ahead), and after the field is switched off the deadline is still near
     * game time and is renewed within 100 ticks (the sound is not silenced).
     */
    @GameTest(template = "empty", batch = "localtime_be_conduit", timeoutTicks = TIMEOUT)
    public static void conduitShortSoundDeadlineStaysOnGameTime(GameTestHelper helper) {
        Setup s = new Setup(helper, FAST);
        BlockPos[] centre = new BlockPos[1];
        ConduitBlockEntity[] conduit = new ConduitBlockEntity[1];
        List<String> wrong = new ArrayList<>();
        int[] renewedOn = {0};
        int[] renewedOff = {0};
        boolean[] done = new boolean[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(s.fx.step(() -> centre[0] = at(s.centre(), 4, 0)))
                .thenWaitUntil(() -> s.assertTicking(centre[0].offset(-2, 0, -2), centre[0].offset(2, 0, 2)))
                .thenExecute(s.fx.step(() -> conduit[0] = buildConduit(s, centre[0])))
                .thenWaitUntil(() -> helper.assertTrue(conduit[0].isActive(), "waiting for the conduit to activate"))
                .thenExecute(s.fx.step(() -> {
                    ServerLevel level = s.level();
                    long[] last = {deadline(conduit[0])};
                    int[] k = {0};
                    TickProbe.everyLevelTick(level, true, () -> {
                        k[0]++;
                        long game = level.getGameTime();
                        long d = deadline(conduit[0]);
                        if (d > game + 100 && wrong.size() < 10) {
                            wrong.add("tick " + k[0] + ": deadline " + d + " at game time " + game);
                        }
                        if (d != last[0]) {
                            if (k[0] <= 120) {
                                renewedOn[0]++;
                            } else {
                                renewedOff[0]++;
                            }
                            last[0] = d;
                        }
                        if (k[0] == 120) {
                            s.fx.manager.deactivate(s.owner);
                        }
                        if (k[0] == 240) {
                            done[0] = true;
                            return true;
                        }
                        return false;
                    });
                }))
                .thenWaitUntil(() -> helper.assertTrue(done[0], "waiting for the conduit"))
                .thenExecute(s.fx.step(() -> {
                    helper.assertTrue(TickProbe.takeError() == null, "probe task failed");
                    helper.assertTrue(wrong.isEmpty(), "deadline ran ahead of game time: " + wrong);
                    helper.assertTrue(renewedOn[0] >= 1, "deadline renewed in the field: " + renewedOn[0]);
                    helper.assertTrue(renewedOff[0] >= 1, "deadline renewed after the field: " + renewedOff[0]);
                    helper.assertTrue(conduit[0].isActive(), "conduit still active");
                }))
                .thenExecute(s::cleanup)
                .thenSucceed();
    }

    /**
     * A waterlogged conduit at {@code c} in a closed 5x5x5 shell: all 42 frame positions prismarine, the rest of the
     * shell glass, the 3x3x3 around the conduit water sources.
     */
    private static ConduitBlockEntity buildConduit(Setup s, BlockPos c) {
        for (int x = -2; x <= 2; x++) {
            for (int y = -2; y <= 2; y++) {
                for (int z = -2; z <= 2; z++) {
                    int ax = Math.abs(x);
                    int ay = Math.abs(y);
                    int az = Math.abs(z);
                    if (ax < 2 && ay < 2 && az < 2) {
                        continue;
                    }
                    boolean frame = x == 0 && (ay == 2 || az == 2) || y == 0 && (ax == 2 || az == 2)
                            || z == 0 && (ax == 2 || ay == 2);
                    s.blocks.place(c.offset(x, y, z), frame ? Blocks.PRISMARINE.defaultBlockState()
                            : Blocks.GLASS.defaultBlockState());
                }
            }
        }
        for (int x = -1; x <= 1; x++) {
            for (int y = -1; y <= 1; y++) {
                for (int z = -1; z <= 1; z++) {
                    if (x != 0 || y != 0 || z != 0) {
                        s.blocks.place(c.offset(x, y, z), Blocks.WATER.defaultBlockState());
                    }
                }
            }
        }
        return (ConduitBlockEntity) s.blocks.place(c,
                Blocks.CONDUIT.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true));
    }

    private static long deadline(ConduitBlockEntity conduit) {
        try {
            java.lang.reflect.Field f = ConduitBlockEntity.class.getDeclaredField("nextAmbientSoundActivation");
            f.setAccessible(true);
            return f.getLong(conduit);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("cannot read the conduit's deadline", e);
        }
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Tickers whose chunk would not tick them (finding F5)

    /**
     * A furnace inside a 1/4x field but outside the world border gets no clock, no phase and no step; a furnace inside
     * both steps at 1/4x.
     */
    @GameTest(template = "empty", batch = "localtime_be_border_quarter", timeoutTicks = TIMEOUT)
    public static void tickerOutsideTheWorldBorderGetsNoPhase(GameTestHelper helper) {
        outsideTheBorder(helper, QUARTER);
    }

    /**
     * The same at 4x (no extra steps for the furnace outside the border). Then the border is moved, during the inside
     * furnace's second step of a tick, so that it is outside too: the recheck before each extra step drops its rounds
     * 3 and 4, and the next tick it takes no step.
     */
    @GameTest(template = "empty", batch = "localtime_be_border_fast", timeoutTicks = TIMEOUT)
    public static void tickerOutsideTheWorldBorderGetsNoExtraSteps(GameTestHelper helper) {
        outsideTheBorder(helper, FAST);
    }

    private static void outsideTheBorder(GameTestHelper helper, int rate) {
        Setup s = new Setup(helper, rate);
        WorldBorder border = helper.getLevel().getWorldBorder();
        double[] saved = {border.getCenterX(), border.getCenterZ(), border.getSize()};
        Runnable restore = () -> {
            border.setCenter(saved[0], saved[1]);
            border.setSize(saved[2]);
        };
        helper.testInfo.addListener(new GameTestListener() {
            @Override
            public void testStructureLoaded(GameTestInfo testInfo) {
            }

            @Override
            public void testPassed(GameTestInfo test, GameTestRunner runner) {
                restore.run();
            }

            @Override
            public void testFailed(GameTestInfo test, GameTestRunner runner) {
                restore.run();
            }

            @Override
            public void testAddedForRerun(GameTestInfo oldTest, GameTestInfo newTest, GameTestRunner runner) {
            }
        });
        BlockPos[] p = new BlockPos[2];
        BlockEntity[] be = new BlockEntity[2];
        Window[] w = new Window[1];
        int[] moved = {-1, -1};
        boolean[] movedDone = {rate != FAST};
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(s.fx.step(() -> {
                    Vec3 c = s.centre();
                    p[0] = at(c, 1, 0); // inside the border
                    p[1] = at(c, 6, 0); // outside the border, inside the field
                    helper.assertTrue(s.fx.index().resolveBlock(p[1].getX(), p[1].getY(), p[1].getZ()) != null,
                            "outside furnace is in the field");
                    setBorderEdge(border, p[0].getX() + 3, c.z);
                    helper.assertTrue(border.isWithinBounds(p[0]), "inside furnace within the border");
                    helper.assertFalse(border.isWithinBounds(p[1]), "outside furnace beyond the border");
                    helper.assertTrue(border.isWithinBounds(s.owner.blockPosition()), "owner within the border");
                }))
                .thenWaitUntil(() -> s.assertTicking(p))
                .thenExecute(s.fx.step(() -> {
                    be[0] = s.placeBusyFurnace(p[0]);
                    be[1] = s.placeBusyFurnace(p[1]);
                }))
                .thenIdle(4)
                .thenExecute(s.fx.step(() -> w[0] = Window.start(s, 16, be)))
                .thenWaitUntil(() -> Window.assertDone(helper, w[0]))
                .thenExecute(s.fx.step(() -> {
                    helper.assertValueEqual(w[0].total(0), rate * 4, "inside furnace's steps over 16 ticks");
                    helper.assertValueEqual(w[0].total(1), 0, "outside furnace's steps over 16 ticks");
                    helper.assertTrue(BlockEntityStepper.hasClockAt(s.level(), p[0]), "inside furnace has a clock");
                    helper.assertFalse(BlockEntityStepper.hasClockAt(s.level(), p[1]), "outside furnace has no clock");
                    helper.assertValueEqual(BlockEntityStepper.phaseAt(s.level(), p[1]), 0, "outside furnace's phase");
                    if (rate != FAST) {
                        return;
                    }
                    // Move the border during the inside furnace's second step of the next tick.
                    ServerLevel level = s.level();
                    int[] start = {-1};
                    int[] ticks = {0};
                    TickProbe.everyLevelTick(level, false, () -> {
                        start[0] = s.counter.count(be[0]);
                        s.counter.after = stepped -> {
                            if (stepped == be[0] && s.counter.count(be[0]) - start[0] == 2) {
                                s.counter.after = null;
                                setBorderEdge(border, p[0].getX() - 3, s.centre.z);
                            }
                        };
                        return true;
                    });
                    TickProbe.everyLevelTick(level, true, () -> {
                        ticks[0]++;
                        int n = s.counter.count(be[0]);
                        if (ticks[0] == 1) {
                            moved[0] = n - start[0];
                            start[0] = n;
                            return false;
                        }
                        moved[1] = n - start[0];
                        movedDone[0] = true;
                        return true;
                    });
                }))
                .thenWaitUntil(() -> helper.assertTrue(movedDone[0], "waiting for the border move"))
                .thenExecute(s.fx.step(() -> {
                    helper.assertTrue(TickProbe.takeError() == null, "probe task failed");
                    if (rate == FAST) {
                        helper.assertValueEqual(moved[0], 2, "steps in the tick the border moved mid-tick");
                        helper.assertValueEqual(moved[1], 0, "steps in the next tick");                    }
                    restore.run();
                }))
                .thenExecute(s::cleanup)
                .thenSucceed();
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Machines that go idle and wake (Lithium's sleeping block entities); these pass with and without such a mod

    /**
     * A hopper feeding a chest in a 4x field, loaded with 64 items between two ticks at the same time as an identical
     * control outside: after n ticks the inside hopper and chest equal the control's after 4n ticks (n = 10, 20, 30),
     * exactly (both take one local step per step, from the same state).
     */
    @GameTest(template = "empty", batch = "localtime_be_feed_fast", timeoutTicks = TIMEOUT)
    public static void hopperFeedingAChestAtFourTimesMatchesControl(GameTestHelper helper) {
        hopperFeedAgainstControl(helper, FAST);
    }

    /** The same at 1/4x: the inside after 4n ticks (n local steps: one in every 4 ticks) equals the control after n. */
    @GameTest(template = "empty", batch = "localtime_be_feed_quarter", timeoutTicks = TIMEOUT)
    public static void hopperFeedingAChestAtQuarterSpeedMatchesControl(GameTestHelper helper) {
        hopperFeedAgainstControl(helper, QUARTER);
    }

    private static void hopperFeedAgainstControl(GameTestHelper helper, int rate) {
        Setup s = new Setup(helper, rate);
        int total = 64;
        int last = 120;
        BlockPos[][] p = new BlockPos[2][2]; // [inside, control][hopper, chest]
        Container[][] box = new Container[2][2];
        FeedState[][] state = new FeedState[2][last + 1];
        boolean[] done = new boolean[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(s.fx.step(() -> {
                    Vec3 c = s.centre();
                    int out = ServerConfig.radius() + 6;
                    p[0][0] = at(c, 2, 0);
                    p[0][1] = at(c, 3, 0);
                    p[1][0] = at(c, out, 0);
                    p[1][1] = at(c, out + 1, 0);
                }))
                .thenWaitUntil(() -> {
                    s.assertTicking(p[0]);
                    s.assertTicking(p[1]);
                })
                .thenExecute(s.fx.step(() -> {
                    for (int i = 0; i < 2; i++) {
                        box[i][0] = (Container) s.blocks.place(p[i][0], hopper(Direction.EAST));
                        box[i][1] = (Container) s.blocks.place(p[i][1], Blocks.CHEST.defaultBlockState());
                    }
                }))
                .thenIdle(5) // empty and idle: next to Lithium both hoppers are asleep by now
                .thenExecute(s.fx.step(() -> {
                    int[] k = {0};
                    TickProbe.everyLevelTick(s.level(), true, () -> {
                        for (int i = 0; i < 2; i++) {
                            if (k[0] == 0) {
                                box[i][0].setItem(0, new ItemStack(Items.COBBLESTONE, total));
                            }
                            state[i][k[0]] = FeedState.of(box[i]);
                        }
                        if (k[0] == last) {
                            done[0] = true;
                            return true;
                        }
                        k[0]++;
                        return false;
                    });
                }))
                .thenWaitUntil(() -> helper.assertTrue(done[0], "waiting for the hoppers"))
                .thenExecute(s.fx.step(() -> {
                    helper.assertTrue(TickProbe.takeError() == null, "probe task failed");
                    for (int n = 10; n <= 30; n += 10) {
                        int inside = rate == FAST ? n : 4 * n;
                        int control = rate == FAST ? 4 * n : n;
                        helper.assertValueEqual(state[0][inside], state[1][control],
                                "inside after " + inside + " ticks vs control after " + control);
                    }
                    FeedState in = state[0][last];
                    FeedState out = state[1][last];
                    helper.assertValueEqual(in.hopper() + in.chest(), total, "items inside");
                    helper.assertValueEqual(out.hopper() + out.chest(), total, "items in the control");
                    helper.assertTrue(in.chest() > 0 && in.hopper() > 0, "inside is mid-transfer: " + in);
                    if (rate == FAST) {
                        helper.assertTrue(in.chest() > out.chest(), "inside moved more: " + in + " vs " + out);
                    } else {
                        helper.assertTrue(in.chest() < out.chest(), "inside moved less: " + in + " vs " + out);
                    }
                }))
                .thenExecute(s::cleanup)
                .thenSucceed();
    }

    /**
     * A hopper inside a 1/4x field that has gone idle (next to Lithium: asleep) is given 64 items during a tick on
     * which the field takes no step, together with an identical idle control hopper outside. From that tick on the
     * inside hopper takes exactly the field's steps in every tick (no step on the tick it was given the items, so its
     * first transfer falls on the field's next step), and after k of its steps hopper and chest equal the control's
     * after k of the control's steps.
     */
    @GameTest(template = "empty", batch = "localtime_be_wake_hopper_quarter", timeoutTicks = TIMEOUT)
    public static void idleHopperGivenItemsFollowsTheFieldAtQuarterSpeed(GameTestHelper helper) {
        wakeFollowsTheField(helper, QUARTER, false);
    }

    /** The same at 4x: four steps in the tick it is given the items, and every tick after. */
    @GameTest(template = "empty", batch = "localtime_be_wake_hopper_fast", timeoutTicks = TIMEOUT)
    public static void idleHopperGivenItemsFollowsTheFieldAtFourTimes(GameTestHelper helper) {
        wakeFollowsTheField(helper, FAST, false);
    }

    /**
     * A blast furnace inside a 1/4x field smelts one raw iron on two sticks (exactly enough fuel), goes out and idles
     * (next to Lithium: asleep), and is refilled during a tick on which the field takes no step, together with an
     * identical control outside that went through the same. From that tick on the inside furnace takes exactly the
     * field's steps in every tick, and after k of its steps its whole state equals the control's after k steps.
     */
    @GameTest(template = "empty", batch = "localtime_be_wake_furnace_quarter", timeoutTicks = 2 * TIMEOUT)
    public static void finishedFurnaceRefilledFollowsTheFieldAtQuarterSpeed(GameTestHelper helper) {
        wakeFollowsTheField(helper, QUARTER, true);
    }

    /** The same at 4x. */
    @GameTest(template = "empty", batch = "localtime_be_wake_furnace_fast", timeoutTicks = TIMEOUT)
    public static void finishedFurnaceRefilledFollowsTheFieldAtFourTimes(GameTestHelper helper) {
        wakeFollowsTheField(helper, FAST, true);
    }

    private static void wakeFollowsTheField(GameTestHelper helper, int rate, boolean furnace) {
        Setup s = new Setup(helper, rate);
        // Ticks in which every step of the inside machine is checked against the field (a 4x furnace finishes its
        // refill after 101 steps and would go idle again); local steps compared with the control; ticks sampled.
        int follow = rate == FAST ? 20 : 160;
        int compare = rate == FAST ? 80 : 40;
        int ticks = rate == FAST ? 80 : 160;
        String what = furnace ? "blast furnace" : "hopper";
        BlockPos[][] p = new BlockPos[2][2]; // [inside, control][machine, chest]
        BlockEntity[] m = new BlockEntity[2];
        Container[] chest = new Container[2];
        List<String> wrong = new ArrayList<>();
        List<Map<Integer, Object>> states = List.of(new java.util.HashMap<>(), new java.util.HashMap<>());
        boolean[] asleepBefore = new boolean[2];
        boolean[] done = new boolean[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(s.fx.step(() -> {
                    Vec3 c = s.centre();
                    int out = ServerConfig.radius() + 6;
                    p[0][0] = at(c, 2, 0);
                    p[0][1] = at(c, 3, 0);
                    p[1][0] = at(c, out, 0);
                    p[1][1] = at(c, out + 1, 0);
                }))
                .thenWaitUntil(() -> {
                    s.assertTicking(p[0]);
                    s.assertTicking(p[1]);
                })
                .thenExecute(s.fx.step(() -> {
                    for (int i = 0; i < 2; i++) {
                        if (furnace) {
                            m[i] = s.blocks.place(p[i][0], Blocks.BLAST_FURNACE.defaultBlockState());
                            loadSmeltOnce((AbstractFurnaceBlockEntity) m[i]);
                        } else {
                            m[i] = s.blocks.place(p[i][0], hopper(Direction.EAST));
                            chest[i] = (Container) s.blocks.place(p[i][1], Blocks.CHEST.defaultBlockState());
                        }
                    }
                }))
                .thenWaitUntil(() -> {
                    if (furnace) {
                        for (BlockEntity f : m) {
                            helper.assertTrue(((Container) f).getItem(2).getCount() == 1
                                    && !f.getBlockState().getValue(BlockStateProperties.LIT), "waiting for smelting");
                        }
                    }
                })
                .thenIdle(furnace ? 8 : 20) // idle: next to Lithium both machines are asleep by now
                .thenExecute(s.fx.step(() -> {
                    ServerLevel level = s.level();
                    int[] start = new int[2];
                    int[] cumulative = new int[2];
                    int[] t = {-1};
                    // At the start of a tick (after the snapshot, so during the level's tick) on which the inside
                    // machine's field takes no step (at 4x every tick has four).
                    TickProbe.everyLevelTick(level, false, () -> {
                        if (rate == QUARTER && BlockEntityStepper.stepsThisTick(level, p[0][0]) != 0) {
                            return false;
                        }
                        for (int i = 0; i < 2; i++) {
                            asleepBefore[i] = !awake(level, p[i][0]);
                            if (furnace) {
                                loadSmeltOnce((AbstractFurnaceBlockEntity) m[i]);
                            } else {
                                ((Container) m[i]).setItem(0, new ItemStack(Items.COBBLESTONE, 64));
                            }
                            start[i] = s.counter.count(m[i]);
                            states.get(i).put(0, machineState(m[i], chest[i]));
                        }
                        t[0] = 0;
                        LocalTime.LOGGER.info("LocalTime GameTest: idle {} given work at rate {}; asleep before: "
                                + "inside {}, control {}", what, rate, asleepBefore[0], asleepBefore[1]);
                        return true;
                    });
                    TickProbe.everyLevelTick(level, true, () -> {
                        if (t[0] < 0) {
                            return false;
                        }
                        t[0]++;
                        int before = cumulative[0];
                        for (int i = 0; i < 2; i++) {
                            cumulative[i] = s.counter.count(m[i]) - start[i];
                            states.get(i).putIfAbsent(cumulative[i], machineState(m[i], chest[i]));
                        }
                        int expected = BlockEntityStepper.stepsThisTick(level, p[0][0]);
                        if (t[0] <= follow && cumulative[0] - before != expected && wrong.size() < 10) {
                            wrong.add("tick " + t[0] + " after the wake: " + (cumulative[0] - before)
                                    + " steps, field " + expected);
                        }
                        if (t[0] == ticks) {
                            done[0] = true;
                            return true;
                        }
                        return false;
                    });
                }))
                .thenWaitUntil(() -> helper.assertTrue(done[0], "waiting for the " + what))
                .thenExecute(s.fx.step(() -> {
                    helper.assertTrue(TickProbe.takeError() == null, "probe task failed");
                    helper.assertTrue(wrong.isEmpty(), what + " did not follow the field after waking: " + wrong);
                    int compared = 0;
                    for (int k = 0; k <= compare; k++) {
                        Object inside = states.get(0).get(k);
                        Object control = states.get(1).get(k);
                        if (inside != null && control != null) {
                            helper.assertValueEqual(inside, control, what + " after " + k + " local steps vs control");
                            compared++;
                        }
                    }
                    int minimum = rate == FAST ? compare / 4 + 1 : compare + 1;
                    helper.assertTrue(compared >= minimum, "states compared: " + compared);
                    Object end = states.get(0).get(compare);
                    if (furnace) {
                        helper.assertTrue(((FurnaceState) end).cookTime() > 0, "inside furnace cooking: " + end);
                    } else {
                        helper.assertTrue(((FeedState) end).chest() >= 5, "inside hopper transferred: " + end);
                    }
                }))
                .thenExecute(s::cleanup)
                .thenSucceed();
    }

    /** One raw iron and two sticks: a blast furnace smelts it in 100 steps and goes out on the 101st. */
    private static void loadSmeltOnce(AbstractFurnaceBlockEntity furnace) {
        furnace.setItem(0, new ItemStack(Items.RAW_IRON, 1));
        furnace.setItem(1, new ItemStack(Items.STICK, 2));
        furnace.setChanged();
    }

    /**
     * Review of the Lithium work, item 1: in a 4x field, a busy furnace that comes before an identical control in tick
     * order is put to sleep and woken again (rebound to a stand-in ticker and back, the way Lithium does it) in round
     * one, right after it has taken its round-one step. It takes exactly its four steps that tick, one per round, and
     * the same in the following ticks; its state equals the control's at the end of every tick.
     */
    @GameTest(template = "empty", batch = "localtime_be_rewake_round1", timeoutTicks = TIMEOUT)
    public static void machineSleptAndWokenInRoundOneStepsOncePerRound(GameTestHelper helper) {
        sleepAndWakeMidTick(helper, 1);
    }

    /** The same in round two, after its round-two step: its plan resumes at round three, not again at round two. */
    @GameTest(template = "empty", batch = "localtime_be_rewake_round2", timeoutTicks = TIMEOUT)
    public static void machineSleptAndWokenInRoundTwoStepsOncePerRound(GameTestHelper helper) {
        sleepAndWakeMidTick(helper, 2);
    }

    private static void sleepAndWakeMidTick(GameTestHelper helper, int round) {
        Setup s = new Setup(helper, FAST);
        BlockPos[] p = new BlockPos[2]; // [machine, control]: the machine is placed first, so it ticks first
        AbstractFurnaceBlockEntity[] m = new AbstractFurnaceBlockEntity[2];
        List<Integer> rounds = new ArrayList<>(); // rounds of the machine's ticker calls in the current tick
        List<String> wrong = new ArrayList<>();
        int[] t = {-1};
        boolean[] armed = new boolean[1];
        boolean[] slept = new boolean[1];
        boolean[] done = new boolean[1];
        int last = 4; // tick 0: baseline, tick 1: sleep and wake, ticks 2 to 4: after
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(s.fx.step(() -> {
                    Vec3 c = s.centre();
                    p[0] = at(c, 2, 0);
                    p[1] = at(c, 3, 0);
                }))
                .thenWaitUntil(() -> s.assertTicking(p))
                .thenExecute(s.fx.step(() -> {
                    for (int i = 0; i < 2; i++) {
                        m[i] = (AbstractFurnaceBlockEntity) s.placeBusyFurnace(p[i]);
                    }
                }))
                .thenWaitUntil(() -> {
                    for (AbstractFurnaceBlockEntity f : m) {
                        helper.assertTrue(f.getBlockState().getValue(BlockStateProperties.LIT), "waiting for lit");
                    }
                })
                .thenIdle(4)
                .thenExecute(s.fx.step(() -> {
                    ServerLevel level = s.level();
                    helper.assertValueEqual(FurnaceState.of(m[0]), FurnaceState.of(m[1]), "machine vs control");
                    s.counter.after = be -> {
                        if (t[0] < 0) {
                            return;
                        }
                        int r = BlockEntityStepper.stepRound(be);
                        if (be == m[0]) {
                            rounds.add(r);
                        } else if (be == m[1] && armed[0] && r == round) {
                            armed[0] = false; // the machine has taken this round's step; the control is next
                            slept[0] = true;
                            sleepAndWake(level, p[0]);
                        }
                    };
                    TickProbe.everyLevelTick(level, false, () -> {
                        t[0]++;
                        rounds.clear();
                        armed[0] = t[0] == 1;
                        return t[0] == last;
                    });
                    TickProbe.everyLevelTick(level, true, () -> {
                        int steps = BlockEntityStepper.stepsThisTick(level, p[0]);
                        List<Integer> expected = new ArrayList<>();
                        for (int r = 1; r <= steps; r++) {
                            expected.add(r);
                        }
                        List<Integer> got = new ArrayList<>(rounds);
                        java.util.Collections.sort(got);
                        if (t[0] == 1) {
                            LocalTime.LOGGER.info("LocalTime GameTest: machine slept and woken in round {}: its "
                                    + "ticker calls by round {}, field {}", round, got, steps);
                        }
                        if (!got.equals(expected)) {
                            wrong.add("tick " + t[0] + ": calls by round " + got + ", field " + steps);
                        }
                        FurnaceState in = FurnaceState.of(m[0]);
                        FurnaceState control = FurnaceState.of(m[1]);
                        if (!in.equals(control)) {
                            wrong.add("tick " + t[0] + ": " + in + " vs control " + control);
                        }
                        if (t[0] == last) {
                            done[0] = true;
                            return true;
                        }
                        return false;
                    });
                }))
                .thenWaitUntil(() -> helper.assertTrue(done[0], "waiting for the ticks"))
                .thenExecute(s.fx.step(() -> {
                    helper.assertTrue(TickProbe.takeError() == null, "probe task failed");
                    helper.assertTrue(slept[0], "the sleep and wake did not happen");
                    helper.assertTrue(wrong.isEmpty(), "machine woken in round " + round + ": " + wrong);
                    helper.assertTrue(awake(s.level(), p[0]), "machine awake at the end");
                }))
                .thenExecute(s::cleanup)
                .thenSucceed();
    }

    /**
     * Rebinds the live wrapper at {@code pos} to a no-op stand-in ticker and straight back to its bound ticker: what
     * Lithium does when a block entity goes to sleep and is woken. The stand-in keeps the position (unlike Lithium's,
     * whose {@code null} position its own mixin filters out), so it is safe even if vanilla's loop met it.
     */
    private static void sleepAndWake(ServerLevel level, BlockPos pos) {
        Object live = ((TickerViews.ChunkTickers) level.getChunkAt(pos)).localtime$tickersInLevel().get(pos);
        TickerViews.Wrapper wrapper = (TickerViews.Wrapper) live;
        TickingBlockEntity bound = wrapper.localtime$bound();
        BlockPos standPos = pos.immutable();
        wrapper.localtime$rebind(new TickingBlockEntity() {
            @Override
            public void tick() {
            }

            @Override
            public boolean isRemoved() {
                return false;
            }

            @Override
            public BlockPos getPos() {
                return standPos;
            }

            @Override
            public String getType() {
                return "localtime_test_sleeping";
            }
        });
        wrapper.localtime$rebind(bound);
    }

    private static Object machineState(BlockEntity machine, Container chest) {
        if (machine instanceof AbstractFurnaceBlockEntity f) {
            return FurnaceState.of(f);
        }
        return FeedState.of(new Container[] {(Container) machine, chest});
    }

    /** A static world border whose east edge is at block x {@code edgeX}, reaching 1000 blocks west and north-south. */
    private static void setBorderEdge(WorldBorder border, int edgeX, double centreZ) {
        border.setCenter(edgeX - 1000.0, centreZ);
        border.setSize(2000.0);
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

        /**
         * A furnace kept busy (lit, cooking) for the whole test, so it is a step counter that a mod putting idle block
         * entities to sleep (Lithium) leaves awake. Steps are counted the same way; only the furnace's work differs.
         */
        BlockEntity placeBusyFurnace(BlockPos pos) {
            BlockEntity be = blocks.place(pos, Blocks.FURNACE.defaultBlockState());
            keepBusy(be);
            return be;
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

    /** Items in a hopper and the chest it feeds, and the hopper's transfer cooldown. */
    private record FeedState(int hopper, int chest, int cooldown) {
        /** {@code pair} is hopper, chest. */
        static FeedState of(Container[] pair) {
            return new FeedState(count(pair[0], Items.COBBLESTONE), count(pair[1], Items.COBBLESTONE),
                    ChainState.cooldown(pair[0]));
        }
    }

    /** Items in the two hoppers A and B of a loop, and their transfer cooldowns. */
    private record LoopState(int a, int b, int coolA, int coolB) {
        static LoopState of(Container[] loop) {
            return new LoopState(count(loop[0], Items.COBBLESTONE), count(loop[1], Items.COBBLESTONE),
                    ChainState.cooldown(loop[0]), ChainState.cooldown(loop[1]));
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
