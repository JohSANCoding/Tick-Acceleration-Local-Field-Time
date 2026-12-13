package localtime.gametest;

import java.util.ArrayList;
import java.util.List;
import localtime.LocalTime;
import localtime.step.player.PlayerStepper;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.horse.Horse;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * GameTests for unit W3c: a group with exactly one player (a <em>player group</em>) follows that player's field.
 *
 * <p>Players are created and driven as in {@link PlayerStepGameTests} (its {@code Rig}: survival mock players placed
 * through the real player list, the connection path run by {@link ConnectionDriver}, living steps counted by
 * {@link PlayerProbe}). The subject is the field's owner and rides; its field is centred on its root vehicle. The
 * control rides the same kind of vehicle 48 blocks away, outside every field. Each test has its own batch: fields are
 * per dimension.
 */
@GameTestHolder(LocalTime.MODID)
@PrefixGameTestTemplate(false)
public final class MountedPlayerGameTests {
    private static final int QUARTER = 1; // 1/4x
    private static final int FAST = 16; // 4x

    private MountedPlayerGameTests() {
    }

    /**
     * Case 1, rules R2, R4, R5, R6: a saddled horse controlled by its rider, 4x. One recorded server tick has the order
     * {@code H1 L P H2 L P H3 L P H4 L P}: the horse's step r (the dispatch rule's round r), then the rider's level-path
     * item {@code L_r} at its passenger place (vanilla's {@code rideTick} for {@code L_1}), then its living step
     * {@code P_r} before round r + 1 ({@code P_4} on the connection path). The control gives vanilla's {@code H1 L P}.
     * Over 8 more ticks the horse's and the rider's counters rise by 4 per tick and the rider takes 4 living steps per
     * tick (the control: 1 each), and the rider's level-path items of rounds 2 to 4 run 3 times per tick.
     */
    @GameTest(template = "empty", batch = "localtime_mounted_horse_fast", timeoutTicks = 400)
    public static void controlledHorseAtFourTimes(GameTestHelper helper) {
        PlayerStepGameTests.Rig rig = new PlayerStepGameTests.Rig(helper);
        ServerPlayer subject = rig.player("lt-subject", true, rig.subjectFeet(), PlayerStepGameTests.Layout.FLOOR);
        ServerPlayer control = rig.player("lt-control", false, rig.controlFeet(), PlayerStepGameTests.Layout.FLOOR);
        ServerPlayer[] both = {subject, control};
        Horse[] horses = new Horse[2];
        List<List<String>> seq = List.of(new ArrayList<>(), new ArrayList<>());
        boolean[] recording = {false, false};
        int[] levelItems = {0};
        PlayerStepGameTests.PerTick[] rec = new PlayerStepGameTests.PerTick[1];
        Counters[] counters = new Counters[1];
        rig.fx.onCleanup(() -> PlayerStepper.setLevelItemObserver(null));
        helper.startSequence()
                .thenWaitUntil(() -> rig.fx.assertEntityTicking(subject, control))
                .thenExecute(rig.fx.step(() -> {
                    horses[0] = mount(rig, subject, horse(rig, rig.subjectFeet()));
                    horses[1] = mount(rig, control, horse(rig, rig.controlFeet()));
                    for (int i = 0; i < 2; i++) {
                        helper.assertTrue(horses[i].getControllingPassenger() == both[i], "the rider controls horse " + i);
                    }
                    rig.fx.activate(subject, FAST);
                }))
                .thenIdle(3)
                .thenExecute(rig.fx.step(() -> {
                    helper.assertValueEqual(PlayerStepper.stepsThisTick(subject), 4, "subject's steps");
                    recording[0] = true;
                    for (int i = 0; i < 2; i++) {
                        List<String> out = seq.get(i);
                        TickProbe.everyDispatch(horses[i], round -> {
                            if (recording[0]) {
                                out.add("H" + round);
                            }
                            return recording[1];
                        });
                        // L_1: vanilla's rideTick fires the rider's EntityTickEvent; L_k, k >= 2: the observer below.
                        TickProbe.everyEntityTick(both[i], false, () -> {
                            if (recording[0]) {
                                out.add("L");
                            }
                            return recording[1];
                        });
                        PlayerProbe.trace(both[i], i == 0 ? 4 : 1, p -> "", (p, step) -> {
                            if (recording[0]) {
                                out.add("P");
                            }
                        });
                    }
                    PlayerStepper.setLevelItemObserver((p, k) -> {
                        if (p != subject) {
                            return;
                        }
                        if (recording[0]) {
                            seq.get(0).add("L");
                        } else if (counters[0] != null && counters[0].taken < 8) {
                            levelItems[0]++; // the 8 counted ticks only
                        }
                    });
                    ConnectionDriver.afterEachServerTick(() -> {
                        recording[0] = false;
                        recording[1] = true;
                        rec[0] = PlayerStepGameTests.PerTick.start(rig, 8, subject, control);
                        counters[0] = Counters.start(8, horses[0], horses[1], subject, control);
                        return true;
                    });
                }))
                .thenWaitUntil(() -> {
                    PlayerStepGameTests.PerTick.assertDone(helper, rec[0]);
                    Counters.assertDone(helper, counters[0]);
                })
                .thenExecute(rig.fx.step(() -> {
                    PlayerStepper.setLevelItemObserver(null);
                    rig.assertNoErrors();
                    helper.assertValueEqual(seq.get(1), List.of("H1", "L", "P"), "control outside every field");
                    helper.assertValueEqual(seq.get(0), List.of("H1", "L", "P", "H2", "L", "P", "H3", "L", "P", "H4",
                            "L", "P"), "subject at 4x: horse step r, the rider's L_r at its place, its P_r");
                    helper.assertTrue(subject.getVehicle() == horses[0] && control.getVehicle() == horses[1],
                            "both still ride");
                    helper.assertValueEqual(rec[0].steps(0), PlayerStepGameTests.repeat(4, 8), "subject's living steps");
                    helper.assertValueEqual(rec[0].api(0), PlayerStepGameTests.repeat(4, 8), "subject's stepsThisTick");
                    helper.assertValueEqual(rec[0].steps(1), PlayerStepGameTests.repeat(1, 8), "control's living steps");
                    helper.assertValueEqual(counters[0].deltas(0), PlayerStepGameTests.repeat(4, 8), "subject's horse");
                    helper.assertValueEqual(counters[0].deltas(1), PlayerStepGameTests.repeat(1, 8), "control's horse");
                    helper.assertValueEqual(counters[0].deltas(2), PlayerStepGameTests.repeat(4, 8), "subject's counter");
                    helper.assertValueEqual(counters[0].deltas(3), PlayerStepGameTests.repeat(1, 8), "control's counter");
                    helper.assertValueEqual(levelItems[0], 3 * 8, "subject's level-path items of rounds 2 to 4");
                }))
                .thenExecute(rig.fx::cleanup)
                .thenSucceed();
    }

