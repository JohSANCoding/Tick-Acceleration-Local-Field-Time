package localfieldtime.gametest;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import localfieldtime.LocalFieldTime;
import localfieldtime.config.ServerConfig;
import localfieldtime.field.FieldIndex;
import localfieldtime.gametest.support.GameTest;
import localfieldtime.gametest.support.GameTestHolder;
import localfieldtime.gametest.support.PrefixGameTestTemplate;
import localfieldtime.gametest.support.Reflect;
import localfieldtime.step.player.PlayerStepper;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Covers an item entity near the end of its life in a field. Rig: an item in the field and a control outside, both set
 * to age {@link #START_AGE} at the end of tick 0, so the item must despawn after exactly 40 local steps and the control
 * after 40 ticks (lifespan 6000). Ticks are counted at the end of each level tick, or for the pickup test after the
 * server's player work.
 */
@GameTestHolder(LocalFieldTime.MODID)
@PrefixGameTestTemplate(false)
public final class ItemDespawnGameTests {
    private static final int QUARTER = 1; // 1/4x
    private static final int FAST = 16; // 4x
    private static final int TIMEOUT = 600;
    private static final int LIFESPAN = 6000; // ItemEntity.LIFETIME
    private static final int START_AGE = 5960;
    private static final int STEPS_LEFT = LIFESPAN - START_AGE; // 40

    private ItemDespawnGameTests() {
    }

    // ---------------------------------------------------------------------------------------------------------------
    // 1. Despawn after 40 local steps

    /** At 4x the item in the field is gone at the end of tick 10 (40 steps), alive at tick 9; the control at 40. */
    @GameTest(template = "empty", batch = "localfieldtime_item_despawn_fast", timeoutTicks = TIMEOUT)
    public static void itemDespawnsAfterFortyLocalStepsAtFourTimes(GameTestHelper helper) {
        despawn(helper, FAST, 10);
    }

    /**
     * At 1/4x, with the ages set at the end of a tick in which the item stepped, its next steps are ticks 4, 8, ...:
     * age 5999 at tick 156 (39 steps), still alive at tick 159, gone at tick 160.
     */
    @GameTest(template = "empty", batch = "localfieldtime_item_despawn_quarter", timeoutTicks = TIMEOUT)
    public static void itemDespawnsAfterFortyLocalStepsAtQuarterRate(GameTestHelper helper) {
        despawn(helper, QUARTER, 160);
    }

    private static void despawn(GameTestHelper helper, int rate, int subjectTicks) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        fx.activate(owner, rate);
        ItemEntity[] it = new ItemEntity[2];
        int ticks = Math.max(subjectTicks, STEPS_LEFT);
        Race race = new Race(fx, it, ticks);
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> fx.fieldCentre(10)))
                .thenWaitUntil(fx::assertFootprintTicking)
                .thenExecute(fx.step(() -> {
                    Vec3 c = fx.fieldCentre(10);
                    it[0] = item(fx, c.add(-3, 3, 0), Items.STICK);
                    it[1] = item(fx, c.add(ServerConfig.radius() + 6, 3, 0), Items.STICK);
                    it[0].setNeverPickUp();
                    it[1].setNeverPickUp();
                    FieldIndex index = fx.index();
                    helper.assertTrue(index.resolve(it[0].getX(), it[0].getY(), it[0].getZ()) != null, "item in field");
                    helper.assertTrue(index.resolve(it[1].getX(), it[1].getY(), it[1].getZ()) == null, "control out");
                }))
                .thenWaitUntil(() -> fx.assertEntityTicking(it))
                .thenExecute(fx.step(race::start))
                .thenWaitUntil(race::assertDone)
                .thenExecute(fx.step(() -> {
                    LocalFieldTime.LOGGER.info("Item despawn at rate {}: subject ages {}, control ages {}", rate,
                            race.ages.get(0), race.ages.get(1));
                    for (int n = 1; n <= ticks; n++) {
                        int steps = rate == FAST ? 4 * n : n / 4;
                        race.assertAt(n, 0, steps, "item in the field");
                        race.assertAt(n, 1, n, "control");
                    }
                    helper.assertTrue(race.alive(subjectTicks - 1, 0), "item in the field alive at tick "
                            + (subjectTicks - 1));
                    helper.assertFalse(race.alive(subjectTicks, 0), "item in the field gone at tick " + subjectTicks);
                    helper.assertValueEqual(it[0].getRemovalReason(), Entity.RemovalReason.DISCARDED, "despawned");
                    helper.assertTrue(race.alive(STEPS_LEFT - 1, 1), "control alive at tick 39");
                    helper.assertFalse(race.alive(STEPS_LEFT, 1), "control gone at tick 40");
                    if (rate == QUARTER) {
                        helper.assertValueEqual(race.age(156, 0), LIFESPAN - 1, "age at tick 156 (39 steps)");
                    } else {
                        helper.assertValueEqual(race.age(9, 0), START_AGE + 36, "age at tick 9 (36 steps)");
                        helper.assertTrue(race.alive(10, 1), "control alive when the item in the field despawns");
                    }
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    /** Sets both items to {@link #START_AGE} at the end of a tick in which the subject stepped, then records ticks. */
    private static final class Race {
        final TestFixture fx;
        final ItemEntity[] items;
        final int ticks;
        final List<List<Integer>> ages = List.of(new ArrayList<>(), new ArrayList<>());
        final List<List<Boolean>> alive = List.of(new ArrayList<>(), new ArrayList<>());
        boolean done;
        boolean armed;
        int lastAge = Integer.MIN_VALUE;
        int n;

        Race(TestFixture fx, ItemEntity[] items, int ticks) {
            this.fx = fx;
            this.items = items;
            this.ticks = ticks;
            fx.onCleanup(() -> done = true);
            TickProbe.takeError();
        }

        void start() {
            TickProbe.everyLevelTick(fx.level(), true, () -> {
                if (done) {
                    return true;
                }
                if (!armed) {
                    int a = items[0].getAge();
                    boolean stepped = lastAge != Integer.MIN_VALUE && a != lastAge;
                    lastAge = a;
                    if (stepped) {
                        setAge(items[0], START_AGE);
                        setAge(items[1], START_AGE);
                        armed = true;
                    }
                    return false;
                }
                n++;
                for (int i = 0; i < 2; i++) {
                    ages.get(i).add(items[i].getAge());
                    alive.get(i).add(!items[i].isRemoved());
                }
                if (n >= ticks) {
                    done = true;
                    return true;
                }
                return false;
            });
        }

        void assertDone() {
            TickProbe.assertNoError(fx.helper);
            if (n < ticks) {
                throw fx.helper.assertionException(Component.literal("recorded " + n + " of " + ticks + " ticks"));
            }
        }

        int age(int tick, int i) {
            return ages.get(i).get(tick - 1);
        }

        boolean alive(int tick, int i) {
            return alive.get(i).get(tick - 1);
        }

        /** After {@code steps} local steps the item has age {@code 5960 + min(steps, 40)} and is alive below 40. */
        void assertAt(int tick, int i, int steps, String what) {
            int s = Math.min(steps, STEPS_LEFT);
            if (age(tick, i) != START_AGE + s || alive(tick, i) != (s < STEPS_LEFT)) {
                throw fx.helper.assertionException(Component.literal(what + " at the end of tick " + tick + ": age "
                        + age(tick, i) + (alive(tick, i) ? " alive" : " removed") + ", expected age "
                        + (START_AGE + s) + (s < STEPS_LEFT ? " alive" : " removed")));
            }
        }
    }

    // ---------------------------------------------------------------------------------------------------------------
    // 2. Pickup just before the despawn

    /**
     * A survival player in a 4x field is moved onto the item at the end of tick 7 (age 5988, 12 steps left). In tick 8
     * the item takes its round-one step (5989) and round 2 starts with the player's first living step, which picks it
     * up within the level tick. It is held exactly once through tick 12, past tick 10 when it would have despawned.
     */
    @GameTest(template = "empty", batch = "localfieldtime_item_pickup_fast", timeoutTicks = TIMEOUT)
    public static void survivalPlayerPicksUpAnItemJustBeforeItDespawnsAtFourTimes(GameTestHelper helper) {
        PlayerStepGameTests.Rig rig = new PlayerStepGameTests.Rig(helper);
        BlockPos itemFeet = rig.subjectFeet();
        ServerPlayer owner = rig.player("lt-owner", true, rig.ownerFeet(), PlayerStepGameTests.Layout.FLOOR);
        ServerPlayer picker = rig.player("lt-picker", false, itemFeet.west(4), PlayerStepGameTests.Layout.FLOOR);
        rig.floor(itemFeet);
        ItemEntity[] it = new ItemEntity[2];
        int moveAt = 7;
        int ticks = 12;
        boolean[] stop = {false};
        rig.fx.onCleanup(() -> stop[0] = true);
        Map<Long, Boolean> presentAtLevelEnd = new HashMap<>();
        List<Integer> subjectAge = new ArrayList<>();
        List<Boolean> subjectAlive = new ArrayList<>();
        List<Integer> controlAge = new ArrayList<>();
        List<Boolean> controlAlive = new ArrayList<>();
        List<Integer> held = new ArrayList<>();
        List<Integer> loose = new ArrayList<>();
        List<Integer> pickerSteps = new ArrayList<>();
        List<Boolean> presentAtEnd = new ArrayList<>();
        int[] n = {-1};
        helper.startSequence()
                .thenWaitUntil(() -> rig.assertReady(owner, picker))
                .thenIdle(2)
                .thenExecute(rig.fx.step(() -> {
                    rig.fx.activate(owner, FAST);
                    it[0] = item(rig.fx, Vec3.atBottomCenterOf(itemFeet), Items.DIAMOND);
                    it[0].setPickUpDelay(0);
                    it[1] = item(rig.fx, Vec3.atBottomCenterOf(rig.controlFeet()).add(0, 2, 0), Items.DIAMOND);
                    it[1].setNeverPickUp();
                }))
                .thenWaitUntil(() -> rig.fx.assertEntityTicking(it))
                .thenIdle(2) // the field index is rebuilt at the next tick's snapshot
                .thenExecute(rig.fx.step(() -> {
                    FieldIndex index = rig.fx.index();
                    helper.assertValueEqual(index.size(), 1, "fields in the index");
                    helper.assertTrue(index.resolve(it[0].getX(), it[0].getY(), it[0].getZ()) != null, "item in field");
                    helper.assertTrue(index.resolve(it[1].getX(), it[1].getY(), it[1].getZ()) == null, "control out");
                    helper.assertTrue(index.resolve(picker.getX(), picker.getY(), picker.getZ()) != null,
                            "picker in the field");
                    helper.assertValueEqual(picker.getInventory().countItem(Items.DIAMOND), 0, "no diamond before");
                    TickProbe.everyLevelTick(rig.level(), true, () -> {
                        if (stop[0]) {
                            return true;
                        }
                        presentAtLevelEnd.put(rig.level().getGameTime(), !it[0].isRemoved());
                        return false;
                    });
                    ConnectionDriver.afterEachServerTick(() -> {
                        if (stop[0]) {
                            return true;
                        }
                        if (n[0] < 0) {
                            setAge(it[0], START_AGE);
                            setAge(it[1], START_AGE);
                            n[0] = 0;
                            return false;
                        }
                        n[0]++;
                        subjectAge.add(it[0].getAge());
                        subjectAlive.add(!it[0].isRemoved());
                        controlAge.add(it[1].getAge());
                        controlAlive.add(!it[1].isRemoved());
                        held.add(picker.getInventory().countItem(Items.DIAMOND));
                        loose.add(rig.level().getEntitiesOfClass(ItemEntity.class,
                                new AABB(itemFeet).inflate(64, 16, 64), e -> e.getItem().is(Items.DIAMOND)).size());
                        pickerSteps.add(PlayerStepper.stepsThisTick(picker));
                        presentAtEnd.add(presentAtLevelEnd.getOrDefault(rig.level().getGameTime(), false));
                        if (n[0] == moveAt) {
                            rig.place(picker, itemFeet); // onto the item, between ticks 7 and 8
                        }
                        return n[0] >= ticks;
                    });
                }))
                .thenWaitUntil(() -> {
                    rig.assertNoErrors();
                    helper.assertTrue(n[0] >= ticks, "waiting for the pickup window");
                })
                .thenExecute(rig.fx.step(() -> {
                    LocalFieldTime.LOGGER.info("Pickup at 4x: ages {}, alive {}, held {}, loose {}, picker steps {},"
                            + " present at level end {}, control ages {}", subjectAge, subjectAlive, held, loose,
                            pickerSteps, presentAtEnd, controlAge);
                    for (int t = 1; t <= ticks; t++) {
                        helper.assertValueEqual(controlAge.get(t - 1), START_AGE + t, "control age at tick " + t);
                        helper.assertTrue(controlAlive.get(t - 1), "control alive at tick " + t);
                        helper.assertValueEqual(pickerSteps.get(t - 1), 4, "picker's steps in tick " + t);
                    }
                    for (int t = 1; t <= moveAt; t++) {
                        helper.assertTrue(subjectAlive.get(t - 1), "item alive at tick " + t);
                        helper.assertValueEqual(subjectAge.get(t - 1), START_AGE + 4 * t, "item age at tick " + t);
                        helper.assertValueEqual(held.get(t - 1), 0, "nothing held at tick " + t);
                        helper.assertValueEqual(loose.get(t - 1), 2, "two loose diamonds at tick " + t);
                    }
                    int pick = moveAt + 1;
                    // Round 1: the item's step (age 5989); round 2 starts with the player's first living step.
                    helper.assertFalse(presentAtEnd.get(pick - 1), "item picked up within level tick " + pick);
                    helper.assertFalse(subjectAlive.get(pick - 1), "item picked up in tick " + pick);
                    helper.assertValueEqual(subjectAge.get(pick - 1), START_AGE + 4 * moveAt + 1,
                            "item age when picked up (one step into tick " + pick + ")");
                    helper.assertValueEqual(it[0].getRemovalReason(), Entity.RemovalReason.DISCARDED, "removal");
                    for (int t = pick; t <= ticks; t++) {
                        helper.assertValueEqual(held.get(t - 1), 1, "diamonds held at tick " + t);
                        helper.assertValueEqual(loose.get(t - 1), 1, "loose diamonds (the control) at tick " + t);
                    }
                }))
                .thenExecute(rig.fx::cleanup)
                .thenSucceed();
    }

    // ---------------------------------------------------------------------------------------------------------------

    private static ItemEntity item(TestFixture fx, Vec3 at, Item item) {
        ItemEntity e = new ItemEntity(fx.level(), at.x, at.y, at.z, new ItemStack(item), 0.0, 0.0, 0.0);
        e.setNoGravity(true);
        return fx.add(e);
    }

    /** {@code ItemEntity.age} has no setter. */
    private static void setAge(ItemEntity e, int age) {
        Reflect.setInt(e, ItemEntity.class, "age", age);
        if (e.getAge() != age) {
            throw new IllegalStateException("age not set: " + e.getAge());
        }
    }
}
