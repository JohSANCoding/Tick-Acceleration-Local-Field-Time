package localfieldtime.gametest;

import java.util.ArrayList;
import java.util.List;
import localfieldtime.LocalFieldTime;
import localfieldtime.config.ServerConfig;
import localfieldtime.field.FieldManager;
import localfieldtime.field.FieldRegistry;
import localfieldtime.step.LevelStepper;
import localfieldtime.step.OverloadGuard;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Covers overload protection. A test clock that advances a fixed amount per read times the extra rounds, so each tick
 * reports exactly that amount, and the budget is overridden; both are global, so each test has its own batch and
 * restores them in clean-up. Rig: a still pig 2 blocks from the owner in a fast field, so every tick has extra rounds.
 */
@GameTestHolder(LocalFieldTime.MODID)
@PrefixGameTestTemplate(false)
public final class OverloadGameTests {
    private static final int SLOW = 2;     // 1/2x
    private static final int LOWEST_FAST = 8; // 2x: no lower fast preset in the test config
    private static final int FAST = 16;    // 4x
    private static final int FASTEST = 32; // 8x
    private static final int W = OverloadGuard.WINDOW;
    private static final int TIMEOUT = 400;
    private static final long MS = 1_000_000L;
    private static final List<String> SWITCHED_OFF_ARGS = List.of("20.0", "5");

    private OverloadGameTests() {
    }