    /**
     * Case 2, rule R3: the same at 1/4x. From phase 0 the horse, the rider's counter and the rider's living steps follow
     * the clock (0, 0, 0, 1, four times): on the zero-step ticks nothing of the group ticks, the horse included. The
     * control takes 1 of each per tick.
     */
    @GameTest(template = "empty", batch = "localtime_mounted_horse_quarter", timeoutTicks = 400)
    public static void controlledHorseAtQuarterRate(GameTestHelper helper) {
        PlayerStepGameTests.Rig rig = new PlayerStepGameTests.Rig(helper);
        ServerPlayer subject = rig.player("lt-subject", true, rig.subjectFeet(), PlayerStepGameTests.Layout.FLOOR);
        ServerPlayer control = rig.player("lt-control", false, rig.controlFeet(), PlayerStepGameTests.Layout.FLOOR);
        Horse[] horses = new Horse[2];
        PlayerStepGameTests.PerTick[] rec = new PlayerStepGameTests.PerTick[1];
        Counters[] counters = new Counters[1];
        int ticks = 16;
        helper.startSequence()
                .thenWaitUntil(() -> rig.fx.assertEntityTicking(subject, control))
                .thenExecute(rig.fx.step(() -> {
                    horses[0] = mount(rig, subject, horse(rig, rig.subjectFeet()));
                    horses[1] = mount(rig, control, horse(rig, rig.controlFeet()));
                }))
                .thenIdle(2)
                .thenExecute(rig.fx.step(() -> {
                    rig.fx.activate(subject, QUARTER);
                    rec[0] = PlayerStepGameTests.PerTick.start(rig, ticks, subject, control);
                    counters[0] = Counters.start(ticks, horses[0], horses[1], subject, control);
                }))
                .thenWaitUntil(() -> {
                    PlayerStepGameTests.PerTick.assertDone(helper, rec[0]);
                    Counters.assertDone(helper, counters[0]);
                })
                .thenExecute(rig.fx.step(() -> {
                    rig.assertNoErrors();
                    List<Integer> expected = PlayerStepGameTests.expectedSteps(0, QUARTER, ticks);
                    helper.assertTrue(subject.getVehicle() == horses[0], "the subject still rides");
                    helper.assertValueEqual(rec[0].steps(0), expected, "subject's living steps per tick at 1/4x");
                    helper.assertValueEqual(rec[0].api(0), expected, "subject's stepsThisTick");
                    helper.assertValueEqual(counters[0].deltas(0), expected, "subject's horse per tick");
                    helper.assertValueEqual(counters[0].deltas(2), expected, "subject's counter per tick");
                    helper.assertValueEqual(rec[0].steps(1), PlayerStepGameTests.repeat(1, ticks), "control's steps");
                    helper.assertValueEqual(counters[0].deltas(1), PlayerStepGameTests.repeat(1, ticks),
                            "control's horse");
                    helper.assertValueEqual(counters[0].deltas(3), PlayerStepGameTests.repeat(1, ticks),
                            "control's counter");
                }))
                .thenExecute(rig.fx::cleanup)
                .thenSucceed();
    }

