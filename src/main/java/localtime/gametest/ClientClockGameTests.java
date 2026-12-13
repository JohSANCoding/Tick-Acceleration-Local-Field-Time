package localtime.gametest;

import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import localtime.LocalTime;
import localtime.field.ActivationResult;
import localtime.step.MiningProgress;
import localtime.step.PlayerStepper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * GameTests for unit W3b's server rules. Rule V2: a client in a fast field may finish a quick block within one server
 * tick (its START and STOP arrive between the same two server ticks); the server accepts the STOP at 4x and 8x, and
 * still defers it at normal rate. A survival player with a stone shovel breaks dirt at 0.267 per step (4 steps):
 * at STOP vanilla needs {@code 0.267 * (j + 1) >= 0.7}, with {@code j = 0} here, plus up to {@code N - 1} slack steps,
 * one budget per player per server tick shared by all its STOP actions (round 2).
 *
 * <p>Rule V1 (the movement packet cap) has no GameTest: the mock players' connection driver
 * ({@link ConnectionDriver}) discards the outbound teleport that every placed player gets, so a test could not
 * acknowledge it, and until then {@code handleMovePlayer} ignores every movement packet. It is covered by
 * {@code AllowanceWindowTest}.
 *
 * <p>The players are not driven: only their level path runs, which is where the mining clock is stepped. Each test has
 * its own batch: fields are per dimension.
 */
@GameTestHolder(LocalTime.MODID)
@PrefixGameTestTemplate(false)
public final class ClientClockGameTests {
    private ClientClockGameTests() {
    }

    @GameTest(template = "empty", batch = "localtime_w3b_quick_break_fast", timeoutTicks = 300)
    public static void quickBreakAcceptedAtStopAtFourTimes(GameTestHelper helper) {
        quickBreak(helper, 16);
    }

    @GameTest(template = "empty", batch = "localtime_w3b_quick_break_eight", timeoutTicks = 300)
    public static void quickBreakAcceptedAtStopAtEightTimes(GameTestHelper helper) {
        quickBreak(helper, 32);
    }

