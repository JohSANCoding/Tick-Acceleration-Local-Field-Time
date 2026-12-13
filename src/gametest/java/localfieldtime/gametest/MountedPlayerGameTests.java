package localfieldtime.gametest;

import java.util.ArrayList;
import java.util.List;
import localfieldtime.LocalFieldTime;
import localfieldtime.gametest.support.GameTest;
import localfieldtime.gametest.support.GameTestHolder;
import localfieldtime.gametest.support.PrefixGameTestTemplate;
import localfieldtime.step.player.PlayerStepper;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.animal.equine.Horse;
import net.minecraft.world.entity.vehicle.minecart.AbstractMinecart;
import net.minecraft.world.entity.vehicle.boat.Boat;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Covers ride groups with exactly one player, which follow that player's field. Rig ({@link PlayerStepGameTests}'s):
 * the riding subject owns the field, centred on its vehicle; the control rides the same kind of vehicle 48 blocks away
 * outside every field. Each test has its own batch, since fields are per dimension.
 */
@GameTestHolder(LocalFieldTime.MODID)
@PrefixGameTestTemplate(false)
public final class MountedPlayerGameTests {
    private static final int QUARTER = 1; // 1/4x
    private static final int FAST = 16; // 4x

    private MountedPlayerGameTests() {
    }