    /**
     * Case 3, rules R5 and R6: a minecart the server moves, rolling on a straight rail at 4x with its owner aboard. Both
     * carts are set rolling at 0.15 blocks per step at the same tick boundary; the subject's cart after 10 server ticks
     * (40 steps) must be where the control's cart is after 40 server ticks (40 steps), and both riders must sit exactly
     * on their cart's seat at the end of every server tick. Tolerance for the distances: 1e-6 blocks. The two tracks
     * are the same shape 48 blocks apart, so the arithmetic is the same step for step except for rounding of the
     * absolute coordinates (about 1e-15 per operation); 1e-6 is far above that and far below any real difference (a
     * single missing or extra step changes the distance by about 0.15).
     */
    @GameTest(template = "empty", batch = "localtime_mounted_minecart", timeoutTicks = 400)
    public static void minecartRiderAtFourTimesMatchesTheControlAfterEqualSteps(GameTestHelper helper) {
        PlayerStepGameTests.Rig rig = new PlayerStepGameTests.Rig(helper);
        BlockPos[] start = {rig.subjectFeet().west(4), rig.controlFeet().west(4)};
        ServerPlayer subject = rig.player("lt-subject", true, start[0], PlayerStepGameTests.Layout.FLOOR);
        ServerPlayer control = rig.player("lt-control", false, start[1], PlayerStepGameTests.Layout.FLOOR);
        ServerPlayer[] both = {subject, control};
        AbstractMinecart[] carts = new AbstractMinecart[2];
        Vec3[] from = new Vec3[2];
        Vec3[] travelled = new Vec3[2];
        int[] cartTicks = {-1, -1};
        int[] elapsed = {0};
        int[] statAtStart = new int[2];
        int[] statGained = {-1, -1};
        List<String> seatErrors = new ArrayList<>();
        helper.startSequence()
                .thenWaitUntil(() -> rig.fx.assertEntityTicking(subject, control))
                .thenExecute(rig.fx.step(() -> {
                    for (int i = 0; i < 2; i++) {
                        for (int dx = -2; dx <= 12; dx++) {
                            rig.set(start[i].offset(dx, -1, 0), Blocks.STONE.defaultBlockState());
                            rig.set(start[i].offset(dx, 0, 0), Blocks.RAIL.defaultBlockState());
                        }
                        AbstractMinecart cart = EntityType.MINECART.create(rig.level());
                        helper.assertTrue(cart != null, "minecart");
                        Vec3 at = Vec3.atBottomCenterOf(start[i]);
                        cart.moveTo(at.x, at.y, at.z, 0.0F, 0.0F);
                        carts[i] = rig.fx.add(cart);
                        helper.assertTrue(both[i].startRiding(cart, true), "rider " + i + " should board");
                    }
                    rig.fx.activate(subject, FAST);
                }))
                .thenIdle(4)
                .thenExecute(rig.fx.step(() -> ConnectionDriver.afterEachServerTick(() -> {
                    if (from[0] == null) {
                        for (int i = 0; i < 2; i++) {
                            from[i] = carts[i].position();
                            carts[i].setDeltaMovement(0.15, 0.0, 0.0);
                            statAtStart[i] = minecartCentimetres(both[i]);
                        }
                        cartTicks[0] = carts[0].tickCount;
                        return false;
                    }
                    elapsed[0]++;
                    for (int i = 0; i < 2; i++) {
                        Vec3 seat = carts[i].getPassengerRidingPosition(both[i])
                                .subtract(both[i].getVehicleAttachmentPoint(carts[i]));
                        if (both[i].getVehicle() != carts[i] || both[i].position().distanceTo(seat) > 1.0e-9) {
                            seatErrors.add("tick " + elapsed[0] + ", rider " + i + " at " + both[i].position()
                                    + ", seat " + seat);
                        }
                    }
                    if (elapsed[0] == 10) {
                        travelled[0] = carts[0].position().subtract(from[0]);
                        cartTicks[1] = carts[0].tickCount - cartTicks[0];
                        statGained[0] = minecartCentimetres(subject) - statAtStart[0];
                    }
                    if (elapsed[0] == 40) {
                        travelled[1] = carts[1].position().subtract(from[1]);
                        statGained[1] = minecartCentimetres(control) - statAtStart[1];
                        return true;
                    }
                    return false;
                })))
                .thenWaitUntil(() -> helper.assertTrue(travelled[1] != null, "waiting for 40 ticks"))
                .thenExecute(rig.fx.step(() -> {
                    rig.assertNoErrors();
                    helper.assertTrue(seatErrors.isEmpty(), "riders off their seats: " + seatErrors);
                    helper.assertValueEqual(cartTicks[1], 40, "the subject's cart's steps in 10 ticks at 4x");
                    helper.assertTrue(travelled[1].x > 3.0, "the control's cart rolled: " + travelled[1]);
                    helper.assertTrue(travelled[0].distanceTo(travelled[1]) < 1.0e-6, "distance after 40 steps: subject "
                            + travelled[0] + " in 10 ticks, control " + travelled[1] + " in 40 ticks");
                    // Review round 1: the distance statistic is credited per step, as vanilla's rideTick credits it.
                    helper.assertTrue(statGained[1] > 300, "the control's minecart distance statistic rose: " + statGained[1]);
                    helper.assertValueEqual(statGained[0], statGained[1], "minecart distance statistic after 40 steps");
                }))
                .thenExecute(rig.fx::cleanup)
                .thenSucceed();
    }

