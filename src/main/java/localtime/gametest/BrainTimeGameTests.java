package localtime.gametest;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import java.util.ArrayList;
import java.util.List;
import localtime.LocalTime;
import localtime.config.ServerConfig;
import localtime.field.ActivationResult;
import localtime.field.Field;
import localtime.field.FieldIndex;
import localtime.step.OwnTime;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Unit;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.behavior.warden.SonicBoom;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.monster.warden.Warden;
import net.minecraft.world.entity.monster.warden.WardenAi;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.schedule.Activity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * GameTests for unit W4d: mob AI on the entity's own time ({@link OwnTime}, rules E1 to E4).
 *
 * <p>Each test has a mob inside a field and an equal control outside every field (1x). Counts are taken at the end of
 * level ticks ({@link TickProbe#everyLevelTick}) or after each step of a mob ({@link TickProbe#everyEntityTick}, post).
 * Mobs float (no gravity) with movement speed 0, so they keep their places; each test has its own batch.
 */
@GameTestHolder(LocalTime.MODID)
@PrefixGameTestTemplate(false)
public final class BrainTimeGameTests {
    private static final int QUARTER = 1; // 1/4x
    private static final int FAST = 16; // 4x
    /** The counting behaviour's fixed duration (as vanilla's default). */
    private static final int DURATION = 60;
    /** Tick calls of one run of a {@code Behavior} with a fixed duration d: the start step and d more. */
    private static final int TICKS_PER_RUN = DURATION + 1;

    private BrainTimeGameTests() {
    }

    // ---------------------------------------------------------------------------------------------------------------
    // 1. Own time counts steps

    /** E1, E2: at 4x own time advances 80 in 20 ticks; outside 20; after the field is off the offset stays, +1 a tick. */
    @GameTest(template = "empty", batch = "localtime_brain_owntime_fast", timeoutTicks = 400)
    public static void ownTimeCountsStepsAtFourTimes(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        helper.assertValueEqual(fx.manager.activate(owner, FAST), ActivationResult.ACTIVATED, "activation");
        Villager[] v = new Villager[2];
        long[][] own = new long[2][2];
        int[][] steps = new int[2][2];
        long[] offsetAtOff = new long[1];
        long[][] after = new long[2][1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> {
                    Vec3 c = centre(fx);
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
                    LocalTime.LOGGER.info("W4d own time 4x: offset kept {} after the field was switched off",
                            offsetAtOff[0]);
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    /** E1, E2: at 1/4x own time advances 10 in 40 ticks; outside 40. */
    @GameTest(template = "empty", batch = "localtime_brain_owntime_quarter", timeoutTicks = 400)
    public static void ownTimeCountsStepsAtQuarter(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        helper.assertValueEqual(fx.manager.activate(owner, QUARTER), ActivationResult.ACTIVATED, "activation");
        Villager[] v = new Villager[2];
        long[][] own = new long[2][2];
        int[][] steps = new int[2][2];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> {
                    Vec3 c = centre(fx);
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

    /** E4: a duration-60 behaviour gets 61 tick calls per run at 4x, as at 1x. */
    @GameTest(template = "empty", batch = "localtime_brain_duration_fast", timeoutTicks = 400)
    public static void behaviourDurationCountsStepsAtFourTimes(GameTestHelper helper) {
        behaviourDuration(helper, FAST, "4x");
    }

    /** E4: a duration-60 behaviour gets 61 tick calls per run at 1/4x, as at 1x. */
    @GameTest(template = "empty", batch = "localtime_brain_duration_quarter", timeoutTicks = 600)
    public static void behaviourDurationCountsStepsAtQuarter(GameTestHelper helper) {
        behaviourDuration(helper, QUARTER, "1/4x");
    }

    private static void behaviourDuration(GameTestHelper helper, int rate, String name) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        helper.assertValueEqual(fx.manager.activate(owner, rate), ActivationResult.ACTIVATED, "activation");
        Villager[] v = new Villager[2];
        CountingBehavior[] b = new CountingBehavior[2];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> {
                    Vec3 c = centre(fx);
                    v[0] = villager(fx, c.add(2, 3, 0));
                    v[1] = villager(fx, c.add(ServerConfig.radius() + 6, 3, 0));
                }))
                .thenWaitUntil(() -> fx.assertEntityTicking(v))
                .thenExecute(fx.step(() -> {
                    for (int k = 0; k < 2; k++) {
                        b[k] = new CountingBehavior();
                        v[k].getBrain().addActivity(Activity.CORE, 99, ImmutableList.of(b[k]));
                    }
                }))
                .thenWaitUntil(() -> helper.assertTrue(b[0].runs.size() >= 1 && b[1].runs.size() >= 1,
                        "waiting for one complete run each"))
                .thenExecute(fx.step(() -> {
                    LocalTime.LOGGER.info("W4d behaviour duration at {}: inside runs {} (steps {}), control runs {} "
                            + "(steps {})", name, b[0].runs, b[0].runSteps, b[1].runs, b[1].runSteps);
                    helper.assertValueEqual(b[1].runs.get(0), TICKS_PER_RUN, "tick calls per run at 1x (control)");
                    helper.assertValueEqual(b[0].runs.get(0), TICKS_PER_RUN, "tick calls per run at " + name);
                    helper.assertValueEqual(b[0].runSteps.get(0), b[1].runSteps.get(0),
                            "steps from start to stop, " + name + " against 1x");
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    /** A test behaviour with a fixed duration that counts its calls; runs while it is not timed out. */
    static final class CountingBehavior extends Behavior<LivingEntity> {
        int starts;
        int stops;
        int ticks;
        private int current;
        private int startStep;
        /** Tick calls of each completed run, in order. */
        final List<Integer> runs = new ArrayList<>();
        /** Owner steps from each completed run's start to its stop. */
        final List<Integer> runSteps = new ArrayList<>();

        CountingBehavior() {
            super(ImmutableMap.of(), DURATION);
        }

        @Override
        protected boolean canStillUse(ServerLevel level, LivingEntity entity, long gameTime) {
            return true;
        }

        @Override
        protected void start(ServerLevel level, LivingEntity entity, long gameTime) {
            starts++;
            current = 0;
            startStep = entity.tickCount;
        }

        @Override
        protected void tick(ServerLevel level, LivingEntity owner, long gameTime) {
            ticks++;
            current++;
        }

        @Override
        protected void stop(ServerLevel level, LivingEntity entity, long gameTime) {
            stops++;
            runs.add(current);
            runSteps.add(entity.tickCount - startStep);
        }
    }

    // ---------------------------------------------------------------------------------------------------------------
    // 3. The warden's sonic boom

    /** E4: exactly one sonic boom per SonicBoom run at 4x, as at 1x. */
    @GameTest(template = "empty", batch = "localtime_brain_warden_fast", timeoutTicks = 400)
    public static void wardenBoomsOncePerRunAtFourTimes(GameTestHelper helper) {
        wardenBooms(helper, FAST, "4x");
    }

    /** E4: exactly one sonic boom per SonicBoom run at 1/4x, as at 1x. */
    @GameTest(template = "empty", batch = "localtime_brain_warden_quarter", timeoutTicks = 600)
    public static void wardenBoomsOncePerRunAtQuarter(GameTestHelper helper) {
        wardenBooms(helper, QUARTER, "1/4x");
    }

    private static void wardenBooms(GameTestHelper helper, int rate, String name) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        helper.assertValueEqual(fx.manager.activate(owner, rate), ActivationResult.ACTIVATED, "activation");
        Warden[] w = new Warden[2];
        IronGolem[] g = new IronGolem[2];
        BoomLog[] log = new BoomLog[2];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> {
                    Vec3 c = centre(fx);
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
                    LocalTime.LOGGER.info("W4d warden at {}: inside booms per run {} (run steps {}), control {} ({})",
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
        WardenAi.updateActivity(warden);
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

    /** E4: at 4x the goal re-checks canUse after 20 own steps, 5 server ticks; at 1x after 20 steps, 20 ticks. */
    @GameTest(template = "empty", batch = "localtime_brain_melee_fast", timeoutTicks = 400)
    public static void meleeGateCountsOwnSteps(GameTestHelper helper) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        helper.assertValueEqual(fx.manager.activate(owner, FAST), ActivationResult.ACTIVATED, "activation");
        Zombie[] z = new Zombie[2];
        Pig[] p = new Pig[2];
        GateProbe[] probe = new GateProbe[2];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> {
                    Vec3 c = centre(fx);
                    double out = ServerConfig.radius() + 6;
                    z[0] = zombie(fx, c.add(2, 3, 0));
                    p[0] = pig(fx, c.add(3, 3, 0));
                    z[1] = zombie(fx, c.add(out, 3, 0));
                    p[1] = pig(fx, c.add(out + 1, 3, 0));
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
                    LocalTime.LOGGER.info("W4d melee gate: inside {} steps / {} ticks, control {} steps / {} ticks",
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

    /** E3: a non-zero offset is saved under one key and read back; offset 0 writes no key. */
    @GameTest(template = "empty", batch = "localtime_brain_save", timeoutTicks = 100)
    public static void offsetIsSavedAndLoaded(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        long[] values = {1234L, -987L};
        for (long value : values) {
            Pig a = EntityType.PIG.create(level);
            Pig b = EntityType.PIG.create(level);
            helper.assertTrue(a != null && b != null, "pigs created");
            ((OwnTime) a).localtime$setTimeOffset(value);
            CompoundTag tag = a.saveWithoutId(new CompoundTag());
            helper.assertTrue(tag.contains(OwnTime.NBT_KEY), "key written for offset " + value);
            helper.assertValueEqual(tag.getLong(OwnTime.NBT_KEY), value, "saved offset");
            b.load(tag);
            helper.assertValueEqual(OwnTime.offsetOf(b), value, "loaded offset");
            a.discard();
            b.discard();
        }
        Pig zero = EntityType.PIG.create(level);
        Pig loaded = EntityType.PIG.create(level);
        helper.assertTrue(zero != null && loaded != null, "pigs created");
        CompoundTag tag = zero.saveWithoutId(new CompoundTag());
        helper.assertFalse(tag.contains(OwnTime.NBT_KEY), "offset 0 writes no key");
        ((OwnTime) loaded).localtime$setTimeOffset(55L);
        loaded.load(tag);
        helper.assertValueEqual(OwnTime.offsetOf(loaded), 0L, "a tag without the key loads as offset 0");
        // A villager's own save path (its readAdditionalSaveData also rebuilds the brain).
        Villager v = EntityType.VILLAGER.create(level);
        Villager v2 = EntityType.VILLAGER.create(level);
        helper.assertTrue(v != null && v2 != null, "villagers created");
        ((OwnTime) v).localtime$setTimeOffset(42L);
        v2.load(v.saveWithoutId(new CompoundTag()));
        helper.assertValueEqual(OwnTime.offsetOf(v2), 42L, "villager offset after save and load");
        zero.discard();
        loaded.discard();
        v.discard();
        v2.discard();
        helper.succeed();
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Helpers

    /** The single field's centre (the owner's feet); forces the chunks around it. */
    private static Vec3 centre(TestFixture fx) {
        FieldIndex index = fx.index();
        fx.helper.assertValueEqual(index.size(), 1, "fields in the index");
        Field f = index.fields().get(0);
        Vec3 c = new Vec3(f.x(), f.y(), f.z());
        fx.forceChunksAround(c, ServerConfig.radius() + 20);
        return c;
    }

    /** Floats in place: no gravity, movement speed 0, persistent, silent. */
    private static <M extends Mob> M place(TestFixture fx, M mob, Vec3 at) {
        mob.moveTo(at.x, at.y, at.z, 0.0F, 0.0F);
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
        M mob = type.create(fx.level());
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
