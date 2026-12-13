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