    /**
     * A saddled horse controlled by its rider at 4x. One tick runs {@code H1 L P H2 L P H3 L P H4 L P}: horse step r,
     * the rider's level-path work at its passenger place, its living step before round r + 1 (the last on the
     * connection path); the control gives vanilla's {@code H1 L P}. Over 8 more ticks every counter rises 4 per tick.
     */
    @GameTest(template = "empty", batch = "localfieldtime_mounted_horse_fast", timeoutTicks = 400)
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
                .thenWaitUntil(() -> rig.assertReady(subject, control))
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
     * The same at 1/4x: from phase 0 the horse and the rider follow the clock (0, 0, 0, 1); on zero-step ticks nothing
     * of the group ticks, the horse included.
     */
    @GameTest(template = "empty", batch = "localfieldtime_mounted_horse_quarter", timeoutTicks = 400)
    public static void controlledHorseAtQuarterRate(GameTestHelper helper) {
        PlayerStepGameTests.Rig rig = new PlayerStepGameTests.Rig(helper);
        ServerPlayer subject = rig.player("lt-subject", true, rig.subjectFeet(), PlayerStepGameTests.Layout.FLOOR);
        ServerPlayer control = rig.player("lt-control", false, rig.controlFeet(), PlayerStepGameTests.Layout.FLOOR);
        Horse[] horses = new Horse[2];
        PlayerStepGameTests.PerTick[] rec = new PlayerStepGameTests.PerTick[1];
        Counters[] counters = new Counters[1];
        int ticks = 16;
        helper.startSequence()
                .thenWaitUntil(() -> rig.assertReady(subject, control))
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
     * Both carts roll at 0.15 blocks per step from the same tick; the subject's after 10 ticks at 4x (40 steps) must be
     * where the control's is after 40 ticks, riders on their seats every tick. The tolerance 1e-6 is far above the
     * rounding of absolute coordinates (about 1e-15) and far below one missing step (about 0.15).
     */
    @GameTest(template = "empty", batch = "localfieldtime_mounted_minecart", timeoutTicks = 400)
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
                .thenWaitUntil(() -> rig.assertReady(subject, control))
                .thenExecute(rig.fx.step(() -> {
                    for (int i = 0; i < 2; i++) {
                        for (int dx = -2; dx <= 12; dx++) {
                            rig.set(start[i].offset(dx, -1, 0), Blocks.STONE.defaultBlockState());
                            rig.set(start[i].offset(dx, 0, 0), Blocks.RAIL.defaultBlockState());
                        }
                        AbstractMinecart cart = EntityType.MINECART.create(rig.level(), EntitySpawnReason.COMMAND);
                        helper.assertTrue(cart != null, "minecart");
                        Vec3 at = Vec3.atBottomCenterOf(start[i]);
                        cart.snapTo(at.x, at.y, at.z, 0.0F, 0.0F);
                        carts[i] = rig.fx.add(cart);
                        helper.assertTrue(both[i].startRiding(cart, true, true), "rider " + i + " should board");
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
                    // The distance statistic is credited per step, as vanilla's rideTick credits it.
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
     * At 4x the owner boards, dismounts and boards a horse between ticks: every tick is 4 steps for rider and horse.
     * Then it sneaks, so vanilla's {@code rideTick} dismounts it in round one: that tick both take one step (missed
     * rounds are not made up), and the next is 4 again.
     */
    @GameTest(template = "empty", batch = "localfieldtime_mounted_board_and_dismount", timeoutTicks = 400)
    public static void boardingAndDismountingKeepEveryTicksSteps(GameTestHelper helper) {
        PlayerStepGameTests.Rig rig = new PlayerStepGameTests.Rig(helper);
        ServerPlayer subject = rig.player("lt-subject", true, rig.subjectFeet(), PlayerStepGameTests.Layout.FLOOR);
        Horse[] horse = new Horse[1];
        PlayerStepGameTests.PerTick[] rec = new PlayerStepGameTests.PerTick[1];
        Counters[] counters = new Counters[1];
        List<String> riding = new ArrayList<>();
        int ticks = 9;
        helper.startSequence()
                .thenWaitUntil(() -> rig.assertReady(subject))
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
                            helper.assertTrue(subject.startRiding(horse[0], true, true), "boarding after tick " + t);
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

    /** Two players in one boat in the owner's 4x field are an ordinary group: one step per tick each. */
    @GameTest(template = "empty", batch = "localfieldtime_mounted_two_players", timeoutTicks = 400)
    public static void twoPlayersInOneBoatStayOrdinary(GameTestHelper helper) {
        PlayerStepGameTests.Rig rig = new PlayerStepGameTests.Rig(helper);
        ServerPlayer owner = rig.player("lt-owner", true, rig.subjectFeet(), PlayerStepGameTests.Layout.FLOOR);
        ServerPlayer other = rig.player("lt-other", false, rig.subjectFeet(), PlayerStepGameTests.Layout.NONE);
        Boat[] boat = new Boat[1];
        PlayerStepGameTests.PerTick[] rec = new PlayerStepGameTests.PerTick[1];
        Counters[] counters = new Counters[1];
        int ticks = 8;
        helper.startSequence()
                .thenWaitUntil(() -> rig.assertReady(owner, other))
                .thenExecute(rig.fx.step(() -> {
                    Boat b = EntityType.OAK_BOAT.create(rig.level(), EntitySpawnReason.COMMAND);
                    helper.assertTrue(b != null, "boat");
                    Vec3 at = Vec3.atBottomCenterOf(rig.subjectFeet());
                    b.snapTo(at.x, at.y, at.z, 0.0F, 0.0F);
                    b.setNoGravity(true);
                    boat[0] = rig.fx.add(b);
                    helper.assertTrue(owner.startRiding(b, true, true), "owner boards");
                    helper.assertTrue(other.startRiding(b, true, true), "second player boards");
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
        Horse h = EntityType.HORSE.create(rig.level(), EntitySpawnReason.COMMAND);
        rig.helper.assertTrue(h != null, "horse");
        Vec3 at = Vec3.atBottomCenterOf(feet);
        h.snapTo(at.x, at.y, at.z, 0.0F, 0.0F);
        h.setNoAi(true);
        h.setNoGravity(true);
        h.setInvulnerable(true);
        h.setPersistenceRequired();
        h.setSilent(true);
        h.setTamed(true);
        rig.fx.add(h);
        h.setItemSlot(EquipmentSlot.SADDLE, new ItemStack(Items.SADDLE));
        rig.helper.assertTrue(h.isSaddled(), "the horse is saddled");
        return h;
    }

    private static <E extends Entity> E mount(PlayerStepGameTests.Rig rig, ServerPlayer rider, E vehicle) {
        rig.helper.assertTrue(rider.startRiding(vehicle, true, true), "rider should mount");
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
