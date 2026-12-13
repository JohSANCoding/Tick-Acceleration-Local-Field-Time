package localfieldtime.gametest;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSet;
import com.mojang.datafixers.util.Pair;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import localfieldtime.LocalFieldTime;
import localfieldtime.config.ServerConfig;
import localfieldtime.field.Field;
import localfieldtime.gametest.support.GameTest;
import localfieldtime.gametest.support.GameTestHolder;
import localfieldtime.gametest.support.PrefixGameTestTemplate;
import localfieldtime.gametest.support.Reflect;
import localfieldtime.time.OwnTime;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.util.Unit;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.behavior.AnimalMakeLove;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.behavior.BehaviorControl;
import net.minecraft.world.entity.ai.behavior.GateBehavior;
import net.minecraft.world.entity.ai.behavior.LongJumpToRandomPos;
import net.minecraft.world.entity.ai.behavior.OneShot;
import net.minecraft.world.entity.ai.behavior.TradeWithVillager;
import net.minecraft.world.entity.ai.behavior.VillagerMakeLove;
import net.minecraft.world.entity.ai.behavior.warden.SonicBoom;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.NearestVisibleLivingEntities;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.animal.pig.Pig;
import net.minecraft.world.entity.animal.goat.Goat;
import net.minecraft.world.entity.animal.sniffer.Sniffer;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.monster.warden.Warden;
import net.minecraft.world.entity.monster.warden.WardenAi;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.entity.schedule.Activity;
import net.minecraft.world.entity.vehicle.minecart.Minecart;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Covers mob AI on the entity's own time ({@link OwnTime}). Rig: a mob in a field and an equal control outside every
 * field, counted at the end of level ticks or after each mob step ({@link TickProbe}). Mobs float with movement speed
 * 0, so they keep their places; each test has its own batch.
 */
@GameTestHolder(LocalFieldTime.MODID)
@PrefixGameTestTemplate(false)
public final class BrainTimeGameTests {
    private static final int QUARTER = 1; // 1/4x
    private static final int FAST = 16; // 4x
    private static final int EIGHT = 32; // 8x
    /** The counting behaviour's fixed duration (as vanilla's default). */
    private static final int DURATION = 60;
    /** Tick calls of one run of a {@code Behavior} with a fixed duration d: the start step and d more. */
    private static final int TICKS_PER_RUN = DURATION + 1;

    private BrainTimeGameTests() {
    }

    // ---------------------------------------------------------------------------------------------------------------
    // 1. Own time counts steps