    /**
     * 20 ms per tick against a 5 ms budget, at 2x (no lower fast preset): the field goes off when the window fills
     * (about 41 ticks after activation, give or take the test ticker's position) with one message. It may be switched
     * on again at once and trips again.
     */
    @GameTest(template = "empty", batch = "localfieldtime_overload_trip", timeoutTicks = TIMEOUT)
    public static void sustainedOverloadSwitchesOffAFieldWithNoLowerFastPreset(GameTestHelper helper) {
        Scene s = new Scene(helper, 20 * MS, 5);
        long[] activatedAt = new long[1];
        long[] offAt = new long[2];
        helper.startSequence()
                .thenWaitUntil(() -> s.fx.assertReady(s.pig))
                .thenExecute(s.fx.step(() -> activatedAt[0] = s.activate(LOWEST_FAST)))
                .thenWaitUntil(() -> offAt[0] = s.awaitOff())
                .thenExecute(s.fx.step(() -> {
                    long elapsed = offAt[0] - activatedAt[0];
                    helper.assertTrue(elapsed >= W && elapsed <= W + 3,
                            "switched off " + elapsed + " ticks after activation, expected about " + (W + 1));
                    helper.assertValueEqual(s.fx.manager.overloadTrips(s.level()), s.tripsBefore + 1, "trips");
                    helper.assertTrue(s.fx.index().isEmpty(), "the index built after the trip is empty");
                    helper.assertFalse(LevelStepper.isActive(s.level()), "no stepper after the trip");
                    helper.assertValueEqual(s.messages, List.of(Sent.off()), "messages to the owner");
                    activatedAt[0] = s.activate(LOWEST_FAST); // no cooldown, no refusal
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

    /**
     * 20 ms per tick against a 5 ms budget, at 8x: each trip, one window apart, takes the field one preset down
     * (4x, then 2x) and tells the owner; the third switches it off.
     */
    @GameTest(template = "empty", batch = "localfieldtime_overload_step_down", timeoutTicks = TIMEOUT)
    public static void sustainedOverloadSlowsAFastFieldOnePresetPerWindowThenSwitchesItOff(GameTestHelper helper) {
        Scene s = new Scene(helper, 20 * MS, 5);
        long[] at = new long[4];
        helper.startSequence()
                .thenWaitUntil(() -> s.fx.assertReady(s.pig))
                .thenExecute(s.fx.step(() -> at[0] = s.activate(FASTEST)))
                .thenWaitUntil(() -> at[1] = s.awaitRate(FAST))
                .thenExecute(s.fx.step(() -> {
                    long elapsed = at[1] - at[0];
                    helper.assertTrue(elapsed >= W && elapsed <= W + 3,
                            "slowed " + elapsed + " ticks after activation, expected about " + (W + 1));
                    helper.assertValueEqual(s.fx.manager.overloadTrips(s.level()), s.tripsBefore + 1, "trips");
                    helper.assertValueEqual(s.fx.onlyField().rateQuarters(), FAST,
                            "rate in the index built after the trip");
                    helper.assertTrue(LevelStepper.isActive(s.level()), "the stepper stays");
                    helper.assertValueEqual(s.messages, List.of(Sent.slowed("4x")), "messages to the owner");
                }))
                .thenWaitUntil(() -> at[2] = s.awaitRate(LOWEST_FAST))
                .thenExecute(s.fx.step(() -> {
                    long elapsed = at[2] - at[1];
                    helper.assertTrue(elapsed >= W && elapsed <= W + 3,
                            "second step down " + elapsed + " ticks after the first, expected " + W);
                    helper.assertValueEqual(s.fx.manager.overloadTrips(s.level()), s.tripsBefore + 2, "trips");
                    helper.assertValueEqual(s.messages, List.of(Sent.slowed("4x"), Sent.slowed("2x")),
                            "messages to the owner");
                }))
                .thenWaitUntil(() -> at[3] = s.awaitOff())
                .thenExecute(s.fx.step(() -> {
                    long elapsed = at[3] - at[2];
                    helper.assertTrue(elapsed >= W && elapsed <= W + 3,
                            "switched off " + elapsed + " ticks after the second step down, expected " + W);
                    helper.assertValueEqual(s.fx.manager.overloadTrips(s.level()), s.tripsBefore + 3, "trips");
                    helper.assertTrue(s.fx.index().isEmpty(), "the index built after the last trip is empty");
                    helper.assertFalse(LevelStepper.isActive(s.level()), "no stepper after the last trip");
                    helper.assertValueEqual(s.messages, List.of(Sent.slowed("4x"), Sent.slowed("2x"), Sent.off()),
                            "messages to the owner");
                }))
                .thenExecute(s.fx::cleanup)
                .thenSucceed();
    }

    /**
     * A trip switches off the 2x field and leaves a 1/2x field 16 blocks away on, unmessaged; with no fast field left
     * there are no extra rounds, so it does not trip again.
     */
    @GameTest(template = "empty", batch = "localfieldtime_overload_slow_field", timeoutTicks = TIMEOUT)
    public static void overloadLeavesASlowFieldAlone(GameTestHelper helper) {
        Scene s = new Scene(helper, 20 * MS, 5);
        List<Sent> slowMessages = new ArrayList<>();
        Vec3 c = s.owner.getRootVehicle().position();
        ServerPlayer slowOwner = s.recordingPlayer("overload-slow-owner", slowMessages);
        slowOwner.moveTo(c.x + 16, c.y, c.z);
        long[] offAt = new long[1];
        helper.startSequence()
                .thenWaitUntil(() -> s.fx.assertReady(s.pig))
                .thenExecute(s.fx.step(() -> {
                    s.activate(LOWEST_FAST);
                    s.fx.activate(slowOwner, SLOW);
                }))
                .thenWaitUntil(() -> offAt[0] = s.awaitOff())
                .thenExecute(s.fx.step(() -> {
                    helper.assertValueEqual(s.fx.manager.overloadTrips(s.level()), s.tripsBefore + 1, "trips");
                    helper.assertValueEqual(s.messages, List.of(Sent.off()), "messages to the fast field's owner");
                    assertSlowFieldUntouched(s, slowOwner, slowMessages);
                }))
                .thenWaitUntil(() -> helper.assertTrue(s.level().getGameTime() - offAt[0] >= W + 5,
                        "waiting more than a window"))
                .thenExecute(s.fx.step(() -> {
                    helper.assertValueEqual(s.fx.manager.overloadTrips(s.level()), s.tripsBefore + 1,
                            "no further trip");
                    assertSlowFieldUntouched(s, slowOwner, slowMessages);
                }))
                .thenExecute(s.fx::cleanup)
                .thenSucceed();
    }

    private static void assertSlowFieldUntouched(Scene s, ServerPlayer slowOwner, List<Sent> slowMessages) {
        FieldRegistry.ActiveField<?> slow = s.fx.manager.activeField(slowOwner.getUUID());
        s.helper.assertTrue(slow != null, "the slow field is still on");
        s.helper.assertValueEqual(slow.rateQuarters(), SLOW, "the slow field's rate");
        s.helper.assertValueEqual(slowMessages, List.of(), "messages to the slow field's owner");
    }

    /** 2 ms per tick against a 5 ms budget: the field stays on for three windows. */
    @GameTest(template = "empty", batch = "localfieldtime_overload_under", timeoutTicks = TIMEOUT)
    public static void underTheBudgetTheFieldStaysOn(GameTestHelper helper) {
        staysOn(helper, new Scene(helper, 2 * MS, 5));
    }

    /** Budget 0 turns protection off: even 1000 ms per tick never trips. */
    @GameTest(template = "empty", batch = "localfieldtime_overload_disabled", timeoutTicks = TIMEOUT)
    public static void budgetZeroNeverTrips(GameTestHelper helper) {
        staysOn(helper, new Scene(helper, 1000 * MS, 0));
    }

    private static void staysOn(GameTestHelper helper, Scene s) {
        long[] activatedAt = new long[1];
        helper.startSequence()
                .thenWaitUntil(() -> s.fx.assertReady(s.pig))
                .thenExecute(s.fx.step(() -> activatedAt[0] = s.activate(FAST)))
                .thenWaitUntil(() -> {
                    helper.assertTrue(s.fx.manager.activeField(s.owner.getUUID()) != null, "field switched off");
                    helper.assertTrue(s.level().getGameTime() - activatedAt[0] >= 3L * W, "waiting three windows");
                })
                .thenExecute(s.fx.step(() -> {
                    FieldRegistry.ActiveField<?> field = s.fx.manager.activeField(s.owner.getUUID());
                    helper.assertTrue(field != null, "field still on");
                    helper.assertValueEqual(field.rateQuarters(), FAST, "rate");
                    helper.assertTrue(LevelStepper.extraDispatches(s.level()) > 0, "the pig earns extra steps");
                    helper.assertValueEqual(s.fx.manager.overloadTrips(s.level()), s.tripsBefore, "trips");
                    helper.assertValueEqual(s.messages.size(), 0, "messages to the owner");
                }))
                .thenExecute(s.fx::cleanup)
                .thenSucceed();
    }

    /** An overload message an owner received: its key and arguments. */
    private record Sent(String key, List<String> args) {
        static Sent off() {
            return new Sent(OverloadGuard.MESSAGE_KEY, SWITCHED_OFF_ARGS);
        }

        static Sent slowed(String rate) {
            return new Sent(OverloadGuard.SLOWED_MESSAGE_KEY, List.of("20.0", "5", rate));
        }
    }

    /** One test's set-up: owner, pig, test clock and budget, restored in clean-up. */
    private static final class Scene {
        final GameTestHelper helper;
        final TestFixture fx;
        final ServerPlayer owner;
        final Entity pig;
        final int tripsBefore;
        /** Every overload message sent to the owner. */
        final List<Sent> messages = new ArrayList<>();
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
            this.owner = recordingPlayer("overload-owner", messages);
            Vec3 c = owner.getRootVehicle().position();
            fx.forceChunksAround(c, ServerConfig.radius() + 10);
            this.pig = fx.stillPig(c.add(2, 3, 0));
            this.tripsBefore = fx.manager.overloadTrips(level());
        }

        ServerLevel level() {
            return helper.getLevel();
        }

        /** Installs the test clock and budget, switches the owner's field on at {@code rate}; returns the game time. */
        long activate(int rate) {
            long[] now = {0L};
            // Read once when the rounds start and once when they end: every tick's rounds measure tickNanos.
            LevelStepper.setClockForTests(() -> now[0] += tickNanos);
            FieldManager.setOverloadBudgetForTests(budgetMs);
            fx.activate(owner, rate);
            return level().getGameTime();
        }

        /** Fails (so the sequence retries) while the owner's field is on; returns the game time once it is off. */
        long awaitOff() {
            helper.assertTrue(fx.manager.activeField(owner.getUUID()) == null, "waiting for the field to go off");
            return level().getGameTime();
        }

        /** Fails (so the sequence retries) until the owner's field runs at {@code rate}; returns the game time. */
        long awaitRate(int rate) {
            FieldRegistry.ActiveField<?> field = fx.manager.activeField(owner.getUUID());
            helper.assertTrue(field != null, "the field went off instead of slowing to " + rate);
            helper.assertTrue(field.rateQuarters() == rate, "waiting for the field to slow to " + rate);
            return level().getGameTime();
        }

        /**
         * A creative mock player, as {@code GameTestHelper.makeMockServerPlayerInLevel}, that records its overload
         * messages in {@code sink}.
         */
        ServerPlayer recordingPlayer(String name, List<Sent> sink) {
            ServerLevel level = level();
            CommonListenerCookie cookie = TestFixture.cookie(name);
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
                            && (OverloadGuard.MESSAGE_KEY.equals(t.getKey())
                                    || OverloadGuard.SLOWED_MESSAGE_KEY.equals(t.getKey()))) {
                        List<String> args = new ArrayList<>();
                        for (Object a : t.getArgs()) {
                            args.add(String.valueOf(a));
                        }
                        sink.add(new Sent(t.getKey(), args));
                    }
                    super.sendSystemMessage(component, bypassHiddenChat);
                }
            };
            return fx.join(p, cookie, true);
        }

    }
}