    private static int minecartCentimetres(ServerPlayer player) {
        return player.getStats().getValue(Stats.CUSTOM.get(Stats.MINECART_ONE_CM));
    }

    /**
     * Case 5, rule R7, at 4x: the owner on foot next to a horse; between server ticks it boards the horse, later
     * dismounts, boards again; then it sneaks, so vanilla's {@code rideTick} dismounts it in round one of the next tick.
     * Per tick, the rider's living steps and counter and the horse's counter are 4 on foot, 4 mounted and 4 across the
     * between-tick boards and dismounts (the horse alone is an ordinary covered entity, 4 per tick). In the tick of the
     * sneak dismount the rider and the horse take one step each (the horse's round one before the dismount; nothing
     * after it), and the next tick is 4 again. No tick has more than its decision.
     */
    @GameTest(template = "empty", batch = "localtime_mounted_board_and_dismount", timeoutTicks = 400)
    public static void boardingAndDismountingKeepEveryTicksSteps(GameTestHelper helper) {
        PlayerStepGameTests.Rig rig = new PlayerStepGameTests.Rig(helper);
        ServerPlayer subject = rig.player("lt-subject", true, rig.subjectFeet(), PlayerStepGameTests.Layout.FLOOR);
        Horse[] horse = new Horse[1];
        PlayerStepGameTests.PerTick[] rec = new PlayerStepGameTests.PerTick[1];
        Counters[] counters = new Counters[1];
        List<String> riding = new ArrayList<>();
        int ticks = 9;
        helper.startSequence()
                .thenWaitUntil(() -> rig.fx.assertEntityTicking(subject))
                .thenExecute(rig.fx.step(() -> {
                    horse[0] = horse(rig, rig.subjectFeet().east(2));
                    rig.fx.activate(subject, FAST);
                }))
                .thenIdle(3)
                .thenExecute(rig.fx.step(() -> {
                    rec[0] = PlayerStepGameTests.PerTick.start(rig, ticks, subject);
                    counters[0] = Counters.start(ticks, horse[0], subject);
                    int[] tick = {0};
                    // Registered after the two recorders, so it runs after them at the end of each tick.
                    ConnectionDriver.afterEachServerTick(() -> {
                        riding.add(subject.isPassenger() ? "R" : "F");
                        int t = tick[0]++;
                        if (t == 1 || t == 5) {
                            helper.assertTrue(subject.startRiding(horse[0], true), "boarding after tick " + t);
                        } else if (t == 3) {
                            subject.stopRiding();
                        } else if (t == 6) {
                            subject.setShiftKeyDown(true); // dismounted by vanilla's rideTick in tick 7
                        }
                        return t >= ticks - 1;
                    });
                }))
                .thenWaitUntil(() -> {
                    PlayerStepGameTests.PerTick.assertDone(helper, rec[0]);
                    Counters.assertDone(helper, counters[0]);
                    helper.assertTrue(riding.size() >= ticks, "waiting for the last tick");
                })
                .thenExecute(rig.fx.step(() -> {
                    rig.assertNoErrors();
                    helper.assertValueEqual(riding, List.of("F", "F", "R", "R", "F", "F", "R", "F", "F"),
                            "riding at the end of each tick");
                    List<Integer> expected = List.of(4, 4, 4, 4, 4, 4, 4, 1, 4);
                    helper.assertValueEqual(rec[0].steps(0), expected, "rider's living steps per tick");
                    helper.assertValueEqual(counters[0].deltas(1), expected, "rider's counter per tick");
                    helper.assertValueEqual(counters[0].deltas(0), expected, "horse's counter per tick");
                }))
                .thenExecute(rig.fx::cleanup)
                .thenSucceed();
    }