    /** At 4x own time advances 80 in 20 ticks, outside 20; after the field is off the offset stays, +1 a tick. */
    @GameTest(template = "empty", batch = "localfieldtime_brain_owntime_fast", timeoutTicks = 400)
    public static void ownTimeCountsStepsAtFourTimes(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        fx.activate(owner, FAST);
        Villager[] v = new Villager[2];
        long[][] own = new long[2][2];
        int[][] steps = new int[2][2];
        long[] offsetAtOff = new long[1];
        long[][] after = new long[2][1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> fx.fieldCentre(20)))
                .thenWaitUntil(fx::assertFootprintTicking)
                .thenExecute(fx.step(() -> {
                    Vec3 c = fx.fieldCentre(20);
                    v[0] = villager(fx, c.add(2, 3, 0));
                    v[1] = villager(fx, c.add(ServerConfig.radius() + 6, 3, 0));
                }))
                .thenWaitUntil(() -> fx.assertEntityTicking(v))
                .thenExecute(fx.step(() -> window(fx, 20, v, own, steps)))
                .thenWaitUntil(() -> helper.assertTrue(own[0][1] != 0L, "window running"))
                .thenExecute(fx.step(() -> {
                    helper.assertValueEqual(steps[0][1] - steps[0][0], 80, "steps inside at 4x over 20 ticks");
                    helper.assertValueEqual(own[0][1] - own[0][0], 80L, "own time inside at 4x over 20 ticks");
                    helper.assertValueEqual(own[1][1] - own[1][0], 20L, "own time outside over 20 ticks");
                    helper.assertValueEqual(OwnTime.offsetOf(v[1]), 0L, "offset of the control");
                    helper.assertTrue(OwnTime.offsetOf(v[0]) > 0L, "offset inside is positive");
                    fx.manager.deactivate(owner);
                }))
                .thenIdle(2) // the stepper is dropped at the next tick start
                .thenExecute(fx.step(() -> {
                    offsetAtOff[0] = OwnTime.offsetOf(v[0]);
                    own[0][1] = 0L;
                    window(fx, 10, v, own, steps);
                }))
                .thenWaitUntil(() -> helper.assertTrue(own[0][1] != 0L, "window running"))
                .thenExecute(fx.step(() -> {
                    after[0][0] = own[0][1] - own[0][0];
                    after[1][0] = own[1][1] - own[1][0];
                    helper.assertValueEqual(after[0][0], 10L, "own time after the field is off, over 10 ticks");
                    helper.assertValueEqual(after[1][0], 10L, "own time of the control over 10 ticks");
                    helper.assertValueEqual(steps[0][1] - steps[0][0], 10, "steps after the field is off");
                    helper.assertValueEqual(OwnTime.offsetOf(v[0]), offsetAtOff[0], "the offset is kept");
                    LocalFieldTime.LOGGER.info("BRAIN-TIME own time 4x: offset kept {} after the field went off",
                            offsetAtOff[0]);
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    /** At 1/4x own time advances 10 in 40 ticks; outside 40. */
    @GameTest(template = "empty", batch = "localfieldtime_brain_owntime_quarter", timeoutTicks = 400)
    public static void ownTimeCountsStepsAtQuarter(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        fx.activate(owner, QUARTER);
        Villager[] v = new Villager[2];
        long[][] own = new long[2][2];
        int[][] steps = new int[2][2];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> fx.fieldCentre(20)))
                .thenWaitUntil(fx::assertFootprintTicking)
                .thenExecute(fx.step(() -> {
                    Vec3 c = fx.fieldCentre(20);
                    v[0] = villager(fx, c.add(2, 3, 0));
                    v[1] = villager(fx, c.add(ServerConfig.radius() + 6, 3, 0));
                }))
                .thenWaitUntil(() -> fx.assertEntityTicking(v))
                .thenExecute(fx.step(() -> window(fx, 40, v, own, steps)))
                .thenWaitUntil(() -> helper.assertTrue(own[0][1] != 0L, "window running"))
                .thenExecute(fx.step(() -> {
                    helper.assertValueEqual(steps[0][1] - steps[0][0], 10, "steps inside at 1/4x over 40 ticks");
                    helper.assertValueEqual(own[0][1] - own[0][0], 10L, "own time inside at 1/4x over 40 ticks");
                    helper.assertValueEqual(own[1][1] - own[1][0], 40L, "own time outside over 40 ticks");
                    helper.assertTrue(OwnTime.offsetOf(v[0]) < 0L, "offset inside is negative");
                    helper.assertValueEqual(OwnTime.offsetOf(v[1]), 0L, "offset of the control");
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    /**
     * Samples own time and {@code tickCount} of {@code v} at the end of this level tick's successor (sample 0) and
     * {@code ticks} level ticks later (sample 1, written last into {@code own[0][1]}).
     */
    private static void window(TestFixture fx, int ticks, LivingEntity[] v, long[][] own, int[][] steps) {
        ServerLevel level = fx.level();
        int[] taken = new int[1];
        TickProbe.everyLevelTick(level, true, () -> {
            int i = taken[0]++;
            if (i != 0 && i != ticks) {
                return false;
            }
            int slot = i == 0 ? 0 : 1;
            for (int k = v.length - 1; k >= 0; k--) {
                steps[k][slot] = v[k].tickCount;
                own[k][slot] = OwnTime.of(v[k], level.getGameTime());
            }
            return i == ticks;
        });
    }

    // ---------------------------------------------------------------------------------------------------------------
    // 2. A behaviour's duration is counted in steps

    /** A duration-60 behaviour gets 61 tick calls per run at 4x, as at 1x. */
    @GameTest(template = "empty", batch = "localfieldtime_brain_duration_fast", timeoutTicks = 400)
    public static void behaviourDurationCountsStepsAtFourTimes(GameTestHelper helper) {
        behaviourDuration(helper, FAST, "4x");
    }

    /** A duration-60 behaviour gets 61 tick calls per run at 1/4x, as at 1x. */
    @GameTest(template = "empty", batch = "localfieldtime_brain_duration_quarter", timeoutTicks = 600)
    public static void behaviourDurationCountsStepsAtQuarter(GameTestHelper helper) {
        behaviourDuration(helper, QUARTER, "1/4x");
    }

    private static void behaviourDuration(GameTestHelper helper, int rate, String name) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        fx.activate(owner, rate);
        Villager[] v = new Villager[2];
        CountingBehavior[] b = new CountingBehavior[2];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> fx.fieldCentre(20)))
                .thenWaitUntil(fx::assertFootprintTicking)
                .thenExecute(fx.step(() -> {
                    Vec3 c = fx.fieldCentre(20);
                    v[0] = villager(fx, c.add(2, 3, 0));
                    v[1] = villager(fx, c.add(ServerConfig.radius() + 6, 3, 0));
                }))
                .thenWaitUntil(() -> fx.assertEntityTicking(v))
                .thenExecute(fx.step(() -> {
                    for (int k = 0; k < 2; k++) {
                        b[k] = new CountingBehavior();
                        addCore(v[k].getBrain(), 99, List.of(b[k]));
                    }
                }))
                .thenWaitUntil(() -> helper.assertTrue(b[0].runs.size() >= 1 && b[1].runs.size() >= 1,
                        "waiting for one complete run each"))
                .thenExecute(fx.step(() -> {
                    LocalFieldTime.LOGGER.info("BRAIN-TIME behaviour duration at {}: inside runs {} (steps {}), control runs {} "
                            + "(steps {})", name, b[0].runs, b[0].runSteps, b[1].runs, b[1].runSteps);
                    helper.assertValueEqual(b[1].runs.get(0), TICKS_PER_RUN, "tick calls per run at 1x (control)");
                    helper.assertValueEqual(b[0].runs.get(0), TICKS_PER_RUN, "tick calls per run at " + name);
                    helper.assertValueEqual(b[0].runSteps.get(0), b[1].runSteps.get(0),
                            "steps from start to stop, " + name + " against 1x");
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    /**
     * A fixed-duration behaviour that counts its calls and checks every {@code gameTime} it receives against the
     * owner's own time then.
     */
    static final class CountingBehavior extends Behavior<LivingEntity> {
        int starts;
        int stops;
        int ticks;
        int canStillUseCalls;
        private int current;
        private int startStep;
        /** Tick calls of each completed run, in order. */
        final List<Integer> runs = new ArrayList<>();
        /** Owner steps from each completed run's start to its stop. */
        final List<Integer> runSteps = new ArrayList<>();
        /** Calls whose {@code gameTime} equalled the owner's own time then. */
        int ownTimeCalls;
        /** Calls whose {@code gameTime} differed from the owner's own time then. */
        int otherTimeCalls;
        /** The first differing value, the own time and the world time then, for the log. */
        long firstOther;
        long firstOtherOwn;
        long firstOtherWorld;
        /** The value the last stop received and the own time then. */
        long lastStopTime;
        long lastStopOwn;

        CountingBehavior() {
            super(ImmutableMap.of(), DURATION);
        }

        private void see(ServerLevel level, LivingEntity entity, long gameTime) {
            long own = OwnTime.of(entity, level.getGameTime());
            if (gameTime == own) {
                ownTimeCalls++;
            } else {
                if (otherTimeCalls == 0) {
                    firstOther = gameTime;
                    firstOtherOwn = own;
                    firstOtherWorld = level.getGameTime();
                }
                otherTimeCalls++;
            }
        }

        @Override
        protected boolean canStillUse(ServerLevel level, LivingEntity entity, long gameTime) {
            see(level, entity, gameTime);
            canStillUseCalls++;
            return true;
        }

        @Override
        protected void start(ServerLevel level, LivingEntity entity, long gameTime) {
            see(level, entity, gameTime);
            starts++;
            current = 0;
            startStep = entity.tickCount;
        }

        @Override
        protected void tick(ServerLevel level, LivingEntity owner, long gameTime) {
            see(level, owner, gameTime);
            ticks++;
            current++;
        }

        @Override
        protected void stop(ServerLevel level, LivingEntity entity, long gameTime) {
            see(level, entity, gameTime);
            stops++;
            runs.add(current);
            runSteps.add(entity.tickCount - startStep);
            lastStopTime = gameTime;
            lastStopOwn = OwnTime.of(entity, level.getGameTime());
        }
    }

    /** Adds {@code behaviours} to the brain's CORE activity at priorities from {@code priority} on. */
    private static <E extends LivingEntity> void addCore(Brain<E> brain, int priority,
            List<? extends BehaviorControl<? super E>> behaviours) {
        ImmutableList.Builder<Pair<Integer, BehaviorControl<? super E>>> pairs = ImmutableList.builder();
        for (int i = 0; i < behaviours.size(); i++) {
            pairs.add(Pair.of(priority + i, behaviours.get(i)));
        }
        brain.addActivity(Activity.CORE, pairs.build(), ImmutableSet.of(), ImmutableSet.of());
    }

    /** A one-shot trigger that records whether each call received the world time. */
    static final class WorldTimeTrigger extends OneShot<LivingEntity> {
        int worldCalls;
        int otherCalls;

        @Override
        public Set<MemoryModuleType<?>> getRequiredMemories() {
            return Set.of();
        }

        @Override
        public boolean trigger(ServerLevel level, LivingEntity entity, long gameTime) {
            if (gameTime == level.getGameTime()) {
                worldCalls++;
            } else {
                otherCalls++;
            }
            return true;
        }
    }

    // ---------------------------------------------------------------------------------------------------------------
    // 6. A behaviour lives on own time; a one-shot on world time

    /**
     * A villager with offset 100000 in a 4x field: start, canStillUse, tick, a time-out stop and a stop from
     * {@code Brain.stopAll} receive own time converted exactly once (twice would add the offset twice); a one-shot
     * trigger on the same brain receives world time.
     */
    @GameTest(template = "empty", batch = "localfieldtime_brain_own_time_args", timeoutTicks = 400)
    public static void behaviourLivesOnOwnTime(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        fx.activate(owner, FAST);
        Villager[] v = new Villager[1];
        CountingBehavior[] b = new CountingBehavior[1];
        WorldTimeTrigger[] t = new WorldTimeTrigger[1];
        int[] naturalStops = new int[1];
        int[] naturalStop = new int[2];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> fx.fieldCentre(20)))
                .thenWaitUntil(fx::assertFootprintTicking)
                .thenExecute(fx.step(() -> v[0] = villager(fx, fx.fieldCentre(20).add(2, 3, 0))))
                .thenWaitUntil(() -> fx.assertEntityTicking(v))
                .thenExecute(fx.step(() -> {
                    ((OwnTime) v[0]).localfieldtime$setTimeOffset(100_000L);
                    b[0] = new CountingBehavior();
                    t[0] = new WorldTimeTrigger();
                    addCore(v[0].getBrain(), 99, List.of(b[0], t[0]));
                }))
                // first run ends by time-out (stop through tickOrStop); then let the second run tick a little
                .thenWaitUntil(() -> helper.assertTrue(b[0].runs.size() >= 1 && b[0].starts >= 2 && b[0].ticks
                        >= TICKS_PER_RUN + 5, "waiting for the second run"))
                .thenExecute(fx.step(() -> {
                    naturalStops[0] = b[0].stops;
                    naturalStop[0] = b[0].runs.get(0);
                    b[0].lastStopTime = 0L;
                    v[0].getBrain().stopAll(fx.level(), v[0]); // a stop from outside the behaviour
                    naturalStop[1] = b[0].stops;
                }))
                .thenExecute(fx.step(() -> {
                    LocalFieldTime.LOGGER.info("BRAIN-TIME behaviour arguments: own-time calls {}, other {} (first {} own {} world "
                            + "{}); starts {} canStillUse {} ticks {} stops {} (natural {}, after stopAll {}), stopAll's "
                            + "value {} own {}; trigger world {} other {}; offset {}; runs {}", b[0].ownTimeCalls,
                            b[0].otherTimeCalls, b[0].firstOther, b[0].firstOtherOwn, b[0].firstOtherWorld, b[0].starts,
                            b[0].canStillUseCalls, b[0].ticks, b[0].stops, naturalStops[0], naturalStop[1],
                            b[0].lastStopTime, b[0].lastStopOwn, t[0].worldCalls, t[0].otherCalls,
                            OwnTime.offsetOf(v[0]), b[0].runs);
                    helper.assertTrue(OwnTime.offsetOf(v[0]) >= 100_000L, "the offset is large and non-zero");
                    helper.assertValueEqual(b[0].otherTimeCalls, 0, "behaviour calls given a value other than own time");
                    helper.assertValueEqual(naturalStops[0], 1, "stops through tickOrStop before stopAll");
                    helper.assertValueEqual(naturalStop[1], 2, "stops after stopAll");
                    helper.assertValueEqual(b[0].lastStopTime, b[0].lastStopOwn, "stopAll's stop received own time");
                    helper.assertValueEqual(b[0].runs.get(0), TICKS_PER_RUN, "tick calls of the first run");
                    // tickOrStop calls canStillUse only when not timed out, and it always answers true here
                    helper.assertValueEqual(b[0].canStillUseCalls, b[0].ticks, "canStillUse calls, one per tick");
                    helper.assertValueEqual(b[0].ownTimeCalls,
                            b[0].starts + b[0].canStillUseCalls + b[0].ticks + b[0].stops, "all calls on own time");
                    helper.assertTrue(t[0].worldCalls > 0, "the one-shot trigger ran");
                    helper.assertValueEqual(t[0].otherCalls, 0, "one-shot calls given a value other than world time");
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    // ---------------------------------------------------------------------------------------------------------------
    // 7. AcquirePoi with a large offset

    /**
     * A villager with offset 100000 in a 4x field claims a bed and a job site placed after its first searches failed,
     * within {@value #POI_BOUND} server ticks, as the control does. Separate floating islands keep each villager from
     * pathing to the other's blocks.
     */
    @GameTest(template = "empty", batch = "localfieldtime_brain_acquire_poi", timeoutTicks = 600)
    public static void villagerWithLargeOffsetStillAcquiresPoi(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        fx.activate(owner, FAST);
        Villager[] v = new Villager[2];
        BlockPos[] base = new BlockPos[2];
        long[] placed = new long[1];
        long[][] got = {{-1L, -1L}, {-1L, -1L}}; // [villager][0 = home, 1 = job site]: game time first seen
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> fx.fieldCentre(20)))
                .thenWaitUntil(fx::assertFootprintTicking)
                .thenExecute(fx.step(() -> {
                    Vec3 c = fx.fieldCentre(20);
                    base[0] = BlockPos.containing(c.x + 3, c.y + 4, c.z);
                    base[1] = BlockPos.containing(c.x + ServerConfig.radius() + 6, c.y + 4, c.z);
                    for (int k = 0; k < 2; k++) {
                        island(fx, base[k]);
                        Villager vil = create(fx, EntityType.VILLAGER);
                        vil.setInvulnerable(true);
                        vil.setPersistenceRequired();
                        vil.setSilent(true);
                        vil.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(0.0);
                        vil.snapTo(base[k].getX() + 0.5, base[k].getY() + 1, base[k].getZ() + 0.5, 0.0F, 0.0F);
                        v[k] = fx.add(vil);
                    }
                    helper.assertTrue(fx.index().resolve(v[0].getX(), v[0].getY(), v[0].getZ()) != null,
                            "villager 0 is inside the field");
                    helper.assertTrue(fx.index().resolve(v[1].getX(), v[1].getY(), v[1].getZ()) == null,
                            "villager 1 is outside every field");
                }))
                .thenWaitUntil(() -> fx.assertEntityTicking(v))
                .thenExecute(fx.step(() -> ((OwnTime) v[0]).localfieldtime$setTimeOffset(100_000L)))
                .thenIdle(60) // several failed searches each (first after < 20 ticks, then every 20 to 39)
                .thenExecute(fx.step(() -> {
                    for (int k = 0; k < 2; k++) {
                        helper.assertFalse(v[k].getBrain().hasMemoryValue(MemoryModuleType.HOME), "no home yet");
                        placePois(fx, base[k]);
                    }
                    placed[0] = fx.level().getGameTime();
                    TickProbe.everyLevelTick(fx.level(), true, () -> {
                        long now = fx.level().getGameTime();
                        boolean done = true;
                        for (int k = 0; k < 2; k++) {
                            if (v[k].isRemoved()) {
                                return true;
                            }
                            if (got[k][0] < 0 && v[k].getBrain().hasMemoryValue(MemoryModuleType.HOME)) {
                                got[k][0] = now;
                            }
                            if (got[k][1] < 0 && (v[k].getBrain().hasMemoryValue(MemoryModuleType.POTENTIAL_JOB_SITE)
                                    || v[k].getBrain().hasMemoryValue(MemoryModuleType.JOB_SITE)
                                    || !v[k].getVillagerData().profession().is(VillagerProfession.NONE))) {
                                got[k][1] = now;
                            }
                            done &= got[k][0] >= 0 && got[k][1] >= 0;
                        }
                        return done || now - placed[0] > POI_BOUND + 5;
                    });
                }))
                .thenWaitUntil(() -> helper.assertTrue(fx.level().getGameTime() - placed[0] > POI_BOUND + 5
                        || (got[0][0] >= 0 && got[0][1] >= 0 && got[1][0] >= 0 && got[1][1] >= 0),
                        "waiting for both villagers' claims"))
                .thenExecute(fx.step(() -> {
                    LocalFieldTime.LOGGER.info("BRAIN-TIME AcquirePoi: ticks after placing to home/job site: inside {}/{}, control "
                            + "{}/{} (-1: none); inside offset {}", d(got[0][0], placed[0]), d(got[0][1], placed[0]),
                            d(got[1][0], placed[0]), d(got[1][1], placed[0]), OwnTime.offsetOf(v[0]));
                    String[] what = {"home", "job site"};
                    for (int k = 0; k < 2; k++) {
                        for (int j = 0; j < 2; j++) {
                            long t = d(got[k][j], placed[0]);
                            helper.assertTrue(t >= 0 && t <= POI_BOUND, (k == 0 ? "4x, offset 100000" : "control")
                                    + ": " + what[j] + " claimed after " + t + " ticks, bound " + POI_BOUND);
                        }
                    }
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    /** The AcquirePoi bound in server ticks: it retries every 20 to 39 world ticks, plus one step's slack. */
    private static final int POI_BOUND = 45;

    private static long d(long t, long from) {
        return t < 0 ? -1L : t - from;
    }

    /** A 7 x 5 stone floor with {@code base} at its west-middle edge plus 1; cleared again on clean-up. */
    private static void island(TestFixture fx, BlockPos base) {
        island(fx, base, -1, 5, -2, 2, Blocks.STONE);
    }

    /**
     * A floor of {@code block} from {@code base + (x0, 0, z0)} to {@code base + (x1, 0, z1)} with 3 blocks of air
     * above;
     * the floor and the air layers (and anything placed in them) are cleared to air on clean-up.
     */
    private static void island(TestFixture fx, BlockPos base, int x0, int x1, int z0, int z1, Block block) {
        ServerLevel level = fx.level();
        List<BlockPos> set = new ArrayList<>();
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                BlockPos p = base.offset(x, 0, z);
                level.setBlockAndUpdate(p, block.defaultBlockState());
                set.add(p);
                for (int y = 1; y <= 3; y++) {
                    level.setBlockAndUpdate(p.above(y), Blocks.AIR.defaultBlockState());
                    set.add(p.above(y));
                }
            }
        }
        fx.onCleanup(() -> {
            for (BlockPos p : set) {
                level.setBlockAndUpdate(p, Blocks.AIR.defaultBlockState());
            }
        });
    }

    /** A free bed two blocks east of the villager and a composter (farmer's job site) two blocks south-east. */
    private static void placePois(TestFixture fx, BlockPos base) {
        ServerLevel level = fx.level();
        BlockPos foot = base.offset(2, 1, 0);
        BlockPos head = foot.east();
        level.setBlockAndUpdate(foot, Blocks.RED_BED.defaultBlockState()
                .setValue(BedBlock.FACING, Direction.EAST).setValue(BedBlock.PART, BedPart.FOOT));
        level.setBlockAndUpdate(head, Blocks.RED_BED.defaultBlockState()
                .setValue(BedBlock.FACING, Direction.EAST).setValue(BedBlock.PART, BedPart.HEAD));
        level.setBlockAndUpdate(base.offset(2, 1, 2), Blocks.COMPOSTER.defaultBlockState());
    }

    // ---------------------------------------------------------------------------------------------------------------
    // 8. Own time of a passenger

    /** A villager riding a minecart in a 4x field counts its own steps (+80 in 20 ticks); a run has 61 tick calls. */
    @GameTest(template = "empty", batch = "localfieldtime_brain_passenger", timeoutTicks = 400)
    public static void passengerCountsOwnSteps(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        fx.activate(owner, FAST);
        Villager[] v = new Villager[1];
        Minecart[] cart = new Minecart[1];
        long[][] own = new long[1][2];
        int[][] steps = new int[1][2];
        CountingBehavior[] b = new CountingBehavior[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> fx.fieldCentre(20)))
                .thenWaitUntil(fx::assertFootprintTicking)
                .thenExecute(fx.step(() -> {
                    Vec3 at = fx.fieldCentre(20).add(2, 3, 0);
                    Minecart m = EntityType.MINECART.create(fx.level(), EntitySpawnReason.COMMAND);
                    helper.assertTrue(m != null, "minecart created");
                    m.snapTo(at.x, at.y, at.z, 0.0F, 0.0F);
                    m.setNoGravity(true);
                    m.setDeltaMovement(Vec3.ZERO);
                    cart[0] = fx.add(m);
                    v[0] = villager(fx, at);
                    helper.assertTrue(v[0].startRiding(cart[0], true, true), "villager boards the minecart");
                }))
                .thenWaitUntil(() -> fx.assertEntityTicking(cart[0], v[0]))
                .thenExecute(fx.step(() -> {
                    helper.assertTrue(v[0].getVehicle() == cart[0], "villager rides the minecart");
                    b[0] = new CountingBehavior();
                    addCore(v[0].getBrain(), 99, List.of(b[0]));
                    window(fx, 20, v, own, steps);
                }))
                .thenWaitUntil(() -> helper.assertTrue(own[0][1] != 0L, "window running"))
                .thenWaitUntil(() -> helper.assertTrue(b[0].runs.size() >= 1, "waiting for one complete run"))
                .thenExecute(fx.step(() -> {
                    LocalFieldTime.LOGGER.info("BRAIN-TIME passenger: steps {}, own time {} over 20 ticks, runs {}, riding {}",
                            steps[0][1] - steps[0][0], own[0][1] - own[0][0], b[0].runs, v[0].getVehicle() == cart[0]);
                    helper.assertTrue(v[0].getVehicle() == cart[0], "still riding");
                    helper.assertValueEqual(steps[0][1] - steps[0][0], 80, "passenger steps at 4x over 20 ticks");
                    helper.assertValueEqual(own[0][1] - own[0][0], 80L, "passenger own time at 4x over 20 ticks");
                    helper.assertValueEqual(b[0].runs.get(0), TICKS_PER_RUN, "tick calls per run as a passenger");
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    // ---------------------------------------------------------------------------------------------------------------
    // 3. The warden's sonic boom

    /** Exactly one sonic boom per SonicBoom run at 4x, as at 1x. */
    @GameTest(template = "empty", batch = "localfieldtime_brain_warden_fast", timeoutTicks = 400)
    public static void wardenBoomsOncePerRunAtFourTimes(GameTestHelper helper) {
        wardenBooms(helper, FAST, "4x");
    }

    /** Exactly one sonic boom per SonicBoom run at 1/4x, as at 1x. */
    @GameTest(template = "empty", batch = "localfieldtime_brain_warden_quarter", timeoutTicks = 600)
    public static void wardenBoomsOncePerRunAtQuarter(GameTestHelper helper) {
        wardenBooms(helper, QUARTER, "1/4x");
    }

    private static void wardenBooms(GameTestHelper helper, int rate, String name) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        fx.activate(owner, rate);
        Warden[] w = new Warden[2];
        IronGolem[] g = new IronGolem[2];
        BoomLog[] log = new BoomLog[2];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> fx.fieldCentre(20)))
                .thenWaitUntil(fx::assertFootprintTicking)
                .thenExecute(fx.step(() -> {
                    Vec3 c = fx.fieldCentre(20);
                    double out = ServerConfig.radius() + 6;
                    w[0] = warden(fx, c.add(-4, 1, 0));
                    g[0] = golem(fx, c.add(4, 1, 0));
                    w[1] = warden(fx, c.add(out, 1, 0));
                    g[1] = golem(fx, c.add(out + 8, 1, 0));
                }))
                .thenWaitUntil(() -> fx.assertEntityTicking(w[0], w[1], g[0], g[1]))
                .thenExecute(fx.step(() -> {
                    for (int k = 0; k < 2; k++) {
                        helper.assertTrue(fx.index().resolve(w[k].getX(), w[k].getY(), w[k].getZ()) != null == (k == 0),
                                "warden " + k + " field membership");
                        helper.assertTrue(fx.index().resolve(g[k].getX(), g[k].getY(), g[k].getZ()) != null == (k == 0),
                                "golem " + k + " field membership");
                        aim(w[k], g[k]);
                        log[k] = BoomLog.start(w[k], g[k]);
                    }
                }))
                .thenWaitUntil(() -> helper.assertTrue(log[0].runs.size() >= 1 && log[1].runs.size() >= 1,
                        "waiting for one complete SonicBoom run each"))
                .thenExecute(fx.step(() -> {
                    LocalFieldTime.LOGGER.info("BRAIN-TIME warden at {}: inside booms per run {} (run steps {}), control {} ({})",
                            name, log[0].runs, log[0].runSteps, log[1].runs, log[1].runSteps);
                    helper.assertValueEqual(log[1].runs.get(0), 1, "booms in the first run at 1x (control)");
                    helper.assertValueEqual(log[0].runs.get(0), 1, "booms in the first run at " + name);
                    helper.assertValueEqual(log[0].runSteps.get(0), log[1].runSteps.get(0),
                            "steps of the first run, " + name + " against 1x");
                    log[0].done = true;
                    log[1].done = true;
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    /**
     * Puts {@code warden} straight into its fight against {@code target}: angry at it, attack target set without the
     * 200-step cooldown {@code Warden.setAttackTarget} adds, a long dig cooldown (so DIG never wins over FIGHT) and its
     * activity updated now.
     */
    private static void aim(Warden warden, LivingEntity target) {
        warden.getBrain().setMemoryWithExpiry(MemoryModuleType.DIG_COOLDOWN, Unit.INSTANCE, 1_000_000L);
        warden.increaseAngerAt(target, 150, false);
        warden.getBrain().setMemory(MemoryModuleType.ATTACK_TARGET, target);
        WardenAi.updateActivity(warden.getBrain());
    }

    /** Per warden step: whether SonicBoom runs, and booms counted by the target's health loss (10 each). */
    private static final class BoomLog {
        final List<Integer> runs = new ArrayList<>();
        final List<Integer> runSteps = new ArrayList<>();
        boolean done;
        private boolean running;
        private int booms;
        private int steps;
        private float health;

        static BoomLog start(Warden warden, LivingEntity target) {
            BoomLog log = new BoomLog();
            log.health = target.getHealth();
            TickProbe.everyEntityTick(warden, true, () -> {
                if (log.done || warden.isRemoved() || target.isRemoved()) {
                    return true;
                }
                float h = target.getHealth();
                int hits = Math.round((log.health - h) / 10.0F);
                log.health = h;
                boolean now = warden.getBrain().getRunningBehaviors().stream().anyMatch(x -> x instanceof SonicBoom);
                if (now) {
                    if (!log.running) {
                        log.booms = 0;
                        log.steps = 0;
                    }
                    log.booms += hits;
                    log.steps++;
                } else if (log.running) {
                    log.booms += hits; // cannot happen: the stop step does not boom
                    log.runs.add(log.booms);
                    log.runSteps.add(log.steps);
                }
                log.running = now;
                return false;
            });
            return log;
        }
    }

    // ---------------------------------------------------------------------------------------------------------------
    // 4. MeleeAttackGoal's re-check gate

    /** At 4x the goal re-checks canUse after 20 own steps, 5 server ticks; at 1x after 20 steps, 20 ticks. */
    @GameTest(template = "empty", batch = "localfieldtime_brain_melee_fast", timeoutTicks = 400)
    public static void meleeGateCountsOwnSteps(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        fx.activate(owner, FAST);
        Zombie[] z = new Zombie[2];
        Pig[] p = new Pig[2];
        GateProbe[] probe = new GateProbe[2];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> fx.fieldCentre(20)))
                .thenWaitUntil(fx::assertFootprintTicking)
                .thenExecute(fx.step(() -> {
                    Vec3 c = fx.fieldCentre(20);
                    double out = ServerConfig.radius() + 6;
                    z[0] = zombie(fx, c.add(2, 3, 0));
                    p[0] = pig(fx, c.add(3, 3, 0));
                    z[1] = zombie(fx, c.add(out, 3, 0));
                    p[1] = pig(fx, c.add(out + 1, 3, 0));
                    for (Pig victim : p) {
                        victim.setInvulnerable(false); // Mob.setTarget refuses an invulnerable target
                    }
                }))
                .thenWaitUntil(() -> fx.assertEntityTicking(z[0], z[1], p[0], p[1]))
                // Mob.serverAiStep runs the full goal tick (canUse) on every other step, except while tickCount <= 1,
                // when it always does; add the probe only after that, so every check falls on the same parity.
                .thenWaitUntil(() -> helper.assertTrue(z[0].tickCount > 3 && z[1].tickCount > 3,
                        "waiting for the zombies' first steps"))
                .thenExecute(fx.step(() -> {
                    for (int k = 0; k < 2; k++) {
                        probe[k] = new GateProbe(z[k], p[k]);
                        z[k].goalSelector.addGoal(1, probe[k]);
                    }
                }))
                .thenWaitUntil(() -> helper.assertTrue(probe[0].startStep >= 0 && probe[1].startStep >= 0,
                        "waiting for both goals to start"))
                .thenExecute(fx.step(() -> {
                    LocalFieldTime.LOGGER.info("BRAIN-TIME melee gate: inside {} steps / {} ticks, control {} steps / {} ticks",
                            probe[0].startStep - probe[0].firstStep, probe[0].startGame - probe[0].firstGame,
                            probe[1].startStep - probe[1].firstStep, probe[1].startGame - probe[1].firstGame);
                    helper.assertValueEqual(probe[1].startStep - probe[1].firstStep, 20, "control: steps to re-check");
                    helper.assertValueEqual(probe[1].startGame - probe[1].firstGame, 20L, "control: ticks to re-check");
                    helper.assertValueEqual(probe[0].startStep - probe[0].firstStep, 20, "4x: steps to re-check");
                    helper.assertValueEqual(probe[0].startGame - probe[0].firstGame, 5L, "4x: ticks to re-check");
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    /**
     * A {@code MeleeAttackGoal} that records its first {@code canUse} call (the mob has no target then, so it fails
     * after passing the 20-step gate, and the target is given right after) and the step on which it starts.
     */
    private static final class GateProbe extends MeleeAttackGoal {
        private final LivingEntity victim;
        int firstStep = -1;
        long firstGame;
        int startStep = -1;
        long startGame;

        GateProbe(Zombie zombie, LivingEntity victim) {
            super(zombie, 1.0, true);
            this.victim = victim;
        }

        @Override
        public boolean canUse() {
            boolean result = super.canUse();
            if (firstStep < 0) {
                firstStep = mob.tickCount;
                firstGame = mob.level().getGameTime();
                mob.setTarget(victim);
            }
            return result;
        }

        @Override
        public void start() {
            if (startStep < 0) {
                startStep = mob.tickCount;
                startGame = mob.level().getGameTime();
            }
            super.start();
        }
    }

    // ---------------------------------------------------------------------------------------------------------------
    // 5. Save and load

    /** A non-zero offset is saved under one key and read back; offset 0 writes no key. */
    @GameTest(template = "empty", batch = "localfieldtime_brain_save", timeoutTicks = 100)
    public static void offsetIsSavedAndLoaded(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        long[] values = {1234L, -987L};
        for (long value : values) {
            Pig a = EntityType.PIG.create(level, EntitySpawnReason.COMMAND);
            Pig b = EntityType.PIG.create(level, EntitySpawnReason.COMMAND);
            helper.assertTrue(a != null && b != null, "pigs created");
            ((OwnTime) a).localfieldtime$setTimeOffset(value);
            CompoundTag tag = save(a);
            helper.assertTrue(tag.contains(OwnTime.NBT_KEY), "key written for offset " + value);
            helper.assertValueEqual(tag.getLongOr(OwnTime.NBT_KEY, 0L), value, "saved offset");
            load(b, tag);
            helper.assertValueEqual(OwnTime.offsetOf(b), value, "loaded offset");
            a.discard();
            b.discard();
        }
        Pig zero = EntityType.PIG.create(level, EntitySpawnReason.COMMAND);
        Pig loaded = EntityType.PIG.create(level, EntitySpawnReason.COMMAND);
        helper.assertTrue(zero != null && loaded != null, "pigs created");
        CompoundTag tag = save(zero);
        helper.assertFalse(tag.contains(OwnTime.NBT_KEY), "offset 0 writes no key");
        ((OwnTime) loaded).localfieldtime$setTimeOffset(55L);
        load(loaded, tag);
        helper.assertValueEqual(OwnTime.offsetOf(loaded), 0L, "a tag without the key loads as offset 0");
        // A world saved before the rename: the old key is read, and the next save writes the new key only.
        tag.putLong(OwnTime.LEGACY_NBT_KEY, 321L);
        load(loaded, tag);
        helper.assertValueEqual(OwnTime.offsetOf(loaded), 321L, "the old key is read");
        CompoundTag resaved = save(loaded);
        helper.assertValueEqual(resaved.getLongOr(OwnTime.NBT_KEY, 0L), 321L, "saved again under the new key");
        helper.assertFalse(resaved.contains(OwnTime.LEGACY_NBT_KEY), "the old key is not written");
        tag.putLong(OwnTime.NBT_KEY, 7L);
        load(loaded, tag);
        helper.assertValueEqual(OwnTime.offsetOf(loaded), 7L, "the new key wins over the old one");
        // A villager's own save path (its readAdditionalSaveData also rebuilds the brain).
        Villager v = EntityType.VILLAGER.create(level, EntitySpawnReason.COMMAND);
        Villager v2 = EntityType.VILLAGER.create(level, EntitySpawnReason.COMMAND);
        helper.assertTrue(v != null && v2 != null, "villagers created");
        ((OwnTime) v).localfieldtime$setTimeOffset(42L);
        load(v2, save(v));
        helper.assertValueEqual(OwnTime.offsetOf(v2), 42L, "villager offset after save and load");
        zero.discard();
        loaded.discard();
        v.discard();
        v2.discard();
        helper.succeed();
    }

    /** Saves {@code entity} without its id, as a chunk save writes it. */
    private static CompoundTag save(Entity entity) {
        TagValueOutput out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, entity.registryAccess());
        entity.saveWithoutId(out);
        return out.buildResult();
    }

    /** Loads {@code tag} into {@code entity}, as a chunk load does. */
    private static void load(Entity entity, CompoundTag tag) {
        entity.load(TagValueInput.create(ProblemReporter.DISCARDING, entity.registryAccess(), tag));
    }

    // ---------------------------------------------------------------------------------------------------------------
    // 9. and 10. Breeding in a field (VillagerMakeLove, AnimalMakeLove)

    /**
     * Watches a pair's parents: when each one's {@code kind} behaviour started, forgotten if the run ends unbred.
     * The first step after which a parent's age is positive is the birth, in the breeder's own step (breeding sets both
     * ages there), and babies born in that step nearby are counted at once.
     */
    static final class BirthWatch {
        final int[] start = {-1, -1};
        final long[] startTick = {-1L, -1L};
        int breeder = -1;
        /** The breeder's own steps from its behaviour's start to the birth; -1 if its behaviour was not running. */
        int steps = -1;
        long ticks = -1L;
        long birthTick = -1L;
        int babies = -1;
        /** Entity id, age and tick count of each baby counted, for the log. */
        String kidInfo = "";
        boolean done;

        static BirthWatch on(TestFixture fx, AgeableMob[] parents, Class<?> kind) {
            BirthWatch w = new BirthWatch();
            for (int j = 0; j < 2; j++) {
                AgeableMob p = parents[j];
                int jj = j;
                TickProbe.everyEntityTick(p, true, () -> {
                    if (w.done || p.isRemoved()) {
                        return true;
                    }
                    long now = fx.level().getGameTime();
                    // a behaviour inside a running GateBehavior (IDLE VillagerMakeLove) shows in its debugString
                    boolean running = p.getBrain().getRunningBehaviors().stream().anyMatch(x -> kind.isInstance(x)
                            || x instanceof GateBehavior<?> && x.debugString().contains(kind.getSimpleName()));
                    if (running && w.start[jj] < 0) {
                        w.start[jj] = p.tickCount;
                        w.startTick[jj] = now;
                    }
                    if (p.getAge() > 0) {
                        w.done = true;
                        w.breeder = jj;
                        w.birthTick = now;
                        if (running && w.start[jj] >= 0) {
                            w.steps = p.tickCount - w.start[jj];
                            w.ticks = now - w.startTick[jj];
                        }
                        AABB box = new AABB(p.blockPosition()).inflate(3).expandTowards(0.0, -8.0, 0.0);
                        List<AgeableMob> kids = fx.level().getEntitiesOfClass(AgeableMob.class, box,
                                // born in this step (not yet ticked): a stray older baby nearby is not counted
                                m -> m.isBaby() && m.getType() == p.getType() && m.tickCount == 0);
                        w.babies = kids.size();
                        w.kidInfo = kids.stream().map(m -> m.getId() + "@age " + m.getAge() + "/tick " + m.tickCount)
                                .toList().toString();
                        kids.forEach(fx::track);
                        return true;
                    }
                    if (!running) {
                        w.start[jj] = -1; // a run that ended without a birth
                    }
                    return false;
                });
            }
            return w;
        }

        @Override
        public String toString() {
            return "breeder " + breeder + ", " + steps + " own steps / " + ticks + " ticks from start to birth, babies "
                    + babies + " " + kidInfo;
        }
    }

    /** Villagers breed at 4x: one baby, 275 to 324 of the breeder's own steps after its VillagerMakeLove starts. */
    @GameTest(template = "empty", batch = "localfieldtime_brain_villager_breed_fast", timeoutTicks = 1200)
    public static void villagersBreedAtFourTimes(GameTestHelper helper) {
        villagersBreed(helper, FAST, "4x");
    }

    /** Villagers breed at 1/4x: one baby, 275 to 324 of the breeder's own steps after its VillagerMakeLove starts. */
    @GameTest(template = "empty", batch = "localfieldtime_brain_villager_breed_quarter", timeoutTicks = 3600)
    public static void villagersBreedAtQuarter(GameTestHelper helper) {
        villagersBreed(helper, QUARTER, "1/4x");
    }

    /**
     * Two fed unemployed villagers 1 block apart on an island with three free beds (one for the child), pair 0 in the
     * field and pair 1 the control. They find each other through their own IDLE behaviours; {@code Schedule.EMPTY}
     * keeps them IDLE all day, so the test does not depend on the time of day.
     */
    private static void villagersBreed(GameTestHelper helper, int rate, String name) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        fx.activate(owner, rate);
        Villager[][] v = new Villager[2][2];
        BirthWatch[] w = new BirthWatch[2];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> fx.fieldCentre(20)))
                .thenWaitUntil(fx::assertFootprintTicking)
                .thenExecute(fx.step(() -> {
                    Vec3 c = fx.fieldCentre(20);
                    BlockPos[] base = {
                        BlockPos.containing(c.x + 2, c.y + 4, c.z - 1),
                        BlockPos.containing(c.x + ServerConfig.radius() + 14, c.y + 4, c.z - 1)
                    };
                    for (int k = 0; k < 2; k++) {
                        island(fx, base[k], -1, 6, -3, 4, Blocks.STONE);
                        for (int z = -2; z <= 2; z += 2) {
                            bed(fx.level(), base[k].offset(3, 1, z));
                        }
                        for (int j = 0; j < 2; j++) {
                            Villager vil = create(fx, EntityType.VILLAGER);
                            vil.setInvulnerable(true);
                            vil.setPersistenceRequired();
                            vil.setSilent(true);
                            vil.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(0.0);
                            vil.getInventory().addItem(new ItemStack(Items.BREAD, 3));
                            vil.getBrain().setSchedule(null); // no schedule: always IDLE
                            vil.snapTo(base[k].getX() + 0.5, base[k].getY() + 1, base[k].getZ() + 0.5 + j, 0.0F,
                                    0.0F);
                            v[k][j] = fx.add(vil);
                        }
                    }
                    for (int j = 0; j < 2; j++) {
                        helper.assertTrue(fx.index().resolve(v[0][j].getX(), v[0][j].getY(), v[0][j].getZ()) != null,
                                "pair 0 inside the field");
                        helper.assertTrue(fx.index().resolve(v[1][j].getX(), v[1][j].getY(), v[1][j].getZ()) == null,
                                "pair 1 outside every field");
                    }
                    // watched from before their first step: they can find each other at once
                    for (int k = 0; k < 2; k++) {
                        helper.assertTrue(v[k][0].canBreed() && v[k][1].canBreed(), "pair " + k + " can breed");
                        w[k] = BirthWatch.on(fx, v[k], VillagerMakeLove.class);
                    }
                }))
                .thenWaitUntil(() -> fx.assertEntityTicking(v[0][0], v[0][1], v[1][0], v[1][1]))
                .thenWaitUntil(() -> helper.assertTrue(w[0].done && w[1].done, "waiting for births"))
                .thenExecute(fx.step(() -> {
                    LocalFieldTime.LOGGER.info("BRAIN-TIME villagers breed at {}: inside {}; control {}", name, w[0],
                            w[1]);
                    helper.assertValueEqual(w[0].babies, 1, "babies of the pair at " + name);
                    helper.assertValueEqual(w[1].babies, 1, "babies of the control pair");
                    helper.assertTrue(w[0].steps >= 275 && w[0].steps <= 324,
                            "own steps from VillagerMakeLove's start to birth at " + name + ": " + w[0].steps);
                    helper.assertTrue(w[1].steps >= 275 && w[1].steps <= 324,
                            "steps from VillagerMakeLove's start to birth at 1x: " + w[1].steps);
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    private static void bed(ServerLevel level, BlockPos foot) {
        level.setBlockAndUpdate(foot, Blocks.RED_BED.defaultBlockState()
                .setValue(BedBlock.FACING, Direction.EAST).setValue(BedBlock.PART, BedPart.FOOT));
        level.setBlockAndUpdate(foot.east(), Blocks.RED_BED.defaultBlockState()
                .setValue(BedBlock.FACING, Direction.EAST).setValue(BedBlock.PART, BedPart.HEAD));
    }

    /** Goats breed at 4x: one kid, 60 to 109 of the breeder's own steps after its AnimalMakeLove starts. */
    @GameTest(template = "empty", batch = "localfieldtime_brain_goat_breed_fast", timeoutTicks = 400)
    public static void goatsBreedAtFourTimes(GameTestHelper helper) {
        goatsBreed(helper, FAST, "4x");
    }

    /** Goats breed at 1/4x: one kid, 60 to 109 of the breeder's own steps after its AnimalMakeLove starts. */
    @GameTest(template = "empty", batch = "localfieldtime_brain_goat_breed_quarter", timeoutTicks = 1200)
    public static void goatsBreedAtQuarter(GameTestHelper helper) {
        goatsBreed(helper, QUARTER, "1/4x");
    }

    /**
     * Two floating goats 1.5 blocks apart, long-jump and ram cooldowns set far ahead (so IDLE, which holds
     * AnimalMakeLove, is their activity), both {@code setInLove(null)}. Pair 0 inside the field, pair 1 the control.
     */
    private static void goatsBreed(GameTestHelper helper, int rate, String name) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        fx.activate(owner, rate);
        Goat[][] g = new Goat[2][2];
        BirthWatch[] w = new BirthWatch[2];
        long[] loveTick = new long[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> fx.fieldCentre(20)))
                .thenWaitUntil(fx::assertFootprintTicking)
                .thenExecute(fx.step(() -> {
                    Vec3 c = fx.fieldCentre(20);
                    double out = ServerConfig.radius() + 6;
                    for (int k = 0; k < 2; k++) {
                        for (int j = 0; j < 2; j++) {
                            Goat goat = create(fx, EntityType.GOAT);
                            goat.getBrain().setMemory(MemoryModuleType.LONG_JUMP_COOLDOWN_TICKS, 1_000_000);
                            goat.getBrain().setMemory(MemoryModuleType.RAM_COOLDOWN_TICKS, 1_000_000);
                            goat.setInvulnerable(true);
                            g[k][j] = place(fx, goat, c.add(k == 0 ? 2 : out, 3, j * 1.5));
                        }
                    }
                }))
                .thenWaitUntil(() -> fx.assertEntityTicking(g[0][0], g[0][1], g[1][0], g[1][1]))
                .thenIdle(5) // sensors see the partner
                .thenExecute(fx.step(() -> {
                    loveTick[0] = fx.level().getGameTime();
                    for (int k = 0; k < 2; k++) {
                        g[k][0].setInLove(null);
                        g[k][1].setInLove(null);
                        w[k] = BirthWatch.on(fx, g[k], AnimalMakeLove.class);
                    }
                }))
                .thenWaitUntil(() -> helper.assertTrue(w[0].done && w[1].done, "waiting for both kids"))
                .thenExecute(fx.step(() -> {
                    LocalFieldTime.LOGGER.info("BRAIN-TIME goats breed at {}: inside {} ({} ticks from in-love); control {}", name,
                            w[0], w[0].birthTick - loveTick[0], w[1]);
                    helper.assertValueEqual(w[0].babies, 1, "kids of the pair at " + name);
                    helper.assertValueEqual(w[1].babies, 1, "kids of the control pair");
                    helper.assertTrue(w[0].steps >= 60 && w[0].steps <= 109,
                            "own steps from AnimalMakeLove's start to birth at " + name + ": " + w[0].steps);
                    helper.assertTrue(w[1].steps >= 60 && w[1].steps <= 109,
                            "steps from AnimalMakeLove's start to birth at 1x: " + w[1].steps);
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    // ---------------------------------------------------------------------------------------------------------------
    // 11. A sniffer after a field (SnifferAi.Digging and FinishedDigging)

    /** After 20 ticks in a 4x field (offset +60): a dig run to its time-out completes; an interrupted one does not. */
    @GameTest(template = "empty", batch = "localfieldtime_brain_sniffer_fast", timeoutTicks = 1500)
    public static void snifferAfterFastField(GameTestHelper helper) {
        snifferAfterField(helper, FAST, 20, "4x");
    }

    /** After 40 ticks in a 1/4x field (offset -30): the same. */
    @GameTest(template = "empty", batch = "localfieldtime_brain_sniffer_quarter", timeoutTicks = 1500)
    public static void snifferAfterQuarterField(GameTestHelper helper) {
        snifferAfterField(helper, QUARTER, 40, "1/4x");
    }

    /**
     * Sniffers A and B spend {@code ticks} in the field without AI, control C outside; then the field goes off and all
     * three dig ({@code Digging}, 160 to 180 steps, then {@code FinishedDigging}, 40). A completed dig sets
     * SNIFF_COOLDOWN and stores the explored position. B's dig is cut 150 steps in, before its earliest time-out, so
     * its stop must not count as timed out.
     */
    private static void snifferAfterField(GameTestHelper helper, int rate, int ticks, String name) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        fx.activate(owner, rate);
        Sniffer[] s = new Sniffer[3];
        long[] offsets = new long[3];
        int[] digStart = {-1, -1, -1};
        boolean[] interrupted = new boolean[1];
        boolean[] bChecked = new boolean[2]; // [0] checked, [1] result ok
        String[] bState = new String[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> fx.fieldCentre(20)))
                .thenWaitUntil(fx::assertFootprintTicking)
                .thenExecute(fx.step(() -> {
                    Vec3 c = fx.fieldCentre(20);
                    double out = ServerConfig.radius() + 8;
                    BlockPos[] base = {
                        BlockPos.containing(c.x + 2, c.y + 4, c.z - 4),
                        BlockPos.containing(c.x - 4, c.y + 4, c.z - 4),
                        BlockPos.containing(c.x + out, c.y + 4, c.z - 4)
                    };
                    for (int k = 0; k < 3; k++) {
                        island(fx, base[k], -3, 3, -3, 6, Blocks.GRASS_BLOCK);
                        Sniffer sn = create(fx, EntityType.SNIFFER);
                        sn.setInvulnerable(true);
                        sn.setNoAi(true);
                        sn.snapTo(base[k].getX() + 0.5, base[k].getY() + 1, base[k].getZ() + 0.5, 0.0F, 0.0F);
                        sn.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(0.0);
                        sn.setPersistenceRequired();
                        sn.setSilent(true);
                        s[k] = fx.add(sn);
                    }
                    for (int k = 0; k < 3; k++) {
                        boolean inside = fx.index().resolve(s[k].getX(), s[k].getY(), s[k].getZ()) != null;
                        helper.assertValueEqual(inside, k < 2, "sniffer " + k + " field membership");
                    }
                }))
                .thenWaitUntil(() -> fx.assertEntityTicking(s))
                .thenIdle(ticks)
                .thenExecute(fx.step(() -> fx.manager.deactivate(owner)))
                .thenIdle(2)
                .thenExecute(fx.step(() -> {
                    for (int k = 0; k < 3; k++) {
                        offsets[k] = OwnTime.offsetOf(s[k]);
                        Sniffer sn = s[k];
                        sn.setNoAi(false);
                        sn.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
                        sn.getBrain().setMemory(MemoryModuleType.SNIFFER_DIGGING, true);
                        // what SnifferAi.updateActivity does after this step's brain tick; switched now so an IDLE
                        // stroll cannot set a walk target first (at speed 0 it would block DIG for 500 to 700 steps)
                        sn.getBrain().setActiveActivityIfPossible(Activity.DIG);
                        int kk = k;
                        TickProbe.everyEntityTick(sn, true, () -> {
                            if (sn.isRemoved()) {
                                return true;
                            }
                            boolean digging = sn.getBrain().getRunningBehaviors().stream()
                                    .anyMatch(x -> x.getClass().getSimpleName().equals("Digging"));
                            if (digStart[kk] < 0 && digging) {
                                digStart[kk] = sn.tickCount;
                            }
                            if (kk == 1 && digStart[1] >= 0 && !interrupted[0]
                                    && sn.tickCount - digStart[1] >= 150) {
                                interrupted[0] = true;
                                sn.getBrain().eraseMemory(MemoryModuleType.SNIFFER_DIGGING); // canStillUse fails
                            } else if (kk == 1 && interrupted[0] && !bChecked[0]) {
                                bChecked[0] = true;
                                bState[0] = "cooldown " + sn.getBrain().hasMemoryValue(MemoryModuleType.SNIFF_COOLDOWN)
                                        + ", explored " + sn.getBrain()
                                                .hasMemoryValue(MemoryModuleType.SNIFFER_EXPLORED_POSITIONS)
                                        + ", digging-run " + digging;
                                bChecked[1] = !sn.getBrain().hasMemoryValue(MemoryModuleType.SNIFF_COOLDOWN)
                                        && !sn.getBrain().hasMemoryValue(MemoryModuleType.SNIFFER_EXPLORED_POSITIONS)
                                        && !digging;
                                sn.setNoAi(true); // nothing more for B
                                return true;
                            }
                            return kk != 1 && sn.getBrain().hasMemoryValue(MemoryModuleType.SNIFFER_EXPLORED_POSITIONS);
                        });
                    }
                }))
                .thenWaitUntil(() -> helper.assertTrue(bChecked[0]
                        && s[0].getBrain().hasMemoryValue(MemoryModuleType.SNIFFER_EXPLORED_POSITIONS)
                        && s[2].getBrain().hasMemoryValue(MemoryModuleType.SNIFFER_EXPLORED_POSITIONS),
                        "waiting for A and C to finish digging and B to be interrupted; dig starts " + digStart[0] + " " + digStart[1]
                        + " " + digStart[2] + ", B checked " + bChecked[0] + ", running A " + s[0].getBrain().getRunningBehaviors()
                        + " C " + s[2].getBrain().getRunningBehaviors() + ", A activity " + s[0].getBrain().getActiveNonCoreActivity()))
                .thenExecute(fx.step(() -> {
                    LocalFieldTime.LOGGER.info("BRAIN-TIME sniffer after {}: offsets A {} B {} C {}; dig starts {} {} {}; A cooldown {}"
                            + ", C cooldown {}; B after interruption: {}", name, offsets[0], offsets[1], offsets[2],
                            digStart[0], digStart[1], digStart[2],
                            s[0].getBrain().hasMemoryValue(MemoryModuleType.SNIFF_COOLDOWN),
                            s[2].getBrain().hasMemoryValue(MemoryModuleType.SNIFF_COOLDOWN), bState[0]);
                    helper.assertTrue(offsets[0] != 0L && offsets[1] != 0L, "A and B have an offset");
                    helper.assertValueEqual(offsets[2], 0L, "the control's offset");
                    helper.assertTrue(s[0].getBrain().hasMemoryValue(MemoryModuleType.SNIFF_COOLDOWN),
                            "A's completed dig set SNIFF_COOLDOWN");
                    helper.assertTrue(s[2].getBrain().hasMemoryValue(MemoryModuleType.SNIFF_COOLDOWN),
                            "C's completed dig set SNIFF_COOLDOWN");
                    helper.assertTrue(bChecked[1], "B's interrupted dig is not complete: " + bState[0]);
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    // ---------------------------------------------------------------------------------------------------------------
    // 12. A goat's long jump at 8x (LongJumpToRandomPos)

    /**
     * A goat next to a raised platform it cannot walk onto: from LongJumpToRandomPos's start to the jump is 40 own
     * steps at 8x, 5 server ticks, as for the 1x control (40 steps, 40 ticks).
     */
    @GameTest(template = "empty", batch = "localfieldtime_brain_goat_jump", timeoutTicks = 400)
    public static void goatLongJumpsAtEightTimes(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        fx.activate(owner, EIGHT);
        Goat[] g = new Goat[2];
        int[] start = {-1, -1};
        int[] jump = {-1, -1};
        long[] startTick = {-1L, -1L};
        long[] jumpTick = {-1L, -1L};
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> fx.fieldCentre(20)))
                .thenWaitUntil(fx::assertFootprintTicking)
                .thenExecute(fx.step(() -> {
                    Vec3 c = fx.fieldCentre(20);
                    BlockPos[] base = {
                        BlockPos.containing(c.x + 1, c.y + 4, c.z),
                        BlockPos.containing(c.x + ServerConfig.radius() + 8, c.y + 4, c.z)
                    };
                    for (int k = 0; k < 2; k++) {
                        island(fx, base[k], -3, 6, -3, 3, Blocks.STONE);
                        for (int x = 3; x <= 5; x++) {
                            for (int z = -1; z <= 1; z++) {
                                for (int y = 1; y <= 2; y++) {
                                    fx.level().setBlockAndUpdate(base[k].offset(x, y, z), Blocks.STONE.defaultBlockState());
                                }
                            }
                        }
                        Goat goat = create(fx, EntityType.GOAT);
                        goat.getBrain().setMemory(MemoryModuleType.LONG_JUMP_COOLDOWN_TICKS, 1_000_000);
                        goat.getBrain().setMemory(MemoryModuleType.RAM_COOLDOWN_TICKS, 1_000_000);
                        goat.setInvulnerable(true);
                        goat.setPersistenceRequired();
                        goat.setSilent(true);
                        goat.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(0.0);
                        goat.snapTo(base[k].getX() + 0.5, base[k].getY() + 1, base[k].getZ() + 0.5, 0.0F, 0.0F);
                        g[k] = fx.add(goat);
                    }
                    helper.assertTrue(fx.index().resolve(g[0].getX(), g[0].getY(), g[0].getZ()) != null, "goat 0 inside");
                    helper.assertTrue(fx.index().resolve(g[1].getX(), g[1].getY(), g[1].getZ()) == null, "goat 1 outside");
                }))
                .thenWaitUntil(() -> fx.assertEntityTicking(g))
                .thenIdle(10) // settle on the floor
                .thenExecute(fx.step(() -> {
                    for (int k = 0; k < 2; k++) {
                        Goat goat = g[k];
                        goat.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
                        goat.getBrain().eraseMemory(MemoryModuleType.LONG_JUMP_COOLDOWN_TICKS);
                        int kk = k;
                        TickProbe.everyEntityTick(goat, true, () -> {
                            if (goat.isRemoved()) {
                                return true;
                            }
                            if (start[kk] < 0 && goat.getBrain().getRunningBehaviors().stream()
                                    .anyMatch(x -> x instanceof LongJumpToRandomPos)) {
                                start[kk] = goat.tickCount;
                                startTick[kk] = fx.level().getGameTime();
                            }
                            if (start[kk] >= 0 && goat.getBrain().hasMemoryValue(MemoryModuleType.LONG_JUMP_MID_JUMP)) {
                                jump[kk] = goat.tickCount;
                                jumpTick[kk] = fx.level().getGameTime();
                                return true;
                            }
                            return false;
                        });
                    }
                }))
                .thenWaitUntil(() -> helper.assertTrue(jump[0] >= 0 && jump[1] >= 0, "waiting for both jumps"))
                .thenExecute(fx.step(() -> {
                    LocalFieldTime.LOGGER.info("BRAIN-TIME goat long jump: 8x {} own steps / {} ticks from start to jump, control {} "
                            + "steps / {} ticks", jump[0] - start[0], jumpTick[0] - startTick[0], jump[1] - start[1],
                            jumpTick[1] - startTick[1]);
                    helper.assertValueEqual(jump[1] - start[1], 40, "1x: steps from start to jump");
                    helper.assertValueEqual(jump[0] - start[0], 40, "8x: own steps from start to jump");
                    helper.assertValueEqual(jumpTick[0] - startTick[0], 5L, "8x: ticks from start to jump");
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    // ---------------------------------------------------------------------------------------------------------------
    // 13. The gossip time stamp stays on world time (TradeWithVillager -> Villager.gossip)

    /**
     * Pair 0 has offsets +1200 and 0, control pair 1 has 0 and 0; the test drives each villager's
     * {@code TradeWithVillager} with the world time, as the brain does. Stamps start at world time - 1200, so the first
     * transfer is accepted at once; each pair accepts one in 100 ticks, stamped with world time. Boundary: stamps set
     * to T - 1199 just before tick T reject at T and accept exactly one at T + 1.
     */
    @GameTest(template = "empty", batch = "localfieldtime_brain_gossip", timeoutTicks = 400)
    public static void gossipStampStaysOnWorldTime(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        fx.player(true); // no field is activated
        Villager[][] v = new Villager[2][2];
        TradeWithVillager[][] t = new TradeWithVillager[2][2];
        int[] accepted = new int[2];
        long[][] stamp = {{-1L, -1L, -1L}, {-1L, -1L, -1L}}; // [pair] A's stamp, B's stamp, world time then
        boolean[] stampsOk = {true, true};
        boolean[] armed = new boolean[1]; // the boundary phase has begun
        long[] boundaryTick = {-1L, -1L}; // [pair] T, the tick the stamps were set to T - 1199
        int[] atBoundary = new int[2]; // [pair] transfers accepted at T
        int[] afterBoundary = new int[2]; // [pair] transfers accepted at T + 1
        long[][] runStart = {{-1L, -1L}, {-1L, -1L}}; // [pair][villager] world time of the run's tryStart
        int[] ticks = new int[1];
        int[] starts = new int[2]; // runs started by A and B of pair 0
        java.lang.reflect.Field last = Reflect.field(Villager.class, "lastGossipTime");
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> fx.forceChunksAround(helper.absoluteVec(new Vec3(1.5, 2.0, 1.5)), 16)))
                .thenWaitUntil(fx::assertFootprintTicking)
                .thenExecute(fx.step(() -> {
                    Vec3 c = helper.absoluteVec(new Vec3(1.5, 2.0, 1.5)); // no field, so no field centre
                    fx.forceChunksAround(c, 16);
                    for (int k = 0; k < 2; k++) {
                        for (int j = 0; j < 2; j++) {
                            v[k][j] = villager(fx, c.add(4 * k, 0, j));
                            v[k][j].setNoAi(true);
                        }
                    }
                    ((OwnTime) v[0][0]).localfieldtime$setTimeOffset(1200L);
                    for (int k = 0; k < 2; k++) {
                        for (int j = 0; j < 2; j++) {
                            Villager self = v[k][j];
                            Villager other = v[k][1 - j];
                            self.getBrain().setMemory(MemoryModuleType.INTERACTION_TARGET, other);
                            self.getBrain().setMemory(MemoryModuleType.NEAREST_VISIBLE_LIVING_ENTITIES,
                                    new NearestVisibleLivingEntities(fx.level(), self, List.<LivingEntity>of(other)));
                            t[k][j] = new TradeWithVillager();
                            // A new villager's stamp is 0: before world tick 1200 every attempt would be rejected.
                            try {
                                last.setLong(self, fx.level().getGameTime() - 1200L);
                            } catch (IllegalAccessException e) {
                                throw new IllegalStateException(e);
                            }
                        }
                    }
                }))
                .thenWaitUntil(() -> fx.assertEntityTicking(v[0][0], v[0][1], v[1][0], v[1][1]))
                .thenExecute(fx.step(() -> TickProbe.everyLevelTick(fx.level(), true, () -> {
                    ServerLevel level = fx.level();
                    long now = level.getGameTime();
                    try {
                        for (int k = 0; k < 2; k++) {
                            // Boundary: both runs going, and both still ticking (not timed out) at T and T + 1.
                            if (armed[0] && boundaryTick[k] < 0
                                    && t[k][0].getStatus() == Behavior.Status.RUNNING
                                    && t[k][1].getStatus() == Behavior.Status.RUNNING
                                    && now - runStart[k][0] <= 50 && now - runStart[k][1] <= 50) {
                                last.setLong(v[k][0], now - 1199L);
                                last.setLong(v[k][1], now - 1199L);
                                boundaryTick[k] = now;
                            }
                            for (int j = 0; j < 2; j++) {
                                Villager self = v[k][j];
                                if (self.isRemoved()) {
                                    return true;
                                }
                                // stop erases INTERACTION_TARGET after the 60-step run; the brain's InteractWith would
                                // set it again, so the test does that here
                                if (!self.getBrain().hasMemoryValue(MemoryModuleType.INTERACTION_TARGET)) {
                                    self.getBrain().setMemory(MemoryModuleType.INTERACTION_TARGET, v[k][1 - j]);
                                }
                                long a0 = last.getLong(v[k][0]);
                                long b0 = last.getLong(v[k][1]);
                                if (t[k][j].getStatus() == Behavior.Status.STOPPED) {
                                    if (t[k][j].tryStart(level, self, now)) {
                                        runStart[k][j] = now;
                                        if (k == 0) {
                                            starts[j]++;
                                        }
                                    }
                                } else {
                                    t[k][j].tickOrStop(level, self, now);
                                }
                                long a1 = last.getLong(v[k][0]);
                                long b1 = last.getLong(v[k][1]);
                                if (a1 != a0 || b1 != b0) {
                                    accepted[k]++;
                                    if (boundaryTick[k] >= 0 && now == boundaryTick[k]) {
                                        atBoundary[k]++;
                                    } else if (boundaryTick[k] >= 0 && now == boundaryTick[k] + 1) {
                                        afterBoundary[k]++;
                                    }
                                    stamp[k][0] = a1;
                                    stamp[k][1] = b1;
                                    stamp[k][2] = now;
                                    stampsOk[k] &= a1 == now && b1 == now;
                                }
                            }
                        }
                    } catch (IllegalAccessException e) {
                        throw new IllegalStateException(e);
                    }
                    ticks[0]++;
                    return ticks[0] >= 100 && boundaryTick[0] >= 0 && boundaryTick[1] >= 0
                            && now > boundaryTick[0] && now > boundaryTick[1];
                })))
                .thenWaitUntil(() -> helper.assertTrue(ticks[0] >= 100, "waiting for 100 ticks of trading"))
                .thenExecute(fx.step(() -> {
                    LocalFieldTime.LOGGER.info("BRAIN-TIME gossip over {} ticks: accepted {} (runs started A {} B {}; offsets {} and {}; stamps A {} B {} at "
                            + "world {}), control accepted {} (stamps {} {} at world {})", ticks[0], accepted[0], starts[0], starts[1],
                            OwnTime.offsetOf(v[0][0]), OwnTime.offsetOf(v[0][1]), stamp[0][0], stamp[0][1], stamp[0][2],
                            accepted[1], stamp[1][0], stamp[1][1], stamp[1][2]);
                    helper.assertValueEqual(OwnTime.offsetOf(v[0][0]), 1200L, "A's offset");
                    helper.assertValueEqual(accepted[0], 1, "accepted gossip transfers, offsets 1200 and 0");
                    helper.assertValueEqual(accepted[1], 1, "accepted gossip transfers, control 0 and 0");
                    helper.assertTrue(stampsOk[0] && stampsOk[1], "both stamps equal the world time of the transfer");
                    armed[0] = true;
                }))
                .thenWaitUntil(() -> helper.assertTrue(boundaryTick[0] >= 0 && boundaryTick[1] >= 0
                        && fx.level().getGameTime() > boundaryTick[0] + 2
                        && fx.level().getGameTime() > boundaryTick[1] + 2, "waiting for the boundary ticks"))
                .thenExecute(fx.step(() -> {
                    LocalFieldTime.LOGGER.info("BRAIN-TIME gossip boundary: stamps set to T - 1199 at T = {} and {}; accepted at T {} "
                            + "and {}, at T + 1 {} and {} (stamps {} {} at world {}; control {} {} at world {})",
                            boundaryTick[0], boundaryTick[1], atBoundary[0], atBoundary[1], afterBoundary[0],
                            afterBoundary[1], stamp[0][0], stamp[0][1], stamp[0][2], stamp[1][0], stamp[1][1],
                            stamp[1][2]);
                    helper.assertValueEqual(atBoundary[0], 0, "accepted at T (last + 1199), offsets 1200 and 0");
                    helper.assertValueEqual(atBoundary[1], 0, "accepted at T (last + 1199), control");
                    helper.assertValueEqual(afterBoundary[0], 1, "accepted at T + 1 (last + 1200), offsets 1200 and 0");
                    helper.assertValueEqual(afterBoundary[1], 1, "accepted at T + 1 (last + 1200), control");
                    helper.assertValueEqual(accepted[0], 2, "accepted in all, offsets 1200 and 0");
                    helper.assertValueEqual(accepted[1], 2, "accepted in all, control");
                    helper.assertTrue(stampsOk[0] && stampsOk[1], "stamps equal the world time of each transfer");
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }


    // ---------------------------------------------------------------------------------------------------------------
    // Helpers

    /** Floats in place: no gravity, movement speed 0, persistent, silent. */
    private static <M extends Mob> M place(TestFixture fx, M mob, Vec3 at) {
        mob.snapTo(at.x, at.y, at.z, 0.0F, 0.0F);
        mob.setNoGravity(true);
        mob.setPersistenceRequired();
        mob.setSilent(true);
        mob.setDeltaMovement(Vec3.ZERO);
        if (mob.getAttribute(Attributes.MOVEMENT_SPEED) != null) {
            mob.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(0.0);
        }
        return fx.add(mob);
    }

    private static <M extends Mob> M create(TestFixture fx, EntityType<M> type) {
        M mob = type.create(fx.level(), EntitySpawnReason.COMMAND);
        if (mob == null) {
            fx.helper.fail("could not create " + type);
            throw new IllegalStateException(); // unreachable: fail throws
        }
        return mob;
    }

    private static Villager villager(TestFixture fx, Vec3 at) {
        Villager v = create(fx, EntityType.VILLAGER);
        v.setInvulnerable(true);
        return place(fx, v, at);
    }

    private static Warden warden(TestFixture fx, Vec3 at) {
        return place(fx, create(fx, EntityType.WARDEN), at);
    }

    private static IronGolem golem(TestFixture fx, Vec3 at) {
        IronGolem g = create(fx, EntityType.IRON_GOLEM);
        g.setNoAi(true);
        return place(fx, g, at);
    }

    private static Zombie zombie(TestFixture fx, Vec3 at) {
        Zombie z = create(fx, EntityType.ZOMBIE);
        z.setInvulnerable(true);
        z.goalSelector.removeAllGoals(goal -> true);
        z.targetSelector.removeAllGoals(goal -> true);
        return place(fx, z, at);
    }

    private static Pig pig(TestFixture fx, Vec3 at) {
        Pig p = create(fx, EntityType.PIG);
        p.setNoAi(true);
        p.setInvulnerable(true);
        return place(fx, p, at);
    }
}
