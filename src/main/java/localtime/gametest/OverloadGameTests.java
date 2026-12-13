package localtime.gametest;

import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import localtime.LocalTime;
import localtime.config.ServerConfig;
import localtime.field.ActivationResult;
import localtime.field.FieldManager;
import localtime.step.LevelStepper;
import localtime.step.OverloadGuard;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * GameTests for unit W5a, overload protection. A test clock replaces the one the extra rounds are timed with
 * ({@link LevelStepper#setClockForTests}): it advances by a fixed amount on every read, so each tick's extra rounds
 * report exactly that amount. The budget is overridden ({@link FieldManager#setOverloadBudgetForTests}). Both are
 * global, so each test has its own batch and restores both in its clean-up.
 *
 * <p>The subject is a still pig 2 blocks from the owner's feet, in a 4x field: every tick has extra rounds.
 */
@GameTestHolder(LocalTime.MODID)
@PrefixGameTestTemplate(false)
public final class OverloadGameTests {
    private static final int FAST = 16; // 4x
    private static final int W = OverloadGuard.WINDOW;
    private static final int TIMEOUT = 400;
    private static final long MS = 1_000_000L;

    private OverloadGameTests() {
    }

    /**
     * Rules O1 to O6: 20 ms per tick against a 5 ms budget. The field is switched off at the tick boundary after the
     * window fills (41 ticks after activation, give or take the test ticker's position), the trip is counted once, the
     * owner gets one chat message with the average and the budget, the level's index and stepper are gone. The owner
     * may switch the field on again at once, and the overload trips again after another full window.
     */
    @GameTest(template = "empty", batch = "localtime_overload_trip", timeoutTicks = TIMEOUT)
    public static void sustainedOverloadSwitchesTheFieldOffAndTellsTheOwner(GameTestHelper helper) {
        Scene s = new Scene(helper, 20 * MS, 5);
        long[] activatedAt = new long[1];
        long[] offAt = new long[2];
        helper.startSequence()
                .thenWaitUntil(() -> s.fx.assertEntityTicking(s.pig))
                .thenExecute(s.fx.step(() -> activatedAt[0] = s.activate()))
                .thenWaitUntil(() -> offAt[0] = s.awaitOff())
                .thenExecute(s.fx.step(() -> {
                    long elapsed = offAt[0] - activatedAt[0];
                    helper.assertTrue(elapsed >= W && elapsed <= W + 3,
                            "switched off " + elapsed + " ticks after activation, expected about " + (W + 1));
                    helper.assertValueEqual(s.fx.manager.overloadTrips(s.level()), s.tripsBefore + 1, "trips");
                    helper.assertTrue(s.fx.index().isEmpty(), "the index built after the trip is empty");
                    helper.assertFalse(LevelStepper.isActive(s.level()), "no stepper after the trip");
                    helper.assertValueEqual(s.messages.size(), 1, "messages to the owner");
                    helper.assertValueEqual(s.messages.get(0), List.of("20.0", "5"), "message arguments");
                    activatedAt[0] = s.activate(); // O6: no cooldown, no refusal
                }))
                .thenWaitUntil(() -> offAt[1] = s.awaitOff())
                .thenExecute(s.fx.step(() -> {
                    long elapsed = offAt[1] - activatedAt[0];
                    helper.assertTrue(elapsed >= W && elapsed <= W + 3,
                            "second trip " + elapsed + " ticks after re-activation, expected about " + (W + 1));
                    helper.assertValueEqual(s.fx.manager.overloadTrips(s.level()), s.tripsBefore + 2, "trips");
                    helper.assertValueEqual(s.messages.size(), 2, "messages to the owner");
                }))
                .thenExecute(s.fx::cleanup)
                .thenSucceed();
    }

    /** Rule O2: 2 ms per tick against a 5 ms budget: the field stays on for three windows, nothing trips. */
    @GameTest(template = "empty", batch = "localtime_overload_under", timeoutTicks = TIMEOUT)
    public static void underTheBudgetTheFieldStaysOn(GameTestHelper helper) {
        staysOn(helper, new Scene(helper, 2 * MS, 5));
    }

    /** Rule O3: budget 0 is off: 1000 ms per tick never trips. */
    @GameTest(template = "empty", batch = "localtime_overload_disabled", timeoutTicks = TIMEOUT)
    public static void budgetZeroNeverTrips(GameTestHelper helper) {
        staysOn(helper, new Scene(helper, 1000 * MS, 0));
    }

    private static void staysOn(GameTestHelper helper, Scene s) {
        long[] activatedAt = new long[1];
        helper.startSequence()
                .thenWaitUntil(() -> s.fx.assertEntityTicking(s.pig))
                .thenExecute(s.fx.step(() -> activatedAt[0] = s.activate()))
                .thenWaitUntil(() -> {
                    helper.assertTrue(s.fx.manager.activeField(s.owner.getUUID()) != null, "field switched off");
                    helper.assertTrue(s.level().getGameTime() - activatedAt[0] >= 3L * W, "waiting three windows");
                })
                .thenExecute(s.fx.step(() -> {
                    helper.assertTrue(s.fx.manager.activeField(s.owner.getUUID()) != null, "field still on");
                    helper.assertTrue(LevelStepper.extraDispatches(s.level()) > 0, "the pig earns extra steps");
                    helper.assertValueEqual(s.fx.manager.overloadTrips(s.level()), s.tripsBefore, "trips");
                    helper.assertValueEqual(s.messages.size(), 0, "messages to the owner");
                }))
                .thenExecute(s.fx::cleanup)
                .thenSucceed();
    }

    /** One test's set-up: owner, pig, test clock and budget, restored in clean-up. */
    private static final class Scene {
        final GameTestHelper helper;
        final TestFixture fx;
        final ServerPlayer owner;
        final Entity pig;
        final int tripsBefore;
        /** Arguments of every overload message sent to the owner. */
        final List<List<String>> messages = new ArrayList<>();
        private final long tickNanos;
        private final int budgetMs;

        Scene(GameTestHelper helper, long tickNanos, int budgetMs) {
            this.helper = helper;
            this.fx = new TestFixture(helper);
            this.tickNanos = tickNanos;
            this.budgetMs = budgetMs;
            fx.onCleanup(() -> {
                LevelStepper.setClockForTests(null);
                FieldManager.setOverloadBudgetForTests(-1);
            });
            this.owner = fx.adopt(recordingPlayer(), true);
            Vec3 c = owner.getRootVehicle().position();
            fx.forceChunksAround(c, ServerConfig.radius() + 10);
            this.pig = pig(c.add(2, 3, 0));
            this.tripsBefore = fx.manager.overloadTrips(level());
        }

        ServerLevel level() {
            return helper.getLevel();
        }

        /** Installs the test clock and budget, switches the field on; returns the game time. */
        long activate() {
            long[] now = {0L};
            // Read once when the rounds start and once when they end: every tick's rounds measure tickNanos.
            LevelStepper.setClockForTests(() -> now[0] += tickNanos);
            FieldManager.setOverloadBudgetForTests(budgetMs);
            helper.assertValueEqual(fx.manager.activate(owner, FAST), ActivationResult.ACTIVATED, "activation");
            return level().getGameTime();
        }

        /** Fails (so the sequence retries) while the owner's field is on; returns the game time once it is off. */
        long awaitOff() {
            helper.assertTrue(fx.manager.activeField(owner.getUUID()) == null, "waiting for the field to go off");
            return level().getGameTime();
        }

        /** A creative mock player, as {@code GameTestHelper.makeMockServerPlayerInLevel}, that records its messages. */
        private ServerPlayer recordingPlayer() {
            ServerLevel level = level();
            CommonListenerCookie cookie =
                    CommonListenerCookie.createInitial(new GameProfile(UUID.randomUUID(), "overload-owner"), false);
            ServerPlayer p = new ServerPlayer(level.getServer(), level, cookie.gameProfile(), cookie.clientInformation()) {
                @Override
                public boolean isSpectator() {
                    return false;
                }

                @Override
                public boolean isCreative() {
                    return true;
                }

                @Override
                public void sendSystemMessage(Component component, boolean bypassHiddenChat) {
                    if (component.getContents() instanceof TranslatableContents t
                            && OverloadGuard.MESSAGE_KEY.equals(t.getKey())) {
                        List<String> args = new ArrayList<>();
                        for (Object a : t.getArgs()) {
                            args.add(String.valueOf(a));
                        }
                        messages.add(args);
                    }
                    super.sendSystemMessage(component, bypassHiddenChat);
                }
            };
            Connection connection = new Connection(PacketFlow.SERVERBOUND);
            new EmbeddedChannel(connection);
            level.getServer().getPlayerList().placeNewPlayer(connection, p, cookie);
            return p;
        }

        private Pig pig(Vec3 at) {
            Pig p = EntityType.PIG.create(level());
            helper.assertTrue(p != null, "pig");
            p.moveTo(at.x, at.y, at.z, 0.0F, 0.0F);
            p.setNoAi(true);
            p.setNoGravity(true);
            p.setInvulnerable(true);
            p.setPersistenceRequired();
            p.setSilent(true);
            p.setDeltaMovement(Vec3.ZERO);
            return fx.add(p);
        }
    }
}