    /**
     * Case 6, rule R1: two players in one boat inside the owner's 4x field (the owner is one of them) are an ordinary
     * group: both players and the boat take one step per tick, as outside every field.
     */
    @GameTest(template = "empty", batch = "localtime_mounted_two_players", timeoutTicks = 400)
    public static void twoPlayersInOneBoatStayOrdinary(GameTestHelper helper) {
        PlayerStepGameTests.Rig rig = new PlayerStepGameTests.Rig(helper);
        ServerPlayer owner = rig.player("lt-owner", true, rig.subjectFeet(), PlayerStepGameTests.Layout.FLOOR);
        ServerPlayer other = rig.player("lt-other", false, rig.subjectFeet(), PlayerStepGameTests.Layout.NONE);
        Boat[] boat = new Boat[1];
        PlayerStepGameTests.PerTick[] rec = new PlayerStepGameTests.PerTick[1];
        Counters[] counters = new Counters[1];
        int ticks = 8;
        helper.startSequence()
                .thenWaitUntil(() -> rig.fx.assertEntityTicking(owner, other))
                .thenExecute(rig.fx.step(() -> {
                    Boat b = EntityType.BOAT.create(rig.level());
                    helper.assertTrue(b != null, "boat");
                    Vec3 at = Vec3.atBottomCenterOf(rig.subjectFeet());
                    b.moveTo(at.x, at.y, at.z, 0.0F, 0.0F);
                    b.setNoGravity(true);
                    boat[0] = rig.fx.add(b);
                    helper.assertTrue(owner.startRiding(b, true), "owner boards");
                    helper.assertTrue(other.startRiding(b, true), "second player boards");
                    rig.fx.activate(owner, FAST);
                }))
                .thenIdle(2)
                .thenExecute(rig.fx.step(() -> {
                    rec[0] = PlayerStepGameTests.PerTick.start(rig, ticks, owner, other);
                    counters[0] = Counters.start(ticks, boat[0], owner, other);
                }))
                .thenWaitUntil(() -> {
                    PlayerStepGameTests.PerTick.assertDone(helper, rec[0]);
                    Counters.assertDone(helper, counters[0]);
                })
                .thenExecute(rig.fx.step(() -> {
                    rig.assertNoErrors();
                    helper.assertTrue(owner.getVehicle() == boat[0] && other.getVehicle() == boat[0], "both aboard");
                    List<Integer> ones = PlayerStepGameTests.repeat(1, ticks);
                    helper.assertValueEqual(rec[0].steps(0), ones, "owner's living steps");
                    helper.assertValueEqual(rec[0].steps(1), ones, "second player's living steps");
                    helper.assertValueEqual(rec[0].api(0), ones, "owner's stepsThisTick");
                    helper.assertValueEqual(rec[0].api(1), ones, "second player's stepsThisTick");
                    helper.assertValueEqual(counters[0].deltas(0), ones, "boat");
                    helper.assertValueEqual(counters[0].deltas(1), ones, "owner's counter");
                    helper.assertValueEqual(counters[0].deltas(2), ones, "second player's counter");
                }))
                .thenExecute(rig.fx::cleanup)
                .thenSucceed();
    }