    private static void quickBreak(GameTestHelper helper, int rate) {
        TestFixture fx = new TestFixture(helper);
        ServerLevel level = helper.getLevel();
        BlockPos subjectFeet = helper.absolutePos(BlockPos.ZERO).above(40);
        BlockPos controlFeet = subjectFeet.east(48);
        Map<BlockPos, BlockState> saved = new LinkedHashMap<>();
        fx.onCleanup(() -> {
            List<Map.Entry<BlockPos, BlockState>> entries = new ArrayList<>(saved.entrySet());
            for (int i = entries.size() - 1; i >= 0; i--) {
                level.setBlock(entries.get(i).getKey(), entries.get(i).getValue(), Block.UPDATE_ALL);
            }
            for (ItemEntity e : level.getEntitiesOfClass(ItemEntity.class,
                    new AABB(subjectFeet).inflate(60, 10, 60).move(24, 0, 0))) {
                e.discard();
            }
        });
        fx.forceChunksAround(Vec3.atCenterOf(subjectFeet).add(24, 0, 0), 48);
        BlockPos[] feet = {subjectFeet, controlFeet};
        BlockPos[] target = new BlockPos[2];
        ServerPlayer[] p = new ServerPlayer[2];
        for (int i = 0; i < 2; i++) {
            for (int x = -1; x <= 1; x++) {
                for (int z = -1; z <= 1; z++) {
                    set(level, saved, feet[i].offset(x, -1, z), Blocks.STONE.defaultBlockState());
                }
            }
            target[i] = feet[i].east();
            set(level, saved, target[i], Blocks.DIRT.defaultBlockState());
            p[i] = survivalPlayer(fx, i == 0 ? "lt-quick" : "lt-quick-ctl", i == 0, feet[i]);
            p[i].setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STONE_SHOVEL));
        }
        helper.startSequence()
                .thenWaitUntil(() -> fx.assertEntityTicking(p[0], p[1]))
                .thenExecute(fx.step(() -> helper.assertValueEqual(fx.manager.activate(p[0], rate),
                        ActivationResult.ACTIVATED, "activation")))
                .thenIdle(3)
                .thenExecute(fx.step(() -> {
                    helper.assertValueEqual(PlayerStepper.stepsThisTick(p[0]), rate / 4, "subject's allowance");
                    helper.assertValueEqual(PlayerStepper.stepsThisTick(p[1]), 1, "control's allowance");
                    for (int i = 0; i < 2; i++) {
                        p[i].setOnGround(true); // not driven, so never landed by its own movement
                        action(p[i], target[i], ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK);
                        action(p[i], target[i], ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK);
                    }
                    helper.assertTrue(level.getBlockState(target[0]).isAir(),
                            "at " + rate + " quarters the STOP in the same server tick must break the block");
                    helper.assertTrue(level.getBlockState(target[1]).is(Blocks.DIRT),
                            "at normal rate the same STOP must not break the block early");
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    /**
     * Rule V2, round 2 (review point 4): the slack is one budget of {@code N - 1} steps per player per server tick. At
     * 4x (budget 3) two adjacent dirt blocks, each with START and STOP in the same server tick: the first STOP needs 2
     * extra steps and is accepted; the second would need 2 more but only 1 is left, so it is not accepted at STOP (it
     * is left to vanilla's delayed destroy).
     */
    @GameTest(template = "empty", batch = "localtime_w3b_shared_slack", timeoutTicks = 300)
    public static void miningSlackSharedAcrossBlocksInOneServerTick(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        ServerLevel level = helper.getLevel();
        BlockPos feet = helper.absolutePos(BlockPos.ZERO).above(40);
        Map<BlockPos, BlockState> saved = new LinkedHashMap<>();
        fx.onCleanup(() -> {
            List<Map.Entry<BlockPos, BlockState>> entries = new ArrayList<>(saved.entrySet());
            for (int i = entries.size() - 1; i >= 0; i--) {
                level.setBlock(entries.get(i).getKey(), entries.get(i).getValue(), Block.UPDATE_ALL);
            }
            for (ItemEntity e : level.getEntitiesOfClass(ItemEntity.class, new AABB(feet).inflate(10))) {
                e.discard();
            }
        });
        fx.forceChunksAround(Vec3.atCenterOf(feet), 16);
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                set(level, saved, feet.offset(x, -1, z), Blocks.STONE.defaultBlockState());
            }
        }
        BlockPos first = feet.east();
        BlockPos second = first.south();
        set(level, saved, first, Blocks.DIRT.defaultBlockState());
        set(level, saved, second, Blocks.DIRT.defaultBlockState());
        ServerPlayer p = survivalPlayer(fx, "lt-shared", true, feet);
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STONE_SHOVEL));
        helper.startSequence()
                .thenWaitUntil(() -> fx.assertEntityTicking(p))
                .thenExecute(fx.step(() -> helper.assertValueEqual(fx.manager.activate(p, 16),
                        ActivationResult.ACTIVATED, "activation")))
                .thenIdle(3)
                .thenExecute(fx.step(() -> {
                    helper.assertValueEqual(PlayerStepper.stepsThisTick(p), 4, "allowance at 4x");
                    p.setOnGround(true);
                    action(p, first, ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK);
                    action(p, first, ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK);
                    helper.assertTrue(level.getBlockState(first).isAir(), "the first block is accepted at STOP");
                    action(p, second, ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK);
                    action(p, second, ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK);
                    helper.assertTrue(level.getBlockState(second).is(Blocks.DIRT),
                            "the second block must not be accepted early: the tick's slack is spent");
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    // ------------------------------------------------------------------------------------------------------------
    // Unit W3d: mining progress accumulated per step

    /**
     * Rules M1 to M5 at 1/4x, a stone shovel on dirt (0.267 per step on the ground, a fifth of that in the air), each
     * action between two server ticks, counted in mining-clock calls ({@code gameTicks}) of each player:
     * <ol>
     * <li>A: START on the ground, 2 calls on the ground, then in the air, 4 calls, STOP: three samples on the ground and
     * four in the air (1.013) are accepted at STOP; vanilla prices all seven at the air speed (0.373) and defers it, as
     * the control outside every field does.</li>
     * <li>B: START and STOP at once on the ground (refused: a delayed break), 1 more call on the ground, then the air:
     * the delayed break completes by accumulation after exactly the calls the accumulator predicts (10), the control's
     * after vanilla's (18).</li>
     * <li>C: START, 2 calls, ABORT; 8 calls later the block is still there.</li>
     * </ol>
     * Each break drops exactly one dirt and costs the shovel exactly one point of durability. The players are not
     * driven (no living step runs), so their ground state is only what the test sets.
     */
    @GameTest(template = "empty", batch = "localtime_w3d_mining_accumulation", timeoutTicks = 900)
    public static void miningAccumulatesPerStepAtQuarterRate(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        ServerLevel level = helper.getLevel();
        BlockPos subjectFeet = helper.absolutePos(BlockPos.ZERO).above(40);
        BlockPos controlFeet = subjectFeet.east(48);
        Map<BlockPos, BlockState> saved = new LinkedHashMap<>();
        fx.onCleanup(() -> {
            List<Map.Entry<BlockPos, BlockState>> entries = new ArrayList<>(saved.entrySet());
            for (int i = entries.size() - 1; i >= 0; i--) {
                level.setBlock(entries.get(i).getKey(), entries.get(i).getValue(), Block.UPDATE_ALL);
            }
            for (ItemEntity e : level.getEntitiesOfClass(ItemEntity.class,
                    new AABB(subjectFeet).inflate(60, 10, 60).move(24, 0, 0))) {
                e.discard();
            }
        });
        fx.forceChunksAround(Vec3.atCenterOf(subjectFeet).add(24, 0, 0), 48);
        BlockPos[] feet = {subjectFeet, controlFeet};
        Miner[] m = new Miner[2];
        for (int i = 0; i < 2; i++) {
            for (int x = -3; x <= 3; x++) {
                for (int z = -3; z <= 3; z++) {
                    set(level, saved, feet[i].offset(x, -1, z), Blocks.STONE.defaultBlockState());
                }
            }
            BlockPos[] blocks = {feet[i].east(), feet[i].west(), feet[i].north()};
            for (BlockPos b : blocks) {
                set(level, saved, b, Blocks.DIRT.defaultBlockState());
            }
            ServerPlayer p = survivalPlayer(fx, i == 0 ? "lt-acc" : "lt-acc-ctl", true, feet[i]);
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STONE_SHOVEL));
            m[i] = new Miner(p, blocks);
        }
        float[] speeds = new float[2]; // per step on the ground, in the air
        helper.startSequence()
                .thenWaitUntil(() -> fx.assertEntityTicking(m[0].player, m[1].player))
                .thenExecute(fx.step(() -> helper.assertValueEqual(fx.manager.activate(m[0].player, 1),
                        ActivationResult.ACTIVATED, "activation")))
                .thenIdle(3)
                .thenExecute(fx.step(() -> {
                    ServerPlayer p = m[0].player;
                    p.setOnGround(true);
                    speeds[0] = Blocks.DIRT.defaultBlockState().getDestroyProgress(p, level, m[0].blocks[0]);
                    p.setOnGround(false);
                    speeds[1] = Blocks.DIRT.defaultBlockState().getDestroyProgress(p, level, m[0].blocks[0]);
                    helper.assertTrue(Math.abs(speeds[1] * 5.0F - speeds[0]) < 1e-6F && speeds[0] > 0.26F
                            && speeds[0] < 0.27F, "speeds on the ground and in the air: " + speeds[0] + ", " + speeds[1]);
                    ConnectionDriver.afterEachServerTick(() -> {
                        boolean done = true;
                        for (Miner miner : m) {
                            done &= miner.next(level);
                        }
                        return done;
                    });
                }))
                .thenWaitUntil(() -> helper.assertTrue(m[0].stage == Miner.DONE && m[1].stage == Miner.DONE,
                        "waiting for both players (stages " + m[0].stage + ", " + m[1].stage + ")"))
                .thenExecute(fx.step(() -> {
                    Throwable error = ConnectionDriver.takeError();
                    helper.assertTrue(error == null, "after-tick task failed: " + error);
                    // B's expected calls: the accumulator's (subject), vanilla's whole-break price (control).
                    MiningProgress expect = new MiningProgress();
                    expect.seed(speeds[0]);
                    expect.add(speeds[0]);
                    int subjectCalls = 1;
                    while (expect.value() < MiningProgress.COMPLETE_THRESHOLD) {
                        expect.add(speeds[1]);
                        subjectCalls++;
                    }
                    int controlCalls = 1;
                    while (speeds[1] * (float) (controlCalls + 1) < 1.0F) {
                        controlCalls++;
                    }
                    Miner s = m[0];
                    Miner c = m[1];
                    helper.assertTrue(s.acceptedAtStop, "A: three samples on the ground and four in the air must be"
                            + " accepted at STOP");
                    helper.assertFalse(c.acceptedAtStop, "A: the control (vanilla) prices it all in the air");
                    helper.assertTrue(s.refusedB && c.refusedB, "B: refused at STOP (a delayed break)");
                    helper.assertValueEqual(subjectCalls, 10, "B: the accumulator's prediction");
                    helper.assertValueEqual(s.callsB, subjectCalls, "B: subject's delayed break completes by"
                            + " accumulation");
                    helper.assertValueEqual(c.callsB, controlCalls, "B: control's delayed break (vanilla)");
                    for (Miner miner : m) {
                        String who = miner == s ? "subject" : "control";
                        helper.assertValueEqual(miner.dropsAfterA, 1, who + ": dirt after A");
                        helper.assertValueEqual(miner.damageAfterA, 1, who + ": shovel damage after A");
                        helper.assertValueEqual(miner.dropsAfterB, 2, who + ": dirt after B");
                        helper.assertValueEqual(miner.damageAfterB, 2, who + ": shovel damage after B");
                        helper.assertTrue(miner.cStanding, who + ": C must stand after ABORT");
                        helper.assertValueEqual(miner.dropsAtEnd, 2, who + ": dirt at the end");
                        helper.assertValueEqual(miner.damageAtEnd, 2, who + ": shovel damage at the end");
                    }
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    /**
     * Review fix B at 1/4x, a stone shovel, subject and control (outside every field) doing the same actions between
     * server ticks, counted in their own mining-clock calls:
     * <ol>
     * <li>START on dirt, 2 calls (0.8 accumulated on dirt), then the dirt is replaced by oak planks and STOP is sent:
     * vanilla prices the 3 samples at the planks' speed (0.05) and refuses, so the planks must not be removed at STOP
     * nor during the 20 calls of the delayed break that follow.</li>
     * <li>START and STOP on dirt (refused: a delayed break), 1 call (0.533 on dirt), then the dirt is replaced by oak
     * planks: in 30 more calls vanilla's delayed break reaches only 33 planks samples (0.55), so the planks must stand;
     * old credit plus the planks' samples would have reached 1.0 after 28.</li>
     * </ol>
     * No planks and no dirt drop, and the shovel takes no damage, for either player.
     */
    @GameTest(template = "empty", batch = "localtime_w3d_mining_block", timeoutTicks = 900)
    public static void miningProgressBelongsToTheBlockItWasEarnedOn(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        ServerLevel level = helper.getLevel();
        Pair pair = minerPair(helper, fx, level, "lt-blk");
        Script[] s = new Script[2];
        for (int i = 0; i < 2; i++) {
            BlockPos east = pair.feet[i].east();
            BlockPos west = pair.feet[i].west();
            Script sc = new Script(pair.players[i]);
            sc.at(0, p -> {
                p.setOnGround(true);
                action(p, east, ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK);
            });
            sc.at(2, p -> {
                level.setBlock(east, Blocks.OAK_PLANKS.defaultBlockState(), Block.UPDATE_ALL);
                action(p, east, ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK);
                sc.flag("planks stand after STOP", level.getBlockState(east).is(Blocks.OAK_PLANKS));
            });
            sc.at(20, p -> {
                sc.flag("planks stand after 20 delayed calls", level.getBlockState(east).is(Blocks.OAK_PLANKS));
                level.setBlock(east, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL); // ends the delayed break
            });
            sc.at(1, p -> {
                action(p, west, ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK);
                action(p, west, ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK);
                sc.flag("dirt refused at once", level.getBlockState(west).is(Blocks.DIRT));
            });
            sc.at(1, p -> level.setBlock(west, Blocks.OAK_PLANKS.defaultBlockState(), Block.UPDATE_ALL));
            sc.at(30, p -> {
                sc.flag("planks stand after 30 more delayed calls", level.getBlockState(west).is(Blocks.OAK_PLANKS));
                level.setBlock(west, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            });
            sc.at(1, p -> {
                sc.drops = count(level, p, Items.OAK_PLANKS) + count(level, p, Items.DIRT);
                sc.damage = p.getMainHandItem().getDamageValue();
            });
            s[i] = sc;
        }
        runScripts(helper, fx, pair, s, (subject, control) -> {
            helper.assertValueEqual(subject.flags, control.flags, "subject vs control (vanilla)");
            for (Script sc : s) {
                for (Map.Entry<String, Boolean> e : sc.flags.entrySet()) {
                    helper.assertTrue(e.getValue(), (sc == subject ? "subject: " : "control: ") + e.getKey());
                }
                helper.assertValueEqual(sc.drops, 0, "drops");
                helper.assertValueEqual(sc.damage, 0, "shovel damage");
            }
        });
    }

    /**
     * Review fix D at 1/4x: START and STOP on dirt A (refused: a delayed break), then START on dirt B at once. Vanilla's
     * next clock calls visit only A, which completes after 3 calls (4 samples); B's {@code gameTicks} count runs on, so
     * B's STOP right after is priced at 4 samples (1.067) and accepted, for the control as for the subject. One dirt
     * and one point of shovel damage per block.
     */
    @GameTest(template = "empty", batch = "localtime_w3d_mining_overlap", timeoutTicks = 900)
    public static void breakStartedDuringADelayedBreakKeepsItsSteps(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        ServerLevel level = helper.getLevel();
        Pair pair = minerPair(helper, fx, level, "lt-ovl");
        Script[] s = new Script[2];
        for (int i = 0; i < 2; i++) {
            BlockPos a = pair.feet[i].east();
            BlockPos b = pair.feet[i].west();
            Script sc = new Script(pair.players[i]);
            sc.at(0, p -> {
                p.setOnGround(true);
                action(p, a, ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK);
                action(p, a, ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK);
                sc.flag("A refused at once", level.getBlockState(a).is(Blocks.DIRT));
                action(p, b, ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK);
            });
            sc.at(2, p -> sc.flag("A stands after 2 calls", level.getBlockState(a).is(Blocks.DIRT)));
            sc.at(1, p -> {
                sc.flag("A completes on its 3rd delayed call", level.getBlockState(a).isAir());
                action(p, b, ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK);
                sc.flag("B accepted at STOP", level.getBlockState(b).isAir());
            });
            sc.at(1, p -> {
                sc.drops = count(level, p, Items.DIRT);
                sc.damage = p.getMainHandItem().getDamageValue();
            });
            s[i] = sc;
        }
        runScripts(helper, fx, pair, s, (subject, control) -> {
            helper.assertValueEqual(subject.flags, control.flags, "subject vs control (vanilla)");
            for (Script sc : s) {
                for (Map.Entry<String, Boolean> e : sc.flags.entrySet()) {
                    helper.assertTrue(e.getValue(), (sc == subject ? "subject: " : "control: ") + e.getKey());
                }
                helper.assertValueEqual(sc.drops, 2, "dirt drops");
                helper.assertValueEqual(sc.damage, 2, "shovel damage");
            }
        });
    }

    /**
     * Review round 2, the reviewer's sequence at 1/4x: START and STOP on dirt A (refused: a delayed break), START on dirt
     * B at once, on the ground for A's three clock calls (A completes on the third), then in the air for four calls,
     * then STOP on B. B has earned START's sample plus 3 on the ground and 4 in the air, 4 x 0.2667 + 4 x 0.0533 =
     * 1.28: it must be accepted at STOP. The subject is checked against these fractions, not against the control:
     * vanilla prices the whole break at STOP's (air) speed, 8 x 0.0533 = 0.43, and refuses it, so the control is only
     * checked to do exactly that. The subject gets one dirt and one point of shovel damage per block.
     */
    @GameTest(template = "empty", batch = "localtime_w3d_mining_overlap_speed", timeoutTicks = 900)
    public static void breakStartedDuringADelayedBreakIsPricedPerStep(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        ServerLevel level = helper.getLevel();
        Pair pair = minerPair(helper, fx, level, "lt-ovs");
        Script[] s = new Script[2];
        float[] speeds = new float[2]; // per step on the ground, in the air
        for (int i = 0; i < 2; i++) {
            BlockPos a = pair.feet[i].east();
            BlockPos b = pair.feet[i].west();
            Script sc = new Script(pair.players[i]);
            boolean subject = i == 0;
            sc.at(0, p -> {
                p.setOnGround(true);
                if (subject) {
                    speeds[0] = Blocks.DIRT.defaultBlockState().getDestroyProgress(p, level, b);
                    p.setOnGround(false);
                    speeds[1] = Blocks.DIRT.defaultBlockState().getDestroyProgress(p, level, b);
                    p.setOnGround(true);
                }
                action(p, a, ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK);
                action(p, a, ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK);
                sc.flag("A refused at once", level.getBlockState(a).is(Blocks.DIRT));
                action(p, b, ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK);
            });
            sc.at(3, p -> {
                sc.flag("A completes on its 3rd delayed call", level.getBlockState(a).isAir());
                p.setOnGround(false); // B: 3 calls on the ground so far, now the air
            });
            sc.at(4, p -> {
                action(p, b, ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK);
                sc.flag("B accepted at STOP", level.getBlockState(b).isAir());
            });
            sc.at(1, p -> {
                sc.drops = count(level, p, Items.DIRT);
                sc.damage = p.getMainHandItem().getDamageValue();
            });
            s[i] = sc;
        }
        runScripts(helper, fx, pair, s, (subject, control) -> {
            helper.assertTrue(Math.abs(speeds[1] * 5.0F - speeds[0]) < 1e-6F && speeds[0] > 0.26F && speeds[0] < 0.27F,
                    "speeds on the ground and in the air: " + speeds[0] + ", " + speeds[1]);
            float earned = 4 * speeds[0] + 4 * speeds[1];
            helper.assertTrue(earned >= MiningProgress.STOP_THRESHOLD && Math.abs(earned - 1.28F) < 1e-4F,
                    "B earned " + earned);
            helper.assertTrue(8 * speeds[1] < MiningProgress.STOP_THRESHOLD, "vanilla's price at STOP refuses");
            helper.assertValueEqual(subject.flags.get("A refused at once"), Boolean.TRUE, "subject: A refused");
            helper.assertValueEqual(subject.flags.get("A completes on its 3rd delayed call"), Boolean.TRUE,
                    "subject: A completes on its 3rd call");
            helper.assertValueEqual(subject.flags.get("B accepted at STOP"), Boolean.TRUE,
                    "subject: B (1.28 earned per step) accepted at STOP");
            helper.assertValueEqual(subject.drops, 2, "subject: dirt drops");
            helper.assertValueEqual(subject.damage, 2, "subject: shovel damage");
            helper.assertValueEqual(control.flags.get("A completes on its 3rd delayed call"), Boolean.TRUE,
                    "control: A completes on its 3rd call");
            helper.assertValueEqual(control.flags.get("B accepted at STOP"), Boolean.FALSE,
                    "control: vanilla reprices B at the air speed and refuses it");
        });
    }

    /** A subject (whose own 1/4x field covers it) and a control outside every field, each with dirt east and west. */
    private record Pair(BlockPos[] feet, ServerPlayer[] players) {
    }

    private static Pair minerPair(GameTestHelper helper, TestFixture fx, ServerLevel level, String name) {
        BlockPos subjectFeet = helper.absolutePos(BlockPos.ZERO).above(40);
        BlockPos controlFeet = subjectFeet.east(48);
        Map<BlockPos, BlockState> saved = new LinkedHashMap<>();
        fx.onCleanup(() -> {
            List<Map.Entry<BlockPos, BlockState>> entries = new ArrayList<>(saved.entrySet());
            for (int i = entries.size() - 1; i >= 0; i--) {
                level.setBlock(entries.get(i).getKey(), entries.get(i).getValue(), Block.UPDATE_ALL);
            }
            for (ItemEntity e : level.getEntitiesOfClass(ItemEntity.class,
                    new AABB(subjectFeet).inflate(60, 10, 60).move(24, 0, 0))) {
                e.discard();
            }
        });
        fx.forceChunksAround(Vec3.atCenterOf(subjectFeet).add(24, 0, 0), 48);
        BlockPos[] feet = {subjectFeet, controlFeet};
        ServerPlayer[] players = new ServerPlayer[2];
        for (int i = 0; i < 2; i++) {
            for (int x = -3; x <= 3; x++) {
                for (int z = -3; z <= 3; z++) {
                    set(level, saved, feet[i].offset(x, -1, z), Blocks.STONE.defaultBlockState());
                }
            }
            set(level, saved, feet[i].east(), Blocks.DIRT.defaultBlockState());
            set(level, saved, feet[i].west(), Blocks.DIRT.defaultBlockState());
            players[i] = survivalPlayer(fx, i == 0 ? name : name + "-ctl", true, feet[i]);
            players[i].setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STONE_SHOVEL));
        }
        return new Pair(feet, players);
    }

    /** Activates the subject's 1/4x field, runs both scripts between server ticks until done, then {@code check}. */
    private static void runScripts(GameTestHelper helper, TestFixture fx, Pair pair, Script[] s,
            java.util.function.BiConsumer<Script, Script> check) {
        helper.startSequence()
                .thenWaitUntil(() -> fx.assertEntityTicking(pair.players[0], pair.players[1]))
                .thenExecute(fx.step(() -> helper.assertValueEqual(fx.manager.activate(pair.players[0], 1),
                        ActivationResult.ACTIVATED, "activation")))
                .thenIdle(3)
                .thenExecute(fx.step(() -> ConnectionDriver.afterEachServerTick(() -> {
                    boolean done = true;
                    for (Script sc : s) {
                        done &= sc.next();
                    }
                    return done;
                })))
                .thenWaitUntil(() -> helper.assertTrue(s[0].done() && s[1].done(),
                        "waiting for both players (steps " + s[0].index + ", " + s[1].index + ")"))
                .thenExecute(fx.step(() -> {
                    Throwable error = ConnectionDriver.takeError();
                    helper.assertTrue(error == null, "after-tick task failed: " + error);
                    check.accept(s[0], s[1]);
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    /**
     * One player's scripted actions, run between server ticks: each step runs once the player's mining clock has made
     * the given number of calls since the previous step (0: at the same moment).
     */
    private static final class Script {
        private record Step(int calls, java.util.function.Consumer<ServerPlayer> action) {
        }

        final ServerPlayer player;
        private final List<Step> steps = new ArrayList<>();
        final Map<String, Boolean> flags = new LinkedHashMap<>();
        int index;
        int mark = Integer.MIN_VALUE;
        int drops = -1;
        int damage = -1;

        Script(ServerPlayer player) {
            this.player = player;
        }

        void at(int calls, java.util.function.Consumer<ServerPlayer> action) {
            steps.add(new Step(calls, action));
        }

        void flag(String what, boolean value) {
            flags.put(what, value);
        }

        boolean done() {
            return index >= steps.size();
        }

        boolean next() {
            if (mark == Integer.MIN_VALUE) {
                mark = gameTicks(player);
            }
            while (!done() && gameTicks(player) - mark >= steps.get(index).calls()) {
                steps.get(index).action().accept(player);
                mark = gameTicks(player);
                index++;
            }
            return done();
        }
    }

    private static int count(ServerLevel level, ServerPlayer player, net.minecraft.world.item.Item item) {
        int n = player.getInventory().countItem(item);
        for (ItemEntity e : level.getEntitiesOfClass(ItemEntity.class, new AABB(player.blockPosition()).inflate(8),
                e -> e.getItem().is(item))) {
            n += e.getItem().getCount();
        }
        return n;
    }

    /** One player's run through the three breaks of {@link #miningAccumulatesPerStepAtQuarterRate}. */
    private static final class Miner {
        static final int DONE = 8;
        final ServerPlayer player;
        final BlockPos[] blocks;
        int stage;
        int mark;
        boolean acceptedAtStop;
        boolean refusedB;
        int callsB = -1;
        boolean cStanding;
        int dropsAfterA;
        int damageAfterA;
        int dropsAfterB;
        int damageAfterB;
        int dropsAtEnd;
        int damageAtEnd;

        Miner(ServerPlayer player, BlockPos[] blocks) {
            this.player = player;
            this.blocks = blocks;
        }

        /** One step of the run, between two server ticks; true when done. */
        boolean next(ServerLevel level) {
            int calls = gameTicks(player) - mark;
            switch (stage) {
                case 0 -> {
                    player.setOnGround(true);
                    action(player, blocks[0], ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK);
                    mark = gameTicks(player);
                    stage = 1;
                }
                case 1 -> {
                    if (calls == 2) {
                        player.setOnGround(false); // three samples on the ground (START and 2 calls)
                        stage = 2;
                    }
                }
                case 2 -> {
                    if (calls == 6) {
                        action(player, blocks[0], ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK);
                        acceptedAtStop = level.getBlockState(blocks[0]).isAir();
                        stage = 3;
                    }
                }
                case 3 -> {
                    if (level.getBlockState(blocks[0]).isAir()) {
                        dropsAfterA = dirt(level);
                        damageAfterA = player.getMainHandItem().getDamageValue();
                        player.setOnGround(true);
                        action(player, blocks[1], ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK);
                        action(player, blocks[1], ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK);
                        refusedB = level.getBlockState(blocks[1]).is(Blocks.DIRT);
                        mark = gameTicks(player);
                        stage = 4;
                    }
                }
                case 4 -> {
                    if (calls == 1) {
                        player.setOnGround(false);
                        stage = 5;
                    }
                }
                case 5 -> {
                    if (level.getBlockState(blocks[1]).isAir()) {
                        callsB = calls;
                        dropsAfterB = dirt(level);
                        damageAfterB = player.getMainHandItem().getDamageValue();
                        player.setOnGround(true);
                        action(player, blocks[2], ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK);
                        mark = gameTicks(player);
                        stage = 6;
                    }
                }
                case 6 -> {
                    if (calls == 2) {
                        action(player, blocks[2], ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK);
                        mark = gameTicks(player);
                        stage = 7;
                    }
                }
                case 7 -> {
                    if (calls >= 8) {
                        cStanding = level.getBlockState(blocks[2]).is(Blocks.DIRT);
                        dropsAtEnd = dirt(level);
                        damageAtEnd = player.getMainHandItem().getDamageValue();
                        stage = DONE;
                    }
                }
                default -> {
                }
            }
            return stage == DONE;
        }

        private int dirt(ServerLevel level) {
            int n = player.getInventory().countItem(Items.DIRT);
            for (ItemEntity e : level.getEntitiesOfClass(ItemEntity.class, new AABB(player.blockPosition()).inflate(8),
                    e -> e.getItem().is(Items.DIRT))) {
                n += e.getItem().getCount();
            }
            return n;
        }
    }

    /** The mining clock ({@code ServerPlayerGameMode.gameTicks}): one per run of its {@code tick()}. */
    private static int gameTicks(ServerPlayer p) {
        try {
            java.lang.reflect.Field f = ServerPlayerGameMode.class.getDeclaredField("gameTicks");
            f.setAccessible(true);
            return f.getInt(p.gameMode);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("ServerPlayerGameMode.gameTicks", e);
        }
    }

    private static void action(ServerPlayer p, BlockPos pos, ServerboundPlayerActionPacket.Action action) {
        p.gameMode.handleBlockBreakAction(pos, action, Direction.UP, p.level().getMaxBuildHeight(), 0);
    }

    private static void set(ServerLevel level, Map<BlockPos, BlockState> saved, BlockPos pos, BlockState state) {
        BlockPos key = pos.immutable();
        saved.putIfAbsent(key, level.getBlockState(key));
        level.setBlock(key, state, Block.UPDATE_ALL);
    }

    /**
     * A survival mock player placed through the real player list (as {@code GameTestHelper.makeMockServerPlayerInLevel}
     * does, without its creative override), standing at the centre of {@code feet}.
     */
    private static ServerPlayer survivalPlayer(TestFixture fx, String name, boolean operator, BlockPos feet) {
        ServerLevel level = fx.level();
        CommonListenerCookie cookie = CommonListenerCookie.createInitial(new GameProfile(UUID.randomUUID(), name), false);
        ServerPlayer player = new ServerPlayer(level.getServer(), level, cookie.gameProfile(), cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        fx.adopt(player, operator);
        player.setGameMode(GameType.SURVIVAL);
        Vec3 at = Vec3.atBottomCenterOf(feet);
        player.teleportTo(level, at.x, at.y, at.z, 0.0F, 0.0F);
        player.setDeltaMovement(Vec3.ZERO);
        return player;
    }
}