    // ------------------------------------------------------------------------------------------------------------

    /** A tamed, saddled, still, silent, invulnerable horse standing at {@code feet}. */
    private static Horse horse(PlayerStepGameTests.Rig rig, BlockPos feet) {
        Horse h = EntityType.HORSE.create(rig.level());
        rig.helper.assertTrue(h != null, "horse");
        Vec3 at = Vec3.atBottomCenterOf(feet);
        h.moveTo(at.x, at.y, at.z, 0.0F, 0.0F);
        h.setNoAi(true);
        h.setNoGravity(true);
        h.setInvulnerable(true);
        h.setPersistenceRequired();
        h.setSilent(true);
        h.setTamed(true);
        rig.fx.add(h);
        h.equipSaddle(new ItemStack(Items.SADDLE), null);
        rig.helper.assertTrue(h.isSaddled(), "the horse is saddled");
        return h;
    }

    private static <E extends Entity> E mount(PlayerStepGameTests.Rig rig, ServerPlayer rider, E vehicle) {
        rig.helper.assertTrue(rider.startRiding(vehicle, true), "rider should mount");
        return vehicle;
    }

    /** Per server tick, from the tick after {@link #start}: the change of each entity's {@code tickCount}. */
    private static final class Counters {
        final Entity[] entities;
        final int ticks;
        final int[] last;
        final List<List<Integer>> deltas = new ArrayList<>();
        int taken;

        private Counters(int ticks, Entity[] entities) {
            this.entities = entities;
            this.ticks = ticks;
            this.last = new int[entities.length];
            for (int i = 0; i < entities.length; i++) {
                last[i] = entities[i].tickCount;
                deltas.add(new ArrayList<>());
            }
        }

        static Counters start(int ticks, Entity... entities) {
            Counters c = new Counters(ticks, entities);
            ConnectionDriver.afterEachServerTick(c::take);
            return c;
        }

        private boolean take() {
            for (int i = 0; i < entities.length; i++) {
                int n = entities[i].tickCount;
                deltas.get(i).add(n - last[i]);
                last[i] = n;
            }
            return ++taken >= ticks;
        }

        static void assertDone(GameTestHelper helper, Counters c) {
            helper.assertTrue(c != null && c.taken >= c.ticks, "waiting for server ticks");
        }

        List<Integer> deltas(int i) {
            return deltas.get(i);
        }
    }
}
