package localfieldtime.gametest;

import com.mojang.serialization.MapCodec;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import localfieldtime.LocalFieldTime;
import localfieldtime.config.ServerConfig;
import localfieldtime.gametest.support.GameTest;
import localfieldtime.gametest.support.GameTestHolder;
import localfieldtime.gametest.support.PrefixGameTestTemplate;
import localfieldtime.gametest.support.Reflect;
import localfieldtime.rate.StepClock;
import localfieldtime.step.player.PlayerStepper;
import localfieldtime.step.player.StepPlayer;
import localfieldtime.step.world.TickQueueView;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.CriteriaTriggers;
import net.minecraft.advancements.CriterionTrigger;
import net.minecraft.advancements.criterion.ContextAwarePredicate;
import net.minecraft.advancements.criterion.PlayerTrigger;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.clock.WorldClock;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.pig.Pig;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.food.FoodData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BlocksAttacks;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/**
 * Covers a player's server-side simulation on the local clock. Rig: a survival subject in a field and a control 48
 * blocks away, compared after equal local steps through {@link PlayerProbe.Trace}; a third-player owner stands 4 blocks
 * from the subject, undriven. The server never ticks a mock player's connection, so {@link ConnectionDriver} runs it
 * once per server tick, as for a real connection; the level path is the server's own. Each test has its own batch.
 */
@GameTestHolder(LocalFieldTime.MODID)
@PrefixGameTestTemplate(false)
public final class PlayerStepGameTests {
    private static final int QUARTER = 1; // 1/4x
    private static final int HALF = 2; // 1/2x
    private static final int DOUBLE = 8; // 2x
    private static final int FAST = 16; // 4x
    private static final int EIGHT = 32; // 8x
    /** Ticks the players are left alone after they are created, before a comparison starts. */
    private static final int SETTLE_WAIT = 70;

    private PlayerStepGameTests() {
    }

    // ------------------------------------------------------------------------------------------------------------
    // 1. Step count per server tick

    @GameTest(template = "empty", batch = "localfieldtime_player_steps_quarter", timeoutTicks = 400)
    public static void stepCountAtQuarterRate(GameTestHelper helper) {
        stepCount(helper, QUARTER);
    }

    @GameTest(template = "empty", batch = "localfieldtime_player_steps_half", timeoutTicks = 400)
    public static void stepCountAtHalfRate(GameTestHelper helper) {
        stepCount(helper, HALF);
    }

    @GameTest(template = "empty", batch = "localfieldtime_player_steps_double", timeoutTicks = 400)
    public static void stepCountAtDoubleRate(GameTestHelper helper) {
        stepCount(helper, DOUBLE);
    }

    @GameTest(template = "empty", batch = "localfieldtime_player_steps_fast", timeoutTicks = 400)
    public static void stepCountAtFourTimes(GameTestHelper helper) {
        stepCount(helper, FAST);
    }

    @GameTest(template = "empty", batch = "localfieldtime_player_steps_eight", timeoutTicks = 400)
    public static void stepCountAtEightTimes(GameTestHelper helper) {
        stepCount(helper, EIGHT);
    }

    /**
     * Over the first 16 ticks of a field (the owner starts from phase 0), the number of {@code Player.tick} runs per
     * server tick is exactly the quarter-step clock's sequence (at 1/4x: 0, 0, 0, 1 four times), equals
     * {@link PlayerStepper#stepsThisTick}, and totals 4, 8, 32, 64 or 128; the control takes 1 per tick.
     */
    private static void stepCount(GameTestHelper helper, int rate) {
        Rig rig = new Rig(helper);
        ServerPlayer subject = rig.player("lt-subject", true, rig.subjectFeet(), Layout.FLOOR);
        ServerPlayer control = rig.player("lt-control", false, rig.controlFeet(), Layout.FLOOR);
        int ticks = 16;
        PerTick[] rec = new PerTick[1];
        int[] tickCount = new int[1];
        helper.startSequence()
                .thenWaitUntil(() -> rig.assertReady(subject, control))
                .thenIdle(2)
                .thenExecute(rig.fx.step(() -> {
                    rig.fx.activate(subject, rate);
                    rec[0] = PerTick.start(rig, ticks, subject, control);
                    tickCount[0] = subject.tickCount;
                }))
                .thenWaitUntil(() -> PerTick.assertDone(helper, rec[0]))
                .thenExecute(rig.fx.step(() -> {
                    rig.assertNoErrors();
                    List<Integer> expected = expectedSteps(0, rate, ticks);
                    helper.assertValueEqual(rec[0].steps(0), expected,
                            "Player.tick runs per server tick inside a field of " + rate + " quarters");
                    helper.assertValueEqual(rec[0].api(0), expected, "PlayerStepper.stepsThisTick");
                    helper.assertValueEqual(sum(rec[0].steps(0)), ticks * rate / 4, "total steps in " + ticks + " ticks");
                    helper.assertValueEqual(subject.tickCount - tickCount[0], ticks * rate / 4,
                            "the subject's tickCount advances once per local step");
                    helper.assertValueEqual(rec[0].steps(1), repeat(1, ticks), "control steps per tick");
                    helper.assertValueEqual(rec[0].api(1), repeat(1, ticks), "control stepsThisTick");
                }))
                .thenExecute(rig.fx::cleanup)
                .thenSucceed();
    }

    // ------------------------------------------------------------------------------------------------------------
    // 2. Air and drowning

    @GameTest(template = "empty", batch = "localfieldtime_player_drown_fast", timeoutTicks = 600)
    public static void drowningMatchesAfterEqualLocalStepsAtFourTimes(GameTestHelper helper) {
        drowning(helper, FAST, false);
    }

    @GameTest(template = "empty", batch = "localfieldtime_player_drown_quarter", timeoutTicks = 900)
    public static void drowningMatchesAfterEqualLocalStepsAtQuarterRate(GameTestHelper helper) {
        drowning(helper, QUARTER, false);
    }

    @GameTest(template = "empty", batch = "localfieldtime_player_respiration_fast", timeoutTicks = 600)
    public static void respirationMatchesAfterEqualLocalStepsAtFourTimes(GameTestHelper helper) {
        drowning(helper, FAST, true);
    }

    @GameTest(template = "empty", batch = "localfieldtime_player_respiration_quarter", timeoutTicks = 1000)
    public static void respirationMatchesAfterEqualLocalStepsAtQuarterRate(GameTestHelper helper) {
        drowning(helper, QUARTER, true);
    }

    /**
     * Submerged players: air, drowning damage, health and death. Without Respiration (air 10, health 5, food 17):
     * drowning every 20 steps kills on the third hit within 90 steps. With Respiration III air is lost with probability
     * 1/4 per step from the player's own random, reseeded identically for both: air -10, health 20, 100 steps.
     */
    private static void drowning(GameTestHelper helper, int rate, boolean respiration) {
        int steps = respiration ? 100 : 90;
        Consumer<ServerPlayer> setup = p -> {
            p.getFoodData().setFoodLevel(17);
            p.getFoodData().setSaturation(0.0F);
            Reflect.setFloat(p.getFoodData(), FoodData.class, "exhaustionLevel", 0.0F);
            p.setHealth(respiration ? 20.0F : 5.0F);
            p.setAirSupply(respiration ? -10 : 10);
            p.getRandom().setSeed(20261213L);
        };
        Consumer<ServerPlayer> prepare = respiration ? p -> {
            ItemStack helmet = new ItemStack(Items.LEATHER_HELMET);
            helmet.enchant(p.level().registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
                    .getOrThrow(Enchantments.RESPIRATION), 3);
            p.setItemSlot(EquipmentSlot.HEAD, helmet);
        } : null;
        Function<ServerPlayer, String> sampler = p -> "air=" + p.getAirSupply() + " hp=" + p.getHealth()
                + " inv=" + p.invulnerableTime + (p.isDeadOrDying() ? " dead" : "");
        compare(helper, rate, Layout.TANK, steps, prepare, setup, sampler, null, control -> {
            List<String> s = control.samples;
            helper.assertTrue(firstIndexContaining(s, "inv=20") >= 0, "control: no drowning damage in the window");
            if (respiration) {
                helper.assertTrue(control.player.getAttributeValue(Attributes.OXYGEN_BONUS) > 0.0,
                        "control: Respiration did not apply");
            } else {
                helper.assertTrue(firstIndexContaining(s, "dead") >= 0, "control: did not drown in the window");
            }
        });
    }

    // ------------------------------------------------------------------------------------------------------------
    // 3. Hurt immunity

    @GameTest(template = "empty", batch = "localfieldtime_player_immunity_fast", timeoutTicks = 600)
    public static void hurtImmunityRunsOnLocalTimeAtFourTimes(GameTestHelper helper) {
        hurtImmunity(helper, FAST);
    }

    @GameTest(template = "empty", batch = "localfieldtime_player_immunity_quarter", timeoutTicks = 900)
    public static void hurtImmunityRunsOnLocalTimeAtQuarterRate(GameTestHelper helper) {
        hurtImmunity(helper, QUARTER);
    }

    /**
     * Two fresh players, one created inside a field, try to take 1 damage at the start of every local step. Each hit
     * must land or be refused at the same local step for both; the hurt immunity timer has the same value after every
     * step. The fixture marks its players' clients as loaded, so no hit is refused for a client still loading.
     */
    private static void hurtImmunity(GameTestHelper helper, int rate) {
        Rig rig = new Rig(helper);
        ServerPlayer owner = rig.player("lt-owner", true, rig.ownerFeet(), Layout.FLOOR);
        int steps = 100;
        ServerPlayer[] pair = new ServerPlayer[2];
        PlayerProbe.Trace[] traces = new PlayerProbe.Trace[2];
        boolean[][] landed = new boolean[2][steps];
        helper.startSequence()
                .thenWaitUntil(() -> {
                    rig.assertReady(owner);
                    rig.fx.assertPositionsTicking(Vec3.atBottomCenterOf(rig.subjectFeet()),
                            Vec3.atBottomCenterOf(rig.controlFeet()));
                })
                .thenExecute(rig.fx.step(() -> rig.fx.activate(owner, rate)))
                .thenIdle(2)
                .thenExecute(rig.fx.step(() -> {
                    pair[0] = rig.player("lt-subject", false, rig.subjectFeet(), Layout.FLOOR);
                    pair[1] = rig.player("lt-control", false, rig.controlFeet(), Layout.FLOOR);
                    for (int i = 0; i < 2; i++) {
                        int k = i;
                        traces[i] = PlayerProbe.trace(pair[i], steps,
                                p -> "hp=" + p.getHealth() + " inv=" + p.invulnerableTime + " hit=" + p.hurtTime,
                                (p, step) -> landed[k][step] =
                                        p.hurtServer(p.level(), p.damageSources().generic(), 1.0F));
                    }
                }))
                .thenWaitUntil(() -> rig.assertTracesDone(traces))
                .thenExecute(rig.fx.step(() -> {
                    rig.assertNoErrors();
                    List<Integer> hits = new ArrayList<>();
                    List<Integer> hitsSubject = new ArrayList<>();
                    for (int s = 0; s < steps; s++) {
                        if (landed[1][s]) {
                            hits.add(s);
                        }
                        if (landed[0][s]) {
                            hitsSubject.add(s);
                        }
                    }
                    helper.assertValueEqual(hitsSubject, hits, "local steps at which a hit landed (subject vs control)");
                    helper.assertTrue(hits.size() >= 3, "control: expected at least 3 hits, got " + hits);
                    // Vanilla: the first hit lands at once, then one every 10 (immunity 20, refused while > 10).
                    helper.assertValueEqual(hits.get(0), 0, "control: first step a hit lands (0-based)");
                    for (int i = 1; i < hits.size(); i++) {
                        helper.assertValueEqual(hits.get(i) - hits.get(i - 1), 10, "control: steps between hits");
                    }
                    assertSameSamples(helper, traces[0], traces[1], "hurt immunity");
                }))
                .thenExecute(rig.fx::cleanup)
                .thenSucceed();
    }

    // ------------------------------------------------------------------------------------------------------------
    // 4. Food

    @GameTest(template = "empty", batch = "localfieldtime_player_food_fast", timeoutTicks = 600)
    public static void foodRunsOnLocalTimeAtFourTimes(GameTestHelper helper) {
        food(helper, FAST);
    }

    @GameTest(template = "empty", batch = "localfieldtime_player_food_quarter", timeoutTicks = 900)
    public static void foodRunsOnLocalTimeAtQuarterRate(GameTestHelper helper) {
        food(helper, QUARTER);
    }

    /**
     * Saturated regeneration (food 20, saturation 5, health 10: heal every 10 steps, adding exhaustion that eats
     * saturation) and starvation (food 0: 1 damage after 80 steps) compared after 100 equal local steps.
     */
    private static void food(GameTestHelper helper, int rate) {
        Rig rig = new Rig(helper);
        ServerPlayer owner = rig.player("lt-owner", true, rig.ownerFeet(), Layout.FLOOR);
        BlockPos second = rig.subjectFeet().west(3);
        ServerPlayer[] p = {
                rig.player("lt-regen", false, rig.subjectFeet(), Layout.FLOOR),
                rig.player("lt-regen-ctl", false, rig.controlFeet(), Layout.FLOOR),
                rig.player("lt-starve", false, second, Layout.FLOOR),
                rig.player("lt-starve-ctl", false, rig.controlOf(second), Layout.FLOOR)};
        int steps = 100;
        Function<ServerPlayer, String> sampler = x -> "food=" + x.getFoodData().getFoodLevel()
                + " sat=" + x.getFoodData().getSaturationLevel() + " exh="
                + Reflect.getFloat(x.getFoodData(), FoodData.class, "exhaustionLevel")
                + " hp=" + x.getHealth();
        PlayerProbe.Trace[] traces = new PlayerProbe.Trace[4];
        helper.startSequence()
                .thenWaitUntil(() -> rig.assertReady(owner, p[0], p[1], p[2], p[3]))
                .thenIdle(SETTLE_WAIT)
                .thenExecute(rig.fx.step(() -> rig.fx.activate(owner, rate)))
                .thenIdle(2)
                .thenExecute(rig.fx.step(() -> {
                    for (int i = 0; i < 4; i++) {
                        ServerPlayer x = p[i];
                        boolean regen = i < 2;
                        x.getFoodData().setFoodLevel(regen ? 20 : 0);
                        x.getFoodData().setSaturation(regen ? 5.0F : 0.0F);
                        Reflect.setFloat(x.getFoodData(), FoodData.class, "exhaustionLevel", 0.0F);
                        x.setHealth(regen ? 10.0F : 20.0F);
                        traces[i] = PlayerProbe.trace(x, steps, sampler, null);
                    }
                }))
                .thenWaitUntil(() -> rig.assertTracesDone(traces))
                .thenExecute(rig.fx.step(() -> {
                    rig.assertNoErrors();
                    assertSameSamples(helper, traces[0], traces[1], "saturated regeneration");
                    assertSameSamples(helper, traces[2], traces[3], "starvation");
                    helper.assertTrue(p[1].getHealth() > 10.0F, "control: no regeneration happened");
                    helper.assertTrue(p[1].getFoodData().getSaturationLevel() < 5.0F, "control: saturation not used");
                    helper.assertTrue(p[3].getHealth() < 20.0F, "control: no starvation damage happened");
                }))
                .thenExecute(rig.fx::cleanup)
                .thenSucceed();
    }

    // ------------------------------------------------------------------------------------------------------------
    // 4a. Play statistics and time since rest

    @GameTest(template = "empty", batch = "localfieldtime_player_stats_fast", timeoutTicks = 600)
    public static void playStatsRunOnLocalTimeAtFourTimes(GameTestHelper helper) {
        playStats(helper, FAST);
    }

    @GameTest(template = "empty", batch = "localfieldtime_player_stats_quarter", timeoutTicks = 900)
    public static void playStatsRunOnLocalTimeAtQuarterRate(GameTestHelper helper) {
        playStats(helper, QUARTER);
    }

    private static final Identifier[] PLAY_STATS = {
            Stats.PLAY_TIME, Stats.TOTAL_WORLD_TIME, Stats.TIME_SINCE_DEATH, Stats.TIME_SINCE_REST, Stats.CROUCH_TIME};
    /** Traced steps during which both players crouch: {@code [CROUCH_FROM, CROUCH_TO)}. */
    private static final int CROUCH_FROM = 30;
    private static final int CROUCH_TO = 60;

    /**
     * The statistics {@code doTick} awards after each living step and NeoForge's time-since-rest remainder, compared
     * over 100 equal local steps, both players crouching for 30 of them. At 1/4x also: no award on a 0-step tick.
     */
    private static void playStats(GameTestHelper helper, int rate) {
        Rig rig = new Rig(helper);
        ServerPlayer owner = rig.player("lt-owner", true, rig.ownerFeet(), Layout.FLOOR);
        ServerPlayer subject = rig.player("lt-subject", false, rig.subjectFeet(), Layout.FLOOR);
        ServerPlayer control = rig.player("lt-control", false, rig.controlFeet(), Layout.FLOOR);
        int steps = 100;
        Map<ServerPlayer, int[]> base = new IdentityHashMap<>();
        List<int[]> controlDeltas = new ArrayList<>();
        Function<ServerPlayer, String> sampler = x -> {
            int[] now = statValues(x);
            int[] d = new int[now.length];
            for (int i = 0; i < now.length; i++) {
                d[i] = now[i] - base.get(x)[i];
            }
            if (x == control) {
                controlDeltas.add(d);
            }
            return "play=" + d[0] + " world=" + d[1] + " death=" + d[2] + " rest=" + d[3] + " crouch=" + d[4]
                    + " restRemainder=" + ((StepPlayer) x).localfieldtime$restRemainder();
        };
        PlayerProbe.BeforeStep crouch = (x, i) -> x.setShiftKeyDown(i >= CROUCH_FROM && i < CROUCH_TO);
        PlayerProbe.Trace[] traces = new PlayerProbe.Trace[2];
        List<int[]> zeroStepWatch = new ArrayList<>();
        GameTestSequence sequence = helper.startSequence()
                .thenWaitUntil(() -> rig.assertReady(owner, subject, control))
                .thenIdle(SETTLE_WAIT)
                .thenExecute(rig.fx.step(() -> rig.fx.activate(owner, rate)))
                .thenIdle(10)
                .thenExecute(rig.fx.step(() -> {
                    helper.assertTrue(rig.fx.index().resolve(subject.getX(), subject.getY(), subject.getZ()) != null,
                            "the subject must be inside the field");
                    helper.assertTrue(rig.fx.index().resolve(control.getX(), control.getY(), control.getZ()) == null,
                            "the control must be outside the field");
                    for (ServerPlayer x : new ServerPlayer[] {subject, control}) {
                        base.put(x, statValues(x));
                        helper.assertTrue(!x.isShiftKeyDown(), "a player crouches before the trace");
                    }
                    traces[0] = PlayerProbe.trace(subject, steps, sampler, crouch);
                    traces[1] = PlayerProbe.trace(control, steps, sampler, crouch);
                }))
                .thenWaitUntil(() -> rig.assertTracesDone(traces))
                .thenExecute(rig.fx.step(() -> {
                    rig.assertNoErrors();
                    assertSameSamples(helper, traces[0], traces[1], "play statistics at " + rate + " quarters");
                    checkPlayStatsControl(helper, control, controlDeltas);
                }));
        if (rate == QUARTER) {
            // The subject's local steps (PlayerProbe) and statistics at the same point of 8 consecutive server ticks.
            for (int t = 0; t < 8; t++) {
                sequence = sequence.thenExecute(rig.fx.step(() -> {
                    int[] s = statValues(subject);
                    zeroStepWatch.add(new int[] {PlayerProbe.steps(subject), s[0], s[3]});
                })).thenIdle(1);
            }
            sequence = sequence.thenExecute(rig.fx.step(() -> {
                int zeroStepTicks = 0;
                for (int i = 1; i < zeroStepWatch.size(); i++) {
                    int[] a = zeroStepWatch.get(i - 1);
                    int[] b = zeroStepWatch.get(i);
                    int ran = b[0] - a[0];
                    helper.assertValueEqual(b[1] - a[1], ran, "subject: PLAY_TIME awards in a server tick with "
                            + ran + " local steps");
                    if (ran == 0) {
                        zeroStepTicks++;
                        helper.assertValueEqual(b[2], a[2], "subject: TIME_SINCE_REST in a 0-step server tick");
                    }
                }
                helper.assertTrue(zeroStepTicks > 0, "subject: no 0-step server tick among 7 at 1/4x");
            }));
        }
        sequence.thenExecute(rig.fx::cleanup).thenSucceed();
    }

    /**
     * The control's per-step amounts, so the comparison cannot pass on two unchanging lists. A sample is taken at the
     * end of {@code Player.tick()}, before the step's awards, so sample {@code i} holds the awards of steps 0 to i-1.
     */
    private static void checkPlayStatsControl(GameTestHelper helper, ServerPlayer control, List<int[]> deltas) {
        ServerLevel level = control.level();
        Optional<Holder<WorldClock>> clock = level.dimensionType().defaultClock();
        helper.assertTrue(clock.isPresent(), "control: the level has no default clock");
        helper.assertTrue(level.getGameRules().get(GameRules.ADVANCE_TIME), "control: ADVANCE_TIME is off");
        helper.assertValueEqual(level.clockManager().getRate(clock.get()), 1.0F, "control: day clock rate");
        // NeoForge's doTick at day-clock rate 1: fullTicks = (int) 1 = 1, the remainder 0 + 1 reaches 1, so it is
        // reset to 0 and fullTicks becomes 2. A waking step awards TIME_SINCE_REST twice; the remainder stays 0.
        int restPerStep = 2;
        helper.assertValueEqual(deltas.size(), 100, "control: samples");
        for (int i = 1; i < deltas.size(); i++) {
            int[] a = deltas.get(i - 1);
            int[] b = deltas.get(i);
            int step = i - 1;
            String at = " (awards of traced step " + step + ")";
            helper.assertValueEqual(b[0] - a[0], 1, "control: PLAY_TIME per step" + at);
            helper.assertValueEqual(b[1] - a[1], 1, "control: TOTAL_WORLD_TIME per step" + at);
            helper.assertValueEqual(b[2] - a[2], 1, "control: TIME_SINCE_DEATH per step" + at);
            helper.assertValueEqual(b[3] - a[3], restPerStep, "control: TIME_SINCE_REST per step" + at);
            int crouched = step >= CROUCH_FROM && step < CROUCH_TO ? 1 : 0;
            helper.assertValueEqual(b[4] - a[4], crouched, "control: CROUCH_TIME per step" + at);
        }
        helper.assertValueEqual(((StepPlayer) control).localfieldtime$restRemainder(), 0.0F,
                "control: time-since-rest remainder");
    }

    /** The values of {@link #PLAY_STATS} for {@code p}. */
    private static int[] statValues(ServerPlayer p) {
        int[] v = new int[PLAY_STATS.length];
        for (int i = 0; i < v.length; i++) {
            v[i] = p.getStats().getValue(Stats.CUSTOM.get(PLAY_STATS[i]));
        }
        return v;
    }

    // ------------------------------------------------------------------------------------------------------------
    // 5. A tickCount-modulo timer: freeze damage every 40 steps

    @GameTest(template = "empty", batch = "localfieldtime_player_freeze_quarter", timeoutTicks = 800)
    public static void freezeDamageCadenceAtQuarterRate(GameTestHelper helper) {
        freezeCadence(helper, QUARTER);
    }

    @GameTest(template = "empty", batch = "localfieldtime_player_freeze_fast", timeoutTicks = 600)
    public static void freezeDamageCadenceAtFourTimes(GameTestHelper helper) {
        freezeCadence(helper, FAST);
    }

    /**
     * A fully frozen player takes freeze damage when {@code tickCount % 40 == 0}: over 85 local steps from 0 both are
     * hit at steps 40 and 80. Without a per-step counter, 1/4x would hit every 10th step or never, and 4x would share
     * one counter value across four steps.
     */
    private static void freezeCadence(GameTestHelper helper, int rate) {
        Consumer<ServerPlayer> setup = p -> {
            p.setTicksFrozen(10_000);
            p.tickCount = 0;
            p.setHealth(20.0F);
            p.getFoodData().setFoodLevel(17); // no regeneration, so every health change is a hit
            p.getFoodData().setSaturation(0.0F);
        };
        Function<ServerPlayer, String> sampler = p -> "hp=" + p.getHealth();
        compare(helper, rate, Layout.FLOOR, 85, null, setup, sampler, null, control -> {
            List<Integer> hits = new ArrayList<>();
            float last = 20.0F;
            for (int i = 0; i < control.samples.size(); i++) {
                float hp = Float.parseFloat(control.samples.get(i).substring(control.samples.get(i).indexOf("hp=") + 3));
                if (hp < last) {
                    hits.add(i + 1);
                }
                last = hp;
            }
            helper.assertValueEqual(hits, List.of(40, 80), "control: local steps (1-based) with freeze damage");
        });
    }

    // ------------------------------------------------------------------------------------------------------------
    // 6. Effects and fire

    @GameTest(template = "empty", batch = "localfieldtime_player_effects_fast", timeoutTicks = 600)
    public static void effectAndBurningLastEqualLocalStepsAtFourTimes(GameTestHelper helper) {
        effectsAndFire(helper, FAST);
    }

    @GameTest(template = "empty", batch = "localfieldtime_player_effects_quarter", timeoutTicks = 800)
    public static void effectAndBurningLastEqualLocalStepsAtQuarterRate(GameTestHelper helper) {
        effectsAndFire(helper, QUARTER);
    }

    /** A 50-step Luck effect and 45 fire ticks (fire damage when the counter is a multiple of 20), under a roof. */
    private static void effectsAndFire(GameTestHelper helper, int rate) {
        Consumer<ServerPlayer> setup = p -> {
            p.getFoodData().setFoodLevel(17);
            p.getFoodData().setSaturation(0.0F);
            p.setHealth(20.0F);
            p.addEffect(new MobEffectInstance(MobEffects.LUCK, 50));
            p.setRemainingFireTicks(45);
        };
        Function<ServerPlayer, String> sampler = p -> {
            MobEffectInstance luck = p.getEffect(MobEffects.LUCK);
            return "luck=" + (luck == null ? "none" : luck.getDuration()) + " fire=" + p.getRemainingFireTicks()
                    + " hp=" + p.getHealth();
        };
        compare(helper, rate, Layout.ROOFED, 60, null, setup, sampler, null, control -> {
            List<String> s = control.samples;
            helper.assertTrue(s.get(0).startsWith("luck=49 fire=44"), "control: first sample " + s.get(0));
            helper.assertTrue(s.get(s.size() - 1).startsWith("luck=none"), "control: Luck did not expire");
            helper.assertTrue(control.player.getHealth() < 20.0F, "control: no fire damage");
            helper.assertTrue(control.player.getRemainingFireTicks() <= 0, "control: still burning");
        });
    }

    // ------------------------------------------------------------------------------------------------------------
    // Item use, attack recovery and item cooldowns

    @GameTest(template = "empty", batch = "localfieldtime_player_use_fast", timeoutTicks = 600)
    public static void itemUseAttackRecoveryAndCooldownAtFourTimes(GameTestHelper helper) {
        itemUseAndAttackRecovery(helper, FAST);
    }

    @GameTest(template = "empty", batch = "localfieldtime_player_use_quarter", timeoutTicks = 800)
    public static void itemUseAttackRecoveryAndCooldownAtQuarterRate(GameTestHelper helper) {
        itemUseAndAttackRecovery(helper, QUARTER);
    }

    /**
     * Eating bread (32 steps of use, then +5 food), the attack strength ticker after a reset, and a 20-step ender pearl
     * cooldown, compared after 45 equal local steps.
     */
    private static void itemUseAndAttackRecovery(GameTestHelper helper, int rate) {
        Consumer<ServerPlayer> setup = p -> {
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BREAD, 4));
            p.getFoodData().setFoodLevel(10);
            p.getFoodData().setSaturation(0.0F);
            p.startUsingItem(InteractionHand.MAIN_HAND);
            p.resetAttackStrengthTicker();
            p.getCooldowns().addCooldown(new ItemStack(Items.ENDER_PEARL), 20);
        };
        Function<ServerPlayer, String> sampler = p -> "use=" + p.getUseItemRemainingTicks() + " food="
                + p.getFoodData().getFoodLevel() + " bread=" + p.getMainHandItem().getCount()
                + " attack=" + p.getAttackStrengthScale(0.0F)
                + " cooldown=" + p.getCooldowns().getCooldownPercent(new ItemStack(Items.ENDER_PEARL), 0.0F);
        compare(helper, rate, Layout.FLOOR, 45, null, setup, sampler, null, control -> {
            List<String> s = control.samples;
            helper.assertTrue(s.get(0).startsWith("use=31 food=10 bread=4"), "control: first sample " + s.get(0));
            helper.assertTrue(control.player.getFoodData().getFoodLevel() == 15 && !control.player.isUsingItem(),
                    "control: did not finish eating: " + s.get(s.size() - 1));
            helper.assertTrue(control.player.getAttackStrengthScale(0.0F) == 1.0F, "control: attack not recovered");
            helper.assertFalse(control.player.getCooldowns().isOnCooldown(new ItemStack(Items.ENDER_PEARL)),
                    "control: cooldown");
        });
    }

    // ------------------------------------------------------------------------------------------------------------
    // 7. Mining clock

    @GameTest(template = "empty", batch = "localfieldtime_player_mining_fast", timeoutTicks = 600)
    public static void miningClockRunsOnLocalTimeAtFourTimes(GameTestHelper helper) {
        mining(helper, FAST);
    }

    @GameTest(template = "empty", batch = "localfieldtime_player_mining_quarter", timeoutTicks = 900)
    public static void miningClockRunsOnLocalTimeAtQuarterRate(GameTestHelper helper) {
        mining(helper, QUARTER);
    }

    /**
     * START then STOP at once on a pumpkin: the server defers the destroy until its mining clock has counted enough
     * ticks, so the block goes after the control's number of local steps, with one drop. A second break aborted after
     * 10 steps leaves the block standing 40 steps later.
     */
    private static void mining(GameTestHelper helper, int rate) {
        Rig rig = new Rig(helper);
        ServerPlayer subject = rig.player("lt-subject", true, rig.subjectFeet(), Layout.MINING);
        ServerPlayer control = rig.player("lt-control", false, rig.controlFeet(), Layout.MINING);
        ServerPlayer[] both = {subject, control};
        BlockPos[] target = {rig.subjectFeet().east(), rig.controlFeet().east()};
        BlockPos[] second = {rig.subjectFeet().west(), rig.controlFeet().west()};
        // Per server tick after START: subject steps, and whether each block is gone.
        List<Integer> subjectSteps = new ArrayList<>();
        int[] goneAt = {-1, -1};
        int[] mark = new int[2];
        helper.startSequence()
                .thenWaitUntil(() -> rig.assertReady(subject, control))
                .thenExecute(rig.fx.step(() -> rig.fx.activate(subject, rate)))
                .thenIdle(10) // a few steps on the ground first: the break speed is cut while not on the ground
                .thenExecute(rig.fx.step(() -> {
                    for (int i = 0; i < 2; i++) {
                        helper.assertTrue(both[i].onGround(), "player " + i + " not on the ground");
                        action(both[i], target[i], ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK);
                        action(both[i], target[i], ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK);
                        helper.assertFalse(rig.level().getBlockState(target[i]).isAir(), "broken at once");
                    }
                    ConnectionDriver.afterEachServerTick(() -> {
                        subjectSteps.add(PlayerStepper.stepsThisTick(subject));
                        for (int i = 0; i < 2; i++) {
                            if (goneAt[i] < 0 && rig.level().getBlockState(target[i]).isAir()) {
                                goneAt[i] = subjectSteps.size(); // 1-based server tick after START
                            }
                        }
                        return goneAt[0] > 0 && goneAt[1] > 0;
                    });
                }))
                .thenWaitUntil(() -> helper.assertTrue(goneAt[0] > 0 && goneAt[1] > 0, "waiting for both breaks"))
                .thenIdle(3)
                .thenExecute(rig.fx.step(() -> {
                    rig.assertNoErrors();
                    int t = goneAt[1];
                    helper.assertTrue(t >= 20 && t <= 40, "control break took " + t + " ticks");
                    int before = sum(subjectSteps.subList(0, goneAt[0] - 1));
                    int through = before + subjectSteps.get(goneAt[0] - 1);
                    helper.assertTrue(before < t && through >= t, "subject's block went in server tick " + goneAt[0]
                            + " after " + before + " to " + through + " local steps; the control's took " + t
                            + " steps; steps per tick " + subjectSteps);
                    if (rate == FAST) {
                        helper.assertValueEqual(goneAt[0], (t + 3) / 4, "server ticks at 4x");
                    }
                    for (int i = 0; i < 2; i++) {
                        helper.assertValueEqual(pumpkins(rig, both[i]), 1,
                                "pumpkins dropped for player " + i + " (" + pumpkinItemsNear(rig, both[i]) + ")");
                        helper.assertTrue(rig.level().getBlockState(target[i].above()).isAir()
                                && rig.level().getBlockState(target[i].below()).is(Blocks.STONE), "neighbours");
                        rig.set(second[i], Blocks.PUMPKIN.defaultBlockState());
                        action(both[i], second[i], ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK);
                        mark[i] = PlayerProbe.steps(both[i]);
                    }
                }))
                .thenWaitUntil(() -> {
                    for (int i = 0; i < 2; i++) {
                        if (mark[i] >= 0) {
                            helper.assertTrue(PlayerProbe.steps(both[i]) - mark[i] >= 10, "waiting for 10 steps");
                        }
                    }
                })
                .thenExecute(rig.fx.step(() -> {
                    for (int i = 0; i < 2; i++) {
                        action(both[i], second[i], ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK);
                        mark[i] = PlayerProbe.steps(both[i]);
                    }
                }))
                .thenWaitUntil(() -> {
                    for (int i = 0; i < 2; i++) {
                        helper.assertTrue(PlayerProbe.steps(both[i]) - mark[i] >= 40, "waiting for 40 steps");
                    }
                })
                .thenExecute(rig.fx.step(() -> {
                    for (int i = 0; i < 2; i++) {
                        helper.assertTrue(rig.level().getBlockState(second[i]).is(Blocks.PUMPKIN),
                                "aborted break removed the block of player " + i);
                        helper.assertValueEqual(pumpkins(rig, both[i]), 1, "pumpkins after the aborted break, player " + i
                                + " (" + pumpkinItemsNear(rig, both[i]) + ")");
                    }
                }))
                .thenExecute(rig.fx::cleanup)
                .thenSucceed();
    }

    private static void action(ServerPlayer p, BlockPos pos, ServerboundPlayerActionPacket.Action action) {
        p.gameMode.handleBlockBreakAction(pos, action, Direction.UP, p.level().getMaxY(), 0);
    }

    private static int pumpkins(Rig rig, ServerPlayer p) {
        int n = p.getInventory().countItem(Items.PUMPKIN);
        for (ItemEntity e : rig.level().getEntitiesOfClass(ItemEntity.class, new AABB(p.blockPosition()).inflate(8),
                e -> e.getItem().is(Items.PUMPKIN))) {
            n += e.getItem().getCount();
        }
        return n;
    }

    /** For failure messages: every pumpkin item within 64 blocks of the player, with its position. */
    private static String pumpkinItemsNear(Rig rig, ServerPlayer p) {
        StringBuilder sb = new StringBuilder("inventory " + p.getInventory().countItem(Items.PUMPKIN) + ", items");
        for (ItemEntity e : rig.level().getEntitiesOfClass(ItemEntity.class, new AABB(p.blockPosition()).inflate(64),
                e -> e.getItem().is(Items.PUMPKIN))) {
            sb.append(' ').append(e.getItem().getCount()).append('@').append(e.position());
        }
        return sb.append(", player at ").append(p.position()).toString();
    }

    // ------------------------------------------------------------------------------------------------------------
    // 8. Outer-clock work in doTick happens once per server tick

    @GameTest(template = "empty", batch = "localfieldtime_player_outer_quarter", timeoutTicks = 400)
    public static void outerWorkOncePerTickAtQuarterRate(GameTestHelper helper) {
        outerWorkOncePerTick(helper, QUARTER);
    }

    @GameTest(template = "empty", batch = "localfieldtime_player_outer_fast", timeoutTicks = 400)
    public static void outerWorkOncePerTickAtFourTimes(GameTestHelper helper) {
        outerWorkOncePerTick(helper, FAST);
    }

    @GameTest(template = "empty", batch = "localfieldtime_player_outer_eight", timeoutTicks = 400)
    public static void outerWorkOncePerTickAtEightTimes(GameTestHelper helper) {
        outerWorkOncePerTick(helper, EIGHT);
    }

    /**
     * The tail of {@code doTick} runs once per server tick at every rate, 0-step ticks included: with the last sent
     * health reset each tick and changed each step, every run of the tail sends one health packet, so N per tick would
     * mean it is replayed per step and none would mean it is skipped.
     */
    private static void outerWorkOncePerTick(GameTestHelper helper, int rate) {
        Rig rig = new Rig(helper);
        ServerPlayer subject = rig.player("lt-subject", true, rig.subjectFeet(), Layout.FLOOR);
        ServerPlayer control = rig.player("lt-control", false, rig.controlFeet(), Layout.FLOOR);
        int ticks = 20;
        PerTick[] rec = new PerTick[1];
        PlayerProbe.Trace[] traces = new PlayerProbe.Trace[2];
        helper.startSequence()
                .thenWaitUntil(() -> rig.assertReady(subject, control))
                .thenExecute(rig.fx.step(() -> rig.fx.activate(subject, rate)))
                .thenIdle(2)
                .thenExecute(rig.fx.step(() -> {
                    for (ServerPlayer p : List.of(subject, control)) {
                        rig.driven(p).beforeConnectionTick = p::resetSentInfo;
                    }
                    traces[0] = PlayerProbe.trace(subject, Integer.MAX_VALUE, p -> {
                        p.setHealth(p.getHealth() - 0.01F);
                        return "";
                    }, null);
                    traces[1] = PlayerProbe.trace(control, Integer.MAX_VALUE, p -> {
                        p.setHealth(p.getHealth() - 0.01F);
                        return "";
                    }, null);
                    rec[0] = PerTick.start(rig, ticks, subject, control);
                }))
                .thenWaitUntil(() -> PerTick.assertDone(helper, rec[0]))
                .thenExecute(rig.fx.step(() -> {
                    traces[0].stop();
                    traces[1].stop();
                    rig.assertNoErrors();
                    List<Integer> steps = rec[0].steps(0);
                    helper.assertValueEqual(sum(steps), ticks * rate / 4, "subject steps in the window");
                    if (rate == QUARTER) {
                        helper.assertTrue(steps.contains(0), "the window must contain 0-step ticks: " + steps);
                    }
                    helper.assertValueEqual(rec[0].health(0), repeat(1, ticks),
                            "subject health packets per server tick (steps per tick " + steps + ")");
                    helper.assertValueEqual(rec[0].health(1), repeat(1, ticks), "control health packets per server tick");
                }))
                .thenExecute(rig.fx::cleanup)
                .thenSucceed();
    }

    // ------------------------------------------------------------------------------------------------------------
    // 9. Leaving the field, turning it off, joining mid-tick

    /**
     * At 1/2x a non-owner leaves the field while its phase is 2: next tick it takes 1 step and its phase is 0, and
     * stays at 1 step per tick outside. Back inside it starts from phase 0 (0 steps, then 1). Turning the field off
     * while its phase is 2 gives 1 step per tick and phase 0. A player who joins inside a 4x field after the snapshot
     * takes 1 step in that tick and 4 in the next.
     */
    @GameTest(template = "empty", batch = "localfieldtime_player_exit", timeoutTicks = 600)
    public static void leavingTurningOffAndJoiningMidTick(GameTestHelper helper) {
        Rig rig = new Rig(helper);
        ServerPlayer owner = rig.player("lt-owner", true, rig.ownerFeet(), Layout.FLOOR);
        ServerPlayer b = rig.player("lt-b", false, rig.subjectFeet(), Layout.FLOOR);
        BlockPos outside = rig.subjectFeet().west(ServerConfig.radius() + 10);
        rig.floor(outside);
        PerTick[] rec = new PerTick[1];
        ServerPlayer[] joiner = new ServerPlayer[1];
        int[] joinerSteps = {-1, -1, -1, -1};
        helper.startSequence()
                .thenWaitUntil(() -> {
                    rig.assertReady(owner, b);
                    rig.fx.assertPositionsTicking(Vec3.atBottomCenterOf(outside));
                })
                .thenExecute(rig.fx.step(() -> rig.fx.activate(owner, HALF)))
                .thenWaitUntil(() -> helper.assertValueEqual(PlayerStepper.phaseOf(b), 2, "phase of b"))
                .thenExecute(rig.fx.step(() -> {
                    rig.place(b, outside);
                    rec[0] = PerTick.start(rig, 4, b);
                }))
                .thenWaitUntil(() -> PerTick.assertDone(helper, rec[0]))
                .thenExecute(rig.fx.step(() -> {
                    helper.assertValueEqual(rec[0].steps(0), repeat(1, 4), "steps per tick after leaving");
                    helper.assertValueEqual(rec[0].api(0), repeat(1, 4), "stepsThisTick after leaving");
                    helper.assertValueEqual(rec[0].phase(0), repeat(0, 4), "phase after leaving");
                    rig.place(b, rig.subjectFeet());
                    rec[0] = PerTick.start(rig, 4, b);
                }))
                .thenWaitUntil(() -> PerTick.assertDone(helper, rec[0]))
                .thenExecute(rig.fx.step(() -> helper.assertValueEqual(rec[0].steps(0), List.of(0, 1, 0, 1),
                        "steps per tick after re-entering at 1/2x (from phase 0)")))
                .thenWaitUntil(() -> helper.assertValueEqual(PlayerStepper.phaseOf(b), 2, "phase of b"))
                .thenExecute(rig.fx.step(() -> {
                    rig.fx.manager.deactivate(owner);
                    rec[0] = PerTick.start(rig, 4, b);
                }))
                .thenWaitUntil(() -> PerTick.assertDone(helper, rec[0]))
                .thenExecute(rig.fx.step(() -> {
                    helper.assertValueEqual(rec[0].steps(0), repeat(1, 4), "steps per tick after turning off");
                    helper.assertValueEqual(rec[0].phase(0), repeat(0, 4), "phase after turning off");
                    rig.fx.activate(owner, FAST);
                }))
                .thenIdle(2)
                .thenExecute(rig.fx.step(() -> TickProbe.everyLevelTick(rig.level(), false, () -> {
                    // LevelTickEvent.Pre at normal priority: after this tick's snapshot, before the entity loop.
                    joiner[0] = rig.player("lt-joiner", false, rig.subjectFeet().north(2), Layout.NONE);
                    ConnectionDriver.afterEachServerTick(() -> {
                        int n = PlayerProbe.steps(joiner[0]);
                        if (joinerSteps[0] < 0) {
                            joinerSteps[0] = n;
                            joinerSteps[1] = PlayerStepper.stepsThisTick(joiner[0]);
                            return false;
                        }
                        joinerSteps[2] = n - joinerSteps[0];
                        joinerSteps[3] = PlayerStepper.stepsThisTick(joiner[0]);
                        return true;
                    });
                    return true;
                })))
                .thenWaitUntil(() -> helper.assertTrue(joinerSteps[3] >= 0, "waiting for the joiner"))
                .thenExecute(rig.fx.step(() -> {
                    rig.assertNoErrors();
                    helper.assertValueEqual(joinerSteps[0], 1, "joiner's steps in the tick it joined");
                    helper.assertValueEqual(joinerSteps[1], 1, "joiner's stepsThisTick in the tick it joined");
                    helper.assertValueEqual(joinerSteps[2], 4, "joiner's steps in the next tick");
                    helper.assertValueEqual(joinerSteps[3], 4, "joiner's stepsThisTick in the next tick");
                }))
                .thenExecute(rig.fx::cleanup)
                .thenSucceed();
    }

    // ------------------------------------------------------------------------------------------------------------
    // 10. Mounted players and spectators stay ordinary; 11. another player's field

    /**
     * In a 4x field a spectator takes 1 step per tick; a pig and its only rider form a player group, so both take 4.
     */
    @GameTest(template = "empty", batch = "localfieldtime_player_mounted", timeoutTicks = 400)
    public static void mountedPlayerAndSpectatorStayOrdinary(GameTestHelper helper) {
        Rig rig = new Rig(helper);
        ServerPlayer owner = rig.player("lt-owner", true, rig.ownerFeet(), Layout.FLOOR);
        ServerPlayer rider = rig.player("lt-rider", false, rig.subjectFeet(), Layout.FLOOR);
        ServerPlayer spectator = rig.player("lt-spectator", false, rig.subjectFeet().west(3), Layout.FLOOR);
        Pig[] pig = new Pig[1];
        int[] pigTicks = new int[2];
        PerTick[] rec = new PerTick[1];
        helper.startSequence()
                .thenWaitUntil(() -> rig.assertReady(owner, rider, spectator))
                .thenExecute(rig.fx.step(() -> {
                    pig[0] = rig.pig(rig.subjectFeet());
                    helper.assertTrue(rider.startRiding(pig[0], true, true), "rider should mount");
                    spectator.setGameMode(GameType.SPECTATOR);
                    rig.fx.activate(owner, FAST);
                }))
                .thenIdle(2)
                .thenExecute(rig.fx.step(() -> {
                    pigTicks[0] = pig[0].tickCount;
                    rec[0] = PerTick.start(rig, 8, rider, spectator, owner);
                }))
                .thenWaitUntil(() -> PerTick.assertDone(helper, rec[0]))
                .thenExecute(rig.fx.step(() -> {
                    rig.assertNoErrors();
                    helper.assertTrue(rider.getVehicle() == pig[0], "rider still mounted");
                    helper.assertTrue(spectator.isSpectator(), "spectator");
                    helper.assertValueEqual(rec[0].steps(0), repeat(4, 8), "mounted player's steps per tick");
                    helper.assertValueEqual(rec[0].api(0), repeat(4, 8), "mounted player's stepsThisTick");
                    helper.assertValueEqual(rec[0].phase(0), repeat(0, 8), "mounted player's phase");
                    helper.assertValueEqual(rec[0].steps(1), repeat(1, 8), "spectator's steps per tick");
                    helper.assertValueEqual(rec[0].api(1), repeat(1, 8), "spectator's stepsThisTick");
                    helper.assertValueEqual(rec[0].api(2), repeat(4, 8), "the owner (not driven) is stepped");
                    helper.assertValueEqual(pig[0].tickCount - pigTicks[0], 32, "the pig carrying its only player");
                }))
                .thenExecute(rig.fx::cleanup)
                .thenSucceed();
    }

    /**
     * Vanilla still ticks players under {@code /tick freeze}, so in a 1/4x field a frozen player takes 1 step per tick
     * and keeps its phase. The driver's after-tick task runs the frozen ticks, since the GameTest ticker stops.
     */
    @GameTest(template = "empty", batch = "localfieldtime_player_freeze_rate_manager", timeoutTicks = 400)
    public static void frozenServerTicksPlayersOrdinarilyAndKeepsTheirPhase(GameTestHelper helper) {
        Rig rig = new Rig(helper);
        ServerPlayer owner = rig.player("lt-owner", true, rig.ownerFeet(), Layout.FLOOR);
        ServerPlayer b = rig.player("lt-b", false, rig.subjectFeet(), Layout.FLOOR);
        PerTick[] frozen = new PerTick[1];
        PerTick[] after = new PerTick[1];
        int[] held = {-1};
        helper.startSequence()
                .thenWaitUntil(() -> rig.assertReady(owner, b))
                .thenExecute(rig.fx.step(() -> rig.fx.activate(owner, QUARTER)))
                .thenWaitUntil(() -> helper.assertTrue(PlayerStepper.phaseOf(b) == 2, "waiting for phase 2"))
                .thenExecute(rig.fx.step(() -> {
                    held[0] = PlayerStepper.phaseOf(b);
                    rig.fx.freeze();
                    PerTick r = PerTick.start(rig, 10, b);
                    frozen[0] = r;
                    ConnectionDriver.afterEachServerTick(() -> {
                        if (r.taken < 10) {
                            return false;
                        }
                        rig.fx.unfreezeNow();
                        after[0] = PerTick.start(rig, 4, b);
                        return true;
                    });
                }))
                .thenWaitUntil(() -> PerTick.assertDone(helper, after[0]))
                .thenExecute(rig.fx.step(() -> {
                    rig.assertNoErrors();
                    helper.assertValueEqual(frozen[0].steps(0), repeat(1, 10), "steps per frozen tick");
                    helper.assertValueEqual(frozen[0].api(0), repeat(1, 10), "stepsThisTick while frozen");
                    helper.assertValueEqual(frozen[0].phase(0), repeat(held[0], 10), "phase while frozen");
                    helper.assertValueEqual(after[0].steps(0), expectedSteps(held[0], QUARTER, 4),
                            "steps per tick after unfreezing, from the held phase " + held[0]);
                }))
                .thenExecute(rig.fx::cleanup)
                .thenSucceed();
    }

    /** A non-owner in a 2x field takes 2 steps per tick. */
    @GameTest(template = "empty", batch = "localfieldtime_player_other_field", timeoutTicks = 400)
    public static void secondPlayerIsSteppedAtTheFieldRate(GameTestHelper helper) {
        Rig rig = new Rig(helper);
        ServerPlayer owner = rig.player("lt-owner", true, rig.ownerFeet(), Layout.FLOOR);
        ServerPlayer other = rig.player("lt-other", false, rig.subjectFeet(), Layout.FLOOR);
        ServerPlayer control = rig.player("lt-control", false, rig.controlFeet(), Layout.FLOOR);
        PerTick[] rec = new PerTick[1];
        helper.startSequence()
                .thenWaitUntil(() -> rig.assertReady(owner, other, control))
                .thenExecute(rig.fx.step(() -> rig.fx.activate(owner, DOUBLE)))
                .thenIdle(2)
                .thenExecute(rig.fx.step(() -> rec[0] = PerTick.start(rig, 8, other, control)))
                .thenWaitUntil(() -> PerTick.assertDone(helper, rec[0]))
                .thenExecute(rig.fx.step(() -> {
                    rig.assertNoErrors();
                    helper.assertTrue(!rig.fx.manager.isAuthorised(other), "the other player is not an operator");
                    helper.assertValueEqual(rec[0].steps(0), repeat(2, 8), "other player's steps per tick at 2x");
                    helper.assertValueEqual(rec[0].steps(1), repeat(1, 8), "control's steps per tick");
                }))
                .thenExecute(rig.fx::cleanup)
                .thenSucceed();
    }

    // ------------------------------------------------------------------------------------------------------------
    // The periodic LOCATION trigger stays on the server's clock

    @GameTest(template = "empty", batch = "localfieldtime_player_location_fast", timeoutTicks = 400)
    public static void locationTriggerFiresEveryTwentyServerTicksAtFourTimes(GameTestHelper helper) {
        locationTrigger(helper, FAST);
    }

    @GameTest(template = "empty", batch = "localfieldtime_player_location_quarter", timeoutTicks = 400)
    public static void locationTriggerFiresEveryTwentyServerTicksAtQuarterRate(GameTestHelper helper) {
        locationTrigger(helper, QUARTER);
    }

    /**
     * With the counter set to 4001, the LOCATION trigger fires exactly 5 times in 100 server ticks, 20 apart. On the
     * local counter it would never fire at 4x (the counter stays odd) and fire on 4 consecutive ticks at 1/4x.
     */
    private static void locationTrigger(GameTestHelper helper, int rate) {
        Rig rig = new Rig(helper);
        ServerPlayer subject = rig.player("lt-subject", true, rig.subjectFeet(), Layout.FLOOR);
        int window = 100;
        List<Integer> fired = new ArrayList<>();
        boolean[] recording = {false};
        int[] ticks = {-1};
        helper.startSequence()
                .thenWaitUntil(() -> rig.assertReady(subject))
                .thenExecute(rig.fx.step(() -> rig.fx.activate(subject, rate)))
                .thenIdle(2)
                .thenExecute(rig.fx.step(() -> {
                    CriterionTrigger.Listener<PlayerTrigger.TriggerInstance> listener =
                            locationProbe(subject, fired, null, recording);
                    CriteriaTriggers.LOCATION.addPlayerListener(subject.getAdvancements(), listener);
                    rig.fx.onCleanup(() -> CriteriaTriggers.LOCATION.removePlayerListener(subject.getAdvancements(),
                            listener));
                    ConnectionDriver.afterEachServerTick(() -> {
                        if (ticks[0] < 0) {
                            subject.tickCount = 4001;
                            ticks[0] = 0;
                            recording[0] = true;
                            return false;
                        }
                        if (++ticks[0] < window) {
                            return false;
                        }
                        recording[0] = false;
                        return true;
                    });
                }))
                .thenWaitUntil(() -> helper.assertTrue(ticks[0] >= window, "waiting for " + window + " server ticks"))
                .thenExecute(rig.fx.step(() -> {
                    rig.assertNoErrors();
                    helper.assertValueEqual(fired.size(), 5, "LOCATION trigger runs in " + window
                            + " server ticks (server ticks " + fired + ")");
                    for (int i = 1; i < fired.size(); i++) {
                        helper.assertValueEqual(fired.get(i) - fired.get(i - 1), 20,
                                "server ticks between LOCATION trigger runs (" + fired + ")");
                    }
                }))
                .thenExecute(rig.fx::cleanup)
                .thenSucceed();
    }

    /**
     * A LOCATION listener for {@code subject} that records the server tick of every trigger run while recording, and,
     * if {@code counters} is not null, the subject's own {@code tickCount} at that run.
     */
    private static CriterionTrigger.Listener<PlayerTrigger.TriggerInstance> locationProbe(ServerPlayer subject,
            List<Integer> fired, List<Integer> counters, boolean[] recording) {
        LootItemCondition probe = new LootItemCondition() {
            @Override
            public MapCodec<? extends LootItemCondition> codec() {
                return null; // never serialised
            }

            @Override
            public boolean test(LootContext context) {
                if (recording[0] && context.getOptionalParameter(LootContextParams.THIS_ENTITY) == subject) {
                    fired.add(subject.level().getServer().getTickCount());
                    if (counters != null) {
                        counters.add(subject.tickCount);
                    }
                }
                return false;
            }
        };
        PlayerTrigger.TriggerInstance instance =
                new PlayerTrigger.TriggerInstance(Optional.of(ContextAwarePredicate.create(probe)));
        AdvancementHolder holder =
                new AdvancementHolder(Identifier.fromNamespaceAndPath(LocalFieldTime.MODID, "test/location_probe"),
                        null);
        return new CriterionTrigger.Listener<>(instance, holder, "probe");
    }

    // ------------------------------------------------------------------------------------------------------------
    // No leftovers once a player is out of every field

    @GameTest(template = "empty", batch = "localfieldtime_player_location_off", timeoutTicks = 400)
    public static void locationPollFollowsTheOwnCounterAfterTheFieldIsSwitchedOff(GameTestHelper helper) {
        locationAfterExit(helper, true);
    }

    @GameTest(template = "empty", batch = "localfieldtime_player_location_exit", timeoutTicks = 400)
    public static void locationPollFollowsTheOwnCounterAfterLeavingTheField(GameTestHelper helper) {
        locationAfterExit(helper, false);
    }

    /**
     * A player out of a 4x field (switched off, or moved out) with its counter set 7 ahead of the server's: LOCATION
     * fires on vanilla's {@code tickCount % 20 == 0}, 3 times in 60 ticks and never on a multiple of 20 (where the
     * server-clock override would fire), and no step state is left.
     */
    private static void locationAfterExit(GameTestHelper helper, boolean switchOff) {
        Rig rig = new Rig(helper);
        ServerPlayer owner = rig.player("lt-owner", true, rig.ownerFeet(), Layout.FLOOR);
        ServerPlayer subject = switchOff ? owner : rig.player("lt-subject", false, rig.subjectFeet(), Layout.FLOOR);
        BlockPos outside = rig.subjectFeet().west(ServerConfig.radius() + 10);
        rig.floor(outside);
        int window = 60;
        List<Integer> fired = new ArrayList<>();
        List<Integer> counters = new ArrayList<>();
        boolean[] recording = {false};
        int[] ticks = {-1};
        int[] before = {-1};
        boolean[] stateLeft = {true};
        helper.startSequence()
                .thenWaitUntil(() -> {
                    rig.assertReady(owner, subject);
                    rig.fx.assertPositionsTicking(Vec3.atBottomCenterOf(outside));
                })
                .thenExecute(rig.fx.step(() -> rig.fx.activate(owner, FAST)))
                .thenIdle(4)
                .thenExecute(rig.fx.step(() -> {
                    before[0] = PlayerStepper.stepsThisTick(subject);
                    CriterionTrigger.Listener<PlayerTrigger.TriggerInstance> listener =
                            locationProbe(subject, fired, counters, recording);
                    CriteriaTriggers.LOCATION.addPlayerListener(subject.getAdvancements(), listener);
                    rig.fx.onCleanup(() -> CriteriaTriggers.LOCATION.removePlayerListener(subject.getAdvancements(),
                            listener));
                    if (switchOff) {
                        rig.fx.manager.deactivate(owner);
                    } else {
                        rig.place(subject, outside);
                    }
                    ConnectionDriver.afterEachServerTick(() -> {
                        if (ticks[0] < 0) {
                            subject.tickCount = subject.level().getServer().getTickCount() + 7;
                            ticks[0] = 0;
                            recording[0] = true;
                            return false;
                        }
                        if (++ticks[0] < window) {
                            return false;
                        }
                        recording[0] = false;
                        stateLeft[0] = ((StepPlayer) subject).localfieldtime$stepState() != null;
                        return true;
                    });
                }))
                .thenWaitUntil(() -> helper.assertTrue(ticks[0] >= window, "waiting for " + window + " server ticks"))
                .thenExecute(rig.fx.step(() -> {
                    rig.assertNoErrors();
                    helper.assertValueEqual(before[0], 4, "steps per tick inside the field before the exit");
                    String what = " (server ticks " + fired + ", own counters " + counters + ")";
                    helper.assertValueEqual(fired.size(), 3, "LOCATION trigger runs in " + window + " server ticks"
                            + what);
                    for (int i = 0; i < fired.size(); i++) {
                        helper.assertValueEqual(counters.get(i) % 20, 0, "own counter at a LOCATION run" + what);
                        helper.assertTrue(fired.get(i) % 20 != 0, "LOCATION ran on the server's cadence" + what);
                        if (i > 0) {
                            helper.assertValueEqual(fired.get(i) - fired.get(i - 1), 20,
                                    "server ticks between LOCATION runs" + what);
                        }
                    }
                    helper.assertFalse(stateLeft[0], "the player still has a step state after leaving every field");
                }))
                .thenExecute(rig.fx::cleanup)
                .thenSucceed();
    }

    // ------------------------------------------------------------------------------------------------------------
    // A dead or dying player takes no accelerated steps

    /**
     * A 4x owner killed at the start of step one: {@code Player.tick} runs once that tick, the counter advances by one,
     * and one {@code LivingDeathEvent} fires.
     */
    @GameTest(template = "empty", batch = "localfieldtime_player_death_owner", timeoutTicks = 400)
    public static void ownerKilledOnStepOneTakesNoFurtherStep(GameTestHelper helper) {
        Rig rig = new Rig(helper);
        ServerPlayer owner = rig.player("lt-owner", true, rig.subjectFeet(), Layout.FLOOR);
        countDeaths(owner);
        rig.fx.onCleanup(() -> DEATHS.remove(owner));
        // stepsThisTick at the kill, Player.tick runs of the tick up to the kill, runs that tick, counter change
        int[] rec = {-1, -1, -1, -1};
        int[] start = new int[2];
        boolean[] done = {false};
        helper.startSequence()
                .thenWaitUntil(() -> rig.assertReady(owner))
                .thenExecute(rig.fx.step(() -> rig.fx.activate(owner, FAST)))
                .thenIdle(3)
                .thenExecute(rig.fx.step(() -> {
                    // Between two server ticks: the next Player.tick is step one of the next tick.
                    start[0] = PlayerProbe.steps(owner);
                    start[1] = owner.tickCount; // the next snapshot's value
                    PlayerProbe.trace(owner, 1, p -> "", (p, step) -> {
                        rec[0] = PlayerStepper.stepsThisTick(p);
                        rec[1] = PlayerProbe.steps(p) - start[0];
                        p.kill(p.level());
                    });
                    ConnectionDriver.afterEachServerTick(() -> {
                        rec[2] = PlayerProbe.steps(owner) - start[0];
                        rec[3] = owner.tickCount - start[1];
                        done[0] = true;
                        return true;
                    });
                }))
                .thenWaitUntil(() -> helper.assertTrue(done[0], "waiting for the tick of the kill"))
                .thenIdle(2)
                .thenExecute(rig.fx.step(() -> {
                    rig.assertNoErrors();
                    helper.assertValueEqual(rec[0], 4, "steps decided for the tick of the kill");
                    helper.assertValueEqual(rec[1], 1, "the kill happened in step one");
                    helper.assertTrue(owner.isDeadOrDying(), "the owner should be dead");
                    helper.assertValueEqual(rec[2], 1, "Player.tick runs in the tick of the death");
                    helper.assertValueEqual(rec[3], 1, "tickCount change from the snapshot in the tick of the death");
                    helper.assertValueEqual(deaths(owner), 1, "LivingDeathEvents of the owner");
                }))
                .thenExecute(rig.fx::cleanup)
                .thenSucceed();
    }

    /**
     * A dead non-owner lying in a 4x field takes one {@code Player.tick} per server tick for 8 ticks (phase 0); a
     * living player beside it takes 4; one {@code LivingDeathEvent}.
     */
    @GameTest(template = "empty", batch = "localfieldtime_player_death_other", timeoutTicks = 400)
    public static void deadPlayerInAnotherPlayersFieldTakesOneStepPerTick(GameTestHelper helper) {
        Rig rig = new Rig(helper);
        ServerPlayer owner = rig.player("lt-owner", true, rig.ownerFeet(), Layout.FLOOR);
        ServerPlayer victim = rig.player("lt-victim", false, rig.subjectFeet(), Layout.FLOOR);
        ServerPlayer living = rig.player("lt-living", false, rig.subjectFeet().west(3), Layout.FLOOR);
        countDeaths(victim);
        rig.fx.onCleanup(() -> DEATHS.remove(victim));
        int ticks = 8;
        PerTick[] rec = new PerTick[1];
        helper.startSequence()
                .thenWaitUntil(() -> rig.assertReady(owner, victim, living))
                .thenExecute(rig.fx.step(() -> rig.fx.activate(owner, FAST)))
                .thenIdle(3)
                .thenExecute(rig.fx.step(() -> {
                    helper.assertValueEqual(PlayerStepper.stepsThisTick(victim), 4, "the victim's steps before death");
                    victim.kill(victim.level());
                    helper.assertTrue(victim.isDeadOrDying(), "the victim should be dead");
                    rec[0] = PerTick.start(rig, ticks, victim, living);
                }))
                .thenWaitUntil(() -> PerTick.assertDone(helper, rec[0]))
                .thenExecute(rig.fx.step(() -> {
                    rig.assertNoErrors();
                    helper.assertTrue(rig.fx.index().resolve(victim.getX(), victim.getY(), victim.getZ()) != null,
                            "the dead victim must still be inside the field");
                    helper.assertValueEqual(rec[0].steps(0), repeat(1, ticks), "dead victim's Player.tick runs per tick");
                    helper.assertValueEqual(rec[0].api(0), repeat(1, ticks), "dead victim's stepsThisTick");
                    helper.assertValueEqual(rec[0].phase(0), repeat(0, ticks), "dead victim's phase");
                    helper.assertValueEqual(rec[0].steps(1), repeat(4, ticks), "living player's Player.tick runs per tick");
                    helper.assertValueEqual(deaths(victim), 1, "LivingDeathEvents of the victim");
                }))
                .thenExecute(rig.fx::cleanup)
                .thenSucceed();
    }

    /** {@code LivingDeathEvent}s per watched player. */
    private static final Map<Entity, int[]> DEATHS = new IdentityHashMap<>();
    private static boolean deathListener;

    private static void countDeaths(ServerPlayer player) {
        if (!deathListener) {
            deathListener = true;
            NeoForge.EVENT_BUS.addListener(LivingDeathEvent.class, e -> {
                int[] c = DEATHS.get(e.getEntity());
                if (c != null) {
                    c[0]++;
                }
            });
        }
        DEATHS.put(player, new int[1]);
    }

    private static int deaths(ServerPlayer player) {
        int[] c = DEATHS.get(player);
        return c == null ? 0 : c[0];
    }

    // ------------------------------------------------------------------------------------------------------------
    // One decision per tick in any level

    /**
     * At 1/4x on a 0-step tick, the subject moved to the nether between its level and connection paths still takes the
     * decided 0 steps, and its counter does not change.
     */
    @GameTest(template = "empty", batch = "localfieldtime_player_level_change", timeoutTicks = 400)
    public static void levelChangeBetweenThePathsKeepsTheTicksDecision(GameTestHelper helper) {
        Rig rig = new Rig(helper);
        ServerPlayer owner = rig.player("lt-owner", true, rig.ownerFeet(), Layout.FLOOR);
        ServerPlayer subject = rig.player("lt-subject", false, rig.subjectFeet(), Layout.FLOOR);
        ServerLevel nether = rig.level().getServer().getLevel(Level.NETHER);
        // decided, Player.tick runs at the snapshot, counter at the snapshot, runs that tick, counter change, in nether
        int[] rec = {-1, 0, 0, -1, 0, 0};
        helper.startSequence()
                .thenWaitUntil(() -> rig.assertReady(owner, subject))
                .thenExecute(rig.fx.step(() -> rig.fx.activate(owner, QUARTER)))
                .thenIdle(6)
                .thenExecute(rig.fx.step(() -> {
                    helper.assertTrue(nether != null && nether != rig.level(), "the nether must be another level");
                    TickProbe.everyLevelTick(rig.level(), false, () -> {
                        // LevelTickEvent.Pre at normal priority: after this tick's snapshot.
                        if (PlayerStepper.stepsThisTick(subject) != 0) {
                            return false;
                        }
                        rec[0] = 0;
                        rec[1] = PlayerProbe.steps(subject);
                        rec[2] = subject.tickCount;
                        TickProbe.everyLevelTick(nether, true, () -> {
                            Vec3 at = subject.position();
                            subject.teleportTo(nether, at.x, 100.0, at.z, Set.of(), 0.0F, 0.0F, true);
                            ConnectionDriver.afterEachServerTick(() -> {
                                rec[3] = PlayerProbe.steps(subject) - rec[1];
                                rec[4] = subject.tickCount - rec[2];
                                rec[5] = subject.level() == nether ? 1 : 0;
                                rig.place(subject, rig.subjectFeet());
                                return true;
                            });
                            return true;
                        });
                        return true;
                    });
                }))
                .thenWaitUntil(() -> helper.assertTrue(rec[3] >= 0, "waiting for the level change"))
                .thenExecute(rig.fx.step(() -> {
                    rig.assertNoErrors();
                    helper.assertValueEqual(rec[5], 1, "the subject was in the nether at its connection path");
                    helper.assertValueEqual(rec[3], rec[0], "Player.tick runs in the tick decided " + rec[0]);
                    helper.assertValueEqual(rec[4], rec[3], "tickCount change from the snapshot in that tick");
                    helper.assertTrue(subject.level() == rig.level(), "the subject is back in the test level");
                }))
                .thenExecute(rig.fx::cleanup)
                .thenSucceed();
    }

    // ------------------------------------------------------------------------------------------------------------
    // The tick counter when another mod cancels the level path

    @GameTest(template = "empty", batch = "localfieldtime_player_cancelled_fast", timeoutTicks = 400)
    public static void counterFollowsStepsWhenTheLevelPathIsCancelledAtFourTimes(GameTestHelper helper) {
        cancelledLevelPath(helper, FAST);
    }

    @GameTest(template = "empty", batch = "localfieldtime_player_cancelled_quarter", timeoutTicks = 400)
    public static void counterFollowsStepsWhenTheLevelPathIsCancelledAtQuarterRate(GameTestHelper helper) {
        cancelledLevelPath(helper, QUARTER);
    }

    /**
     * With the level-path tick cancelled for 20 ticks (after vanilla incremented the counter), the counter changes by
     * exactly the {@code Player.tick} runs, 20 * rate / 4, and the mining clock does not move.
     */
    private static void cancelledLevelPath(GameTestHelper helper, int rate) {
        Rig rig = new Rig(helper);
        ServerPlayer subject = rig.player("lt-subject", true, rig.subjectFeet(), Layout.FLOOR);
        int window = 20;
        // Player.tick runs, counter, mining clock at the start; their changes over the window; ticks taken
        int[] rec = {0, 0, 0, -1, 0, 0, -1};
        rig.fx.onCleanup(() -> CANCELLED_LEVEL_PATH.remove(subject));
        helper.startSequence()
                .thenWaitUntil(() -> rig.assertReady(subject))
                .thenExecute(rig.fx.step(() -> rig.fx.activate(subject, rate)))
                .thenIdle(2)
                .thenExecute(rig.fx.step(() -> ConnectionDriver.afterEachServerTick(() -> {
                    if (rec[6] < 0) {
                        rec[0] = PlayerProbe.steps(subject);
                        rec[1] = subject.tickCount;
                        rec[2] = PlayerProbe.gameTicks(subject);
                        cancelLevelPath(subject);
                        rec[6] = 0;
                        return false;
                    }
                    if (++rec[6] < window) {
                        return false;
                    }
                    CANCELLED_LEVEL_PATH.remove(subject);
                    rec[4] = subject.tickCount - rec[1];
                    rec[5] = PlayerProbe.gameTicks(subject) - rec[2];
                    rec[3] = PlayerProbe.steps(subject) - rec[0];
                    return true;
                })))
                .thenWaitUntil(() -> helper.assertTrue(rec[3] >= 0, "waiting for " + window + " server ticks"))
                .thenExecute(rig.fx.step(() -> {
                    rig.assertNoErrors();
                    helper.assertValueEqual(rec[5], 0, "mining clock ticks while the level path is cancelled");
                    helper.assertValueEqual(rec[3], window * rate / 4, "Player.tick runs in the window");
                    helper.assertValueEqual(rec[4], rec[3], "tickCount change over the window");
                }))
                .thenExecute(rig.fx::cleanup)
                .thenSucceed();
    }

    /** Players whose {@code EntityTickEvent.Pre} is cancelled (as another mod might). */
    private static final Set<Entity> CANCELLED_LEVEL_PATH = Collections.newSetFromMap(new IdentityHashMap<>());
    private static boolean cancelListener;

    private static void cancelLevelPath(ServerPlayer player) {
        if (!cancelListener) {
            cancelListener = true;
            NeoForge.EVENT_BUS.addListener(EntityTickEvent.Pre.class, e -> {
                if (!CANCELLED_LEVEL_PATH.isEmpty() && CANCELLED_LEVEL_PATH.contains(e.getEntity())) {
                    e.setCanceled(true);
                }
            });
        }
        CANCELLED_LEVEL_PATH.add(player);
    }

    // ------------------------------------------------------------------------------------------------------------
    // Eligibility rechecked at the first use of the decision

    @GameTest(template = "empty", batch = "localfieldtime_player_recheck_fast", timeoutTicks = 400)
    public static void mountOrSpectatorAfterTheSnapshotIsOrdinaryAtFourTimes(GameTestHelper helper) {
        eligibilityRecheck(helper, FAST);
    }

    @GameTest(template = "empty", batch = "localfieldtime_player_recheck_quarter", timeoutTicks = 400)
    public static void mountOrSpectatorAfterTheSnapshotIsOrdinaryAtQuarterRate(GameTestHelper helper) {
        eligibilityRecheck(helper, QUARTER);
    }

    /**
     * Made a pig's passenger, or later a spectator, after the snapshot of a tick not deciding one step: that tick it
     * takes exactly one step on each path (counter +1) and its stored phase is unchanged.
     */
    private static void eligibilityRecheck(GameTestHelper helper, int rate) {
        Rig rig = new Rig(helper);
        ServerPlayer owner = rig.player("lt-owner", true, rig.ownerFeet(), Layout.FLOOR);
        ServerPlayer subject = rig.player("lt-subject", false, rig.subjectFeet(), Layout.FLOOR);
        Pig[] pig = new Pig[1];
        int[][] res = new int[2][];
        helper.startSequence()
                .thenWaitUntil(() -> rig.assertReady(owner, subject))
                .thenExecute(rig.fx.step(() -> {
                    pig[0] = rig.pig(rig.subjectFeet().east(2));
                    rig.fx.activate(owner, rate);
                }))
                .thenIdle(4)
                .thenExecute(rig.fx.step(() -> armRecheck(rig, subject, res, 0,
                        s -> s.startRiding(pig[0], true, true))))
                .thenWaitUntil(() -> helper.assertTrue(res[0] != null, "waiting for the mounted tick"))
                .thenExecute(rig.fx.step(() -> {
                    helper.assertTrue(subject.getVehicle() == pig[0], "the subject rode the pig");
                    subject.stopRiding();
                    rig.place(subject, rig.subjectFeet());
                }))
                .thenIdle(4)
                .thenExecute(rig.fx.step(() -> armRecheck(rig, subject, res, 1, s -> s.setGameMode(GameType.SPECTATOR))))
                .thenWaitUntil(() -> helper.assertTrue(res[1] != null, "waiting for the spectator tick"))
                .thenExecute(rig.fx.step(() -> {
                    subject.setGameMode(GameType.SURVIVAL);
                    rig.assertNoErrors();
                    String[] what = {"made a passenger", "made a spectator"};
                    for (int i = 0; i < 2; i++) {
                        int[] r = res[i];
                        helper.assertTrue(r[0] != 1, what[i] + ": the tick's preview must not be one step: " + r[0]);
                        helper.assertValueEqual(r[3], 1, what[i] + " after the snapshot (preview " + r[0]
                                + "): Player.tick runs that tick");
                        helper.assertValueEqual(r[4], 1, what[i] + ": mining clock ticks on the level path");
                        helper.assertValueEqual(r[5], 1, what[i] + ": tickCount change");
                        helper.assertValueEqual(r[2], r[1], what[i] + ": stored phase at the end of the tick");
                    }
                }))
                .thenExecute(rig.fx::cleanup)
                .thenSucceed();
    }

    /**
     * From the next {@code LevelTickEvent.Pre} (after the snapshot, before the entity loop) whose decision for
     * {@code subject} is not one step: applies {@code change} and records into {@code res[i]} the preview steps, the
     * phase before and after the tick, and that tick's {@code Player.tick} runs, mining clock ticks and counter change.
     */
    private static void armRecheck(Rig rig, ServerPlayer subject, int[][] res, int i, Consumer<ServerPlayer> change) {
        TickProbe.everyLevelTick(rig.level(), false, () -> {
            int preview = PlayerStepper.stepsThisTick(subject);
            if (preview == 1) {
                return false;
            }
            int[] r = {preview, PlayerStepper.phaseOf(subject), 0, PlayerProbe.steps(subject), PlayerProbe.gameTicks(subject),
                    subject.tickCount};
            change.accept(subject);
            ConnectionDriver.afterEachServerTick(() -> {
                res[i] = new int[] {r[0], r[1], PlayerStepper.phaseOf(subject), PlayerProbe.steps(subject) - r[3],
                        PlayerProbe.gameTicks(subject) - r[4], subject.tickCount - r[5]};
                return true;
            });
            return true;
        });
    }

    // ------------------------------------------------------------------------------------------------------------
    // Leaving every field while frozen drops the phase

    /**
     * At 1/4x, with a non-zero phase, the server is frozen; the subject is moved out of every field for 3 frozen ticks
     * and back in for one more, then the server is unfrozen. The phase must be 0 by then, and the next 4 ticks must
     * follow the clock from phase 0 (0, 0, 0, 1).
     */
    @GameTest(template = "empty", batch = "localfieldtime_player_freeze_exit", timeoutTicks = 400)
    public static void leavingEveryFieldWhileFrozenDropsThePhase(GameTestHelper helper) {
        Rig rig = new Rig(helper);
        ServerPlayer owner = rig.player("lt-owner", true, rig.ownerFeet(), Layout.FLOOR);
        ServerPlayer b = rig.player("lt-b", false, rig.subjectFeet(), Layout.FLOOR);
        BlockPos outside = rig.subjectFeet().west(ServerConfig.radius() + 10);
        rig.floor(outside);
        PerTick[] after = new PerTick[1];
        int[] phases = {-1, -1, -1}; // first frozen tick, last frozen tick outside, frozen tick back inside
        helper.startSequence()
                .thenWaitUntil(() -> {
                    rig.assertReady(owner, b);
                    rig.fx.assertPositionsTicking(Vec3.atBottomCenterOf(outside));
                })
                .thenExecute(rig.fx.step(() -> rig.fx.activate(owner, QUARTER)))
                .thenWaitUntil(() -> helper.assertTrue(PlayerStepper.phaseOf(b) == 2, "waiting for phase 2"))
                .thenExecute(rig.fx.step(() -> {
                    rig.fx.freeze();
                    int[] k = {0};
                    ConnectionDriver.afterEachServerTick(() -> {
                        k[0]++;
                        if (k[0] == 1) {
                            phases[0] = PlayerStepper.phaseOf(b);
                            rig.place(b, outside);
                        } else if (k[0] == 4) {
                            phases[1] = PlayerStepper.phaseOf(b);
                            rig.place(b, rig.subjectFeet());
                        } else if (k[0] == 5) {
                            phases[2] = PlayerStepper.phaseOf(b);
                            rig.fx.unfreezeNow();
                            after[0] = PerTick.start(rig, 4, b);
                            return true;
                        }
                        return false;
                    });
                }))
                .thenWaitUntil(() -> PerTick.assertDone(helper, after[0]))
                .thenExecute(rig.fx.step(() -> {
                    rig.assertNoErrors();
                    helper.assertTrue(phases[0] != 0, "the phase held while frozen inside the field must not be 0");
                    helper.assertValueEqual(phases[1], 0, "phase after 3 frozen ticks outside every field (held "
                            + phases[0] + ")");
                    helper.assertValueEqual(phases[2], 0, "phase after a frozen tick back inside");
                    helper.assertValueEqual(after[0].steps(0), expectedSteps(0, QUARTER, 4),
                            "steps per tick after unfreezing, from phase 0");
                }))
                .thenExecute(rig.fx::cleanup)
                .thenSucceed();
    }

    // ------------------------------------------------------------------------------------------------------------
    // Position between steps

    /**
     * The server's own {@code travel} moves a server player in every {@code Player.tick}; the connection tick puts it
     * back afterwards. A player standing in mid-air at 4x must start every one of its 4 steps per tick at that same
     * position (while the server-side fall speed it accumulates shows the moves really happen).
     */
    @GameTest(template = "empty", batch = "localfieldtime_player_position", timeoutTicks = 400)
    public static void everyStepStartsFromTheRestoredPosition(GameTestHelper helper) {
        Rig rig = new Rig(helper);
        ServerPlayer subject = rig.player("lt-subject", true, rig.subjectFeet(), Layout.NONE);
        int steps = 20;
        PlayerProbe.Trace[] trace = new PlayerProbe.Trace[1];
        List<String> starts = new ArrayList<>();
        double[] fall = {0.0};
        helper.startSequence()
                .thenWaitUntil(() -> rig.assertReady(subject))
                .thenExecute(rig.fx.step(() -> rig.fx.activate(subject, FAST)))
                .thenIdle(2)
                .thenExecute(rig.fx.step(() -> trace[0] = PlayerProbe.trace(subject, steps, p -> "", (p, step) -> {
                    starts.add(p.getX() + "," + p.getY() + "," + p.getZ());
                    fall[0] = Math.min(fall[0], p.getDeltaMovement().y);
                })))
                .thenWaitUntil(() -> rig.assertTracesDone(trace))
                .thenExecute(rig.fx.step(() -> {
                    rig.assertNoErrors();
                    Vec3 at = Vec3.atBottomCenterOf(rig.subjectFeet());
                    String expected = at.x + "," + at.y + "," + at.z;
                    helper.assertValueEqual(starts, repeat(expected, steps), "position at the start of each step");
                    helper.assertTrue(fall[0] < -0.1, "server-side fall speed " + fall[0] + ": no movement happened");
                }))
                .thenExecute(rig.fx::cleanup)
                .thenSucceed();
    }

    // ------------------------------------------------------------------------------------------------------------
    // Living steps interleaved with the level's rounds

    /**
     * At 4x the order of living steps P, level-path items L and pigs A (joined before the player) and B (after) is
     * {@code A1 L B1 P A2 L B2 P A3 L B3 P A4 L B4 P}: living step k before round k + 1, each L at the player's own
     * place. The control gives vanilla's {@code A1 L B1 P}.
     */
    @GameTest(template = "empty", batch = "localfieldtime_player_living_order", timeoutTicks = 400)
    public static void livingStepsInterleaveWithEntityRounds(GameTestHelper helper) {
        Rig rig = new Rig(helper);
        ServerPlayer[] both = new ServerPlayer[2];
        Pig[] before = new Pig[2];
        Pig[] after = new Pig[2];
        List<List<String>> seq = List.of(new ArrayList<>(), new ArrayList<>());
        boolean[] recording = {false, false};
        rig.fx.onCleanup(() -> PlayerStepper.setLevelItemObserver(null));
        helper.startSequence()
                .thenWaitUntil(() -> rig.assertReadyAt(Vec3.atBottomCenterOf(rig.subjectFeet()),
                        Vec3.atBottomCenterOf(rig.controlFeet())))
                .thenExecute(rig.fx.step(() -> {
                    // Pig A joins the level before the player, so vanilla's entity loop visits it first.
                    before[0] = rig.pig(rig.subjectFeet().south(2));
                    before[1] = rig.pig(rig.controlFeet().south(2));
                }))
                .thenIdle(1)
                .thenExecute(rig.fx.step(() -> {
                    both[0] = rig.player("lt-subject", true, rig.subjectFeet(), Layout.FLOOR);
                    both[1] = rig.player("lt-control", false, rig.controlFeet(), Layout.FLOOR);
                }))
                .thenWaitUntil(() -> rig.fx.assertEntityTicking(both[0], both[1], before[0], before[1]))
                .thenExecute(rig.fx.step(() -> {
                    after[0] = rig.pig(rig.subjectFeet().north(2)); // pig B: after the player
                    after[1] = rig.pig(rig.controlFeet().north(2));
                    rig.fx.activate(both[0], FAST);
                }))
                .thenIdle(3)
                .thenExecute(rig.fx.step(() -> {
                    helper.assertValueEqual(PlayerStepper.stepsThisTick(both[0]), 4, "subject's steps");
                    recording[0] = true;
                    for (int i = 0; i < 2; i++) {
                        List<String> out = seq.get(i);
                        TickProbe.everyDispatch(before[i], round -> {
                            if (recording[0]) {
                                out.add("A" + round);
                            }
                            return recording[1];
                        });
                        TickProbe.everyDispatch(after[i], round -> {
                            if (recording[0]) {
                                out.add("B" + round);
                            }
                            return recording[1];
                        });
                        // L_1: vanilla's level path (its entity tick); L_k, k >= 2: the rounds' level-path items.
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
                        if (recording[0] && p == both[0]) {
                            seq.get(0).add("L");
                        }
                    });
                    ConnectionDriver.afterEachServerTick(() -> {
                        recording[0] = false;
                        recording[1] = true;
                        return true;
                    });
                }))
                .thenWaitUntil(() -> helper.assertTrue(recording[1], "waiting for the recorded tick"))
                .thenExecute(rig.fx.step(() -> {
                    PlayerStepper.setLevelItemObserver(null);
                    rig.assertNoErrors();
                    helper.assertValueEqual(seq.get(1), List.of("A1", "L", "B1", "P"),
                            "control outside every field (vanilla's order: pig A, the player, pig B, the living step)");
                    helper.assertValueEqual(seq.get(0), List.of("A1", "L", "B1", "P", "A2", "L", "B2", "P", "A3", "L",
                            "B3", "P", "A4", "L", "B4", "P"),
                            "subject at 4x: each round's level-path item at the player's place among the entities");
                }))
                .thenExecute(rig.fx::cleanup)
                .thenSucceed();
    }

    /**
     * A shield raised between ticks at 8x: a pig in the field checks whether its attack is blocked in each of the next
     * tick's 8 rounds (vanilla blocks after 5 use ticks). Round 4 is not blocked, round 6 is, matching the control's
     * answers over 8 server ticks.
     */
    @GameTest(template = "empty", batch = "localfieldtime_player_shield_eight", timeoutTicks = 400)
    public static void shieldBlocksFromTheSixthStepAtEightTimes(GameTestHelper helper) {
        Rig rig = new Rig(helper);
        ServerPlayer subject = rig.player("lt-subject", true, rig.subjectFeet(), Layout.FLOOR);
        ServerPlayer control = rig.player("lt-control", false, rig.controlFeet(), Layout.FLOOR);
        ServerPlayer[] both = {subject, control};
        Pig[] pigs = new Pig[2];
        List<List<String>> seen = List.of(new ArrayList<>(), new ArrayList<>());
        helper.startSequence()
                .thenWaitUntil(() -> rig.assertReady(subject, control))
                .thenExecute(rig.fx.step(() -> {
                    pigs[0] = rig.pig(rig.subjectFeet().south(2));
                    pigs[1] = rig.pig(rig.controlFeet().south(2));
                    for (ServerPlayer p : both) {
                        p.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.SHIELD));
                    }
                    rig.fx.activate(subject, EIGHT);
                }))
                .thenIdle(3)
                .thenExecute(rig.fx.step(() -> {
                    helper.assertValueEqual(PlayerStepper.stepsThisTick(subject), 8, "subject's steps");
                    for (ServerPlayer p : both) {
                        p.startUsingItem(InteractionHand.OFF_HAND); // as the use-item packet does, between ticks
                        helper.assertTrue(p.isUsingItem(), "raising the shield");
                    }
                    for (int i = 0; i < 2; i++) {
                        ServerPlayer p = both[i];
                        Pig pig = pigs[i];
                        List<String> out = seen.get(i);
                        TickProbe.everyDispatch(pig, round -> {
                            out.add(p.getTicksUsingItem() + ":" + blocks(p, p.damageSources().mobAttack(pig)));
                            return out.size() >= 8;
                        });
                    }
                }))
                .thenWaitUntil(() -> helper.assertTrue(seen.get(1).size() >= 8, "waiting for 8 control ticks"))
                .thenExecute(rig.fx.step(() -> {
                    rig.assertNoErrors();
                    List<String> s = seen.get(0);
                    helper.assertValueEqual(s, seen.get(1), "use ticks and blocking per step (subject in one 8x tick"
                            + " vs control over 8 ticks)");
                    helper.assertValueEqual(s.get(3), "3:false", "a hit on step four is not blocked");
                    helper.assertValueEqual(s.get(5), "5:true", "a hit on step six is blocked");
                }))
                .thenExecute(rig.fx::cleanup)
                .thenSucceed();
    }

    /**
     * Immunity timer set to 13, attacker pig after the player in entity order: in rounds 1 to 3 of a 4x tick it sees
     * 12, 11, 10 (the player's item already ran), and its round-3 hit is full (timer 20), as the control's.
     */
    @GameTest(template = "empty", batch = "localfieldtime_player_immunity_within_tick", timeoutTicks = 600)
    public static void hurtImmunityRunsOutWithinTheTickAtFourTimes(GameTestHelper helper) {
        immunity(helper, false, List.of("inv=12", "inv=11", "inv=10 hit: inv=20 hp=19.0"));
    }

    /**
     * The same with the attacker first in entity order: it sees 13, 12, 11, and its round-3 hit is partial (timer above
     * 10: only the damage above the last hurt is taken, timer unchanged), as the control's in its ticks 1 to 3.
     */
    @GameTest(template = "empty", batch = "localfieldtime_player_immunity_attacker_first", timeoutTicks = 600)
    public static void hurtImmunityFromAnAttackerBeforeThePlayer(GameTestHelper helper) {
        immunity(helper, true, List.of("inv=13", "inv=12", "inv=11 hit: inv=11 hp=19.0"));
    }

    private static void immunity(GameTestHelper helper, boolean attackerFirst, List<String> expected) {
        Rig rig = new Rig(helper);
        ServerPlayer[] both = new ServerPlayer[2];
        Pig[] pigs = new Pig[2];
        List<List<String>> seen = List.of(new ArrayList<>(), new ArrayList<>());
        Runnable spawnPigs = () -> {
            pigs[0] = rig.pig(rig.subjectFeet().south(2));
            pigs[1] = rig.pig(rig.controlFeet().south(2));
        };
        helper.startSequence()
                .thenWaitUntil(() -> rig.assertReadyAt(Vec3.atBottomCenterOf(rig.subjectFeet()),
                        Vec3.atBottomCenterOf(rig.controlFeet())))
                .thenExecute(rig.fx.step(() -> {
                    if (attackerFirst) {
                        spawnPigs.run(); // joins the level, and the entity tick list, before the players
                    }
                }))
                .thenIdle(1)
                .thenExecute(rig.fx.step(() -> {
                    both[0] = rig.player("lt-subject", true, rig.subjectFeet(), Layout.FLOOR);
                    both[1] = rig.player("lt-control", false, rig.controlFeet(), Layout.FLOOR);
                }))
                .thenWaitUntil(() -> rig.fx.assertEntityTicking(both[0], both[1]))
                .thenIdle(SETTLE_WAIT)
                .thenExecute(rig.fx.step(() -> {
                    if (!attackerFirst) {
                        spawnPigs.run();
                    }
                    rig.fx.activate(both[0], FAST);
                }))
                .thenIdle(3)
                .thenExecute(rig.fx.step(() -> {
                    helper.assertValueEqual(PlayerStepper.stepsThisTick(both[0]), 4, "subject's steps");
                    for (ServerPlayer p : both) {
                        p.invulnerableTime = 13;
                        p.setHealth(20.0F);
                    }
                    for (int i = 0; i < 2; i++) {
                        ServerPlayer p = both[i];
                        List<String> out = seen.get(i);
                        TickProbe.everyDispatch(pigs[i], round -> {
                            String entry = "inv=" + p.invulnerableTime;
                            if (out.size() == 2) {
                                p.hurtServer(p.level(), p.damageSources().generic(), 1.0F);
                                entry += " hit: inv=" + p.invulnerableTime + " hp=" + p.getHealth();
                            }
                            out.add(entry);
                            return out.size() >= 3;
                        });
                    }
                }))
                .thenWaitUntil(() -> helper.assertTrue(seen.get(1).size() >= 3, "waiting for 3 control ticks"))
                .thenExecute(rig.fx.step(() -> {
                    rig.assertNoErrors();
                    helper.assertValueEqual(seen.get(1), expected, "control: immunity seen by its pig in ticks 1-3"
                            + (attackerFirst ? " (pig before the player)" : " (pig after the player)"));
                    helper.assertValueEqual(seen.get(0), seen.get(1),
                            "immunity and health seen by the pig: subject's rounds 1-3 vs control's ticks 1-3");
                }))
                .thenExecute(rig.fx::cleanup)
                .thenSucceed();
    }

    /**
     * A tick scheduled 10 ahead in the first living step of a 4x tick (run at the start of round 2) belongs to local
     * step 1: after the rebase it is 7 away, as the control's after its steps 2 to 4; shifted as round 2 it would be 8.
     */
    @GameTest(template = "empty", batch = "localfieldtime_player_living_schedule", timeoutTicks = 400)
    public static void tickScheduledInALivingStepBelongsToItsStep(GameTestHelper helper) {
        Rig rig = new Rig(helper);
        ServerPlayer subject = rig.player("lt-subject", true, rig.subjectFeet(), Layout.FLOOR);
        ServerPlayer control = rig.player("lt-control", false, rig.controlFeet(), Layout.FLOOR);
        ServerPlayer[] both = {subject, control};
        BlockPos[] at = {rig.subjectFeet().above(2), rig.controlFeet().above(2)};
        long[] scheduledAt = {Long.MIN_VALUE, Long.MIN_VALUE};
        long[] remaining = {Long.MIN_VALUE, Long.MIN_VALUE};
        boolean[] done = {false};
        helper.startSequence()
                .thenWaitUntil(() -> rig.assertReady(subject, control))
                .thenExecute(rig.fx.step(() -> rig.fx.activate(subject, FAST)))
                .thenIdle(3)
                .thenExecute(rig.fx.step(() -> {
                    helper.assertValueEqual(PlayerStepper.stepsThisTick(subject), 4, "subject's steps");
                    helper.assertTrue(rig.fx.index().resolveBlock(at[0].getX(), at[0].getY(), at[0].getZ()) != null,
                            "the subject's entry must be inside the field");
                    for (int i = 0; i < 2; i++) {
                        int side = i;
                        PlayerProbe.trace(both[i], 1, p -> "", (p, step) -> {
                            scheduledAt[side] = p.level().getGameTime();
                            p.level().scheduleTick(at[side], Blocks.STONE, 10); // air there: the tick does nothing
                        });
                    }
                    ConnectionDriver.afterEachServerTick(() -> {
                        // The end of the server tick of both first steps: the subject's level tick has rebased.
                        for (int i = 0; i < 2; i++) {
                            long trigger = triggerOf(rig.level(), at[i]);
                            remaining[i] = trigger - rig.level().getGameTime();
                        }
                        done[0] = true;
                        return true;
                    });
                }))
                .thenWaitUntil(() -> helper.assertTrue(done[0], "waiting for the tick"))
                .thenExecute(rig.fx.step(() -> {
                    rig.assertNoErrors();
                    helper.assertTrue(scheduledAt[0] != Long.MIN_VALUE && scheduledAt[1] != Long.MIN_VALUE,
                            "both scheduled in the recorded tick");
                    helper.assertValueEqual(remaining[1], 10L, "control: 10 ticks after its step 1");
                    long controlAfterStep4 = remaining[1] - 3; // its steps 2, 3 and 4 are the next three ticks
                    helper.assertValueEqual(remaining[0], controlAfterStep4,
                            "subject after its 4-step tick vs control after its step 4");
                }))
                .thenExecute(rig.fx::cleanup)
                .thenSucceed();
    }

    /** The trigger tick of the stone tick scheduled at {@code pos}; fails the test if there is none. */
    @SuppressWarnings("unchecked")
    private static long triggerOf(ServerLevel level, BlockPos pos) {
        localfieldtime.step.world.TickQueueView<Block> queue =
                (localfieldtime.step.world.TickQueueView<Block>) (Object) level.getBlockTicks();
        net.minecraft.world.ticks.LevelChunkTicks<Block> container =
                queue.localfieldtime$containers().get(net.minecraft.world.level.ChunkPos.pack(pos));
        if (container == null) {
            throw new IllegalStateException("no tick container at " + pos);
        }
        return container.getAll()
                .filter(t -> t.pos().equals(pos) && t.type() == Blocks.STONE)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("no scheduled tick at " + pos))
                .triggerTick();
    }

    // ------------------------------------------------------------------------------------------------------------
    // Shared comparison

    /**
     * Owner 4 blocks from the subject, control outside; leaves the players alone for a while, turns the
     * field on, runs {@code prepare} on both players, waits 10 ticks, runs {@code setup} on both between two server
     * ticks and then traces {@code steps} local steps of each. The sample lists must be identical.
     */
    private static void compare(GameTestHelper helper, int rate, Layout layout, int steps, Consumer<ServerPlayer> prepare,
            Consumer<ServerPlayer> setup, Function<ServerPlayer, String> sampler, PlayerProbe.BeforeStep before,
            Consumer<PlayerProbe.Trace> checkControl) {
        Rig rig = new Rig(helper);
        ServerPlayer owner = rig.player("lt-owner", true, rig.ownerFeet(), Layout.FLOOR);
        ServerPlayer subject = rig.player("lt-subject", false, rig.subjectFeet(), layout);
        ServerPlayer control = rig.player("lt-control", false, rig.controlFeet(), layout);
        PlayerProbe.Trace[] traces = new PlayerProbe.Trace[2];
        helper.startSequence()
                .thenWaitUntil(() -> rig.assertReady(owner, subject, control))
                .thenIdle(SETTLE_WAIT)
                .thenExecute(rig.fx.step(() -> {
                    rig.fx.activate(owner, rate);
                    if (prepare != null) {
                        prepare.accept(subject);
                        prepare.accept(control);
                    }
                }))
                .thenIdle(10)
                .thenExecute(rig.fx.step(() -> {
                    helper.assertTrue(rig.fx.index().resolve(subject.getX(), subject.getY(), subject.getZ()) != null,
                            "the subject must be inside the field");
                    helper.assertTrue(rig.fx.index().resolve(control.getX(), control.getY(), control.getZ()) == null,
                            "the control must be outside the field");
                    setup.accept(subject);
                    setup.accept(control);
                    traces[0] = PlayerProbe.trace(subject, steps, sampler, before);
                    traces[1] = PlayerProbe.trace(control, steps, sampler, before);
                }))
                .thenWaitUntil(() -> rig.assertTracesDone(traces))
                .thenExecute(rig.fx.step(() -> {
                    rig.assertNoErrors();
                    assertSameSamples(helper, traces[0], traces[1], "subject at " + rate + " quarters vs control");
                    checkControl.accept(traces[1]);
                }))
                .thenExecute(rig.fx::cleanup)
                .thenSucceed();
    }

    private static void assertSameSamples(GameTestHelper helper, PlayerProbe.Trace subject, PlayerProbe.Trace control,
            String what) {
        List<String> a = subject.samples;
        List<String> b = control.samples;
        helper.assertValueEqual(a.size(), b.size(), what + ": samples");
        for (int i = 0; i < a.size(); i++) {
            if (!a.get(i).equals(b.get(i))) {
                helper.fail(what + ": first difference after local step " + (i + 1) + ": subject [" + a.get(i)
                        + "], control [" + b.get(i) + "]");
            }
        }
    }

    /**
     * Whether {@code p}'s raised item blocks {@code source}: the decision of {@code LivingEntity.applyItemBlocking}
     * (use delay, direction, damage type), without its side effects.
     */
    private static boolean blocks(ServerPlayer p, DamageSource source) {
        ItemStack item = p.getItemBlockingWith();
        BlocksAttacks blocking = item == null ? null : item.get(DataComponents.BLOCKS_ATTACKS);
        if (blocking == null) {
            return false;
        }
        Vec3 from = source.getSourcePosition();
        double angle = Math.PI;
        if (from != null) {
            Vec3 to = from.subtract(p.position());
            angle = Math.acos(new Vec3(to.x, 0.0, to.z).normalize().dot(p.calculateViewVector(0.0F, p.getYHeadRot())));
        }
        return blocking.resolveBlockedDamage(source, 1.0F, angle) > 0.0F;
    }

    private static int firstIndexContaining(List<String> samples, String part) {
        for (int i = 0; i < samples.size(); i++) {
            if (samples.get(i).contains(part)) {
                return i;
            }
        }
        return -1;
    }

    /** Steps per tick of a clock starting at {@code phase} with {@code rate} quarters, for {@code ticks} ticks. */
    static List<Integer> expectedSteps(int phase, int rate, int ticks) {
        List<Integer> out = new ArrayList<>();
        int p = phase;
        for (int i = 0; i < ticks; i++) {
            out.add(StepClock.steps(p, rate));
            p = StepClock.nextPhase(p, rate);
        }
        return out;
    }

    static <T> List<T> repeat(T value, int n) {
        List<T> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            out.add(value);
        }
        return out;
    }

    private static int sum(List<Integer> values) {
        int s = 0;
        for (int v : values) {
            s += v;
        }
        return s;
    }

    // ------------------------------------------------------------------------------------------------------------
    // Scene and players

    enum Layout {
        /** Nothing: the player stands in the air. */
        NONE,
        /** A 3x3 stone floor. */
        FLOOR,
        /** A 3x3 stone floor and a glass roof 3 blocks above the feet (no rain). */
        ROOFED,
        /** A glass tank, 3x3x3 water, the player at the bottom centre. */
        TANK,
        /** A 7x7 stone floor and a pumpkin east of the player at feet level. */
        MINING
    }

    /** One test's scene: fixture, base position, created players and every block changed. */
    static final class Rig {
        final GameTestHelper helper;
        final TestFixture fx;
        final BlockPos base;
        private final Map<BlockPos, BlockState> saved = new LinkedHashMap<>();
        private final Map<ServerPlayer, ConnectionDriver.Driven> driven = new IdentityHashMap<>();

        Rig(GameTestHelper helper) {
            this.helper = helper;
            this.fx = new TestFixture(helper);
            this.base = helper.absolutePos(BlockPos.ZERO).above(40);
            fx.onCleanup(this::restore);
            // Everything a test touches: on the subject's side out to "outside" (radius + 10 west, its floor) and the
            // mounted tests' track (8 east); on the control's side its floor, tank, track and pigs (at most 8 away).
            fx.forceChunksAround(Vec3.atCenterOf(base), ServerConfig.radius() + 12);
            fx.forceChunksAround(Vec3.atCenterOf(controlOf(base)), 12);
            ConnectionDriver.takeError();
            PlayerProbe.takeError();
        }

        ServerLevel level() {
            return helper.getLevel();
        }

        BlockPos subjectFeet() {
            return base;
        }

        BlockPos ownerFeet() {
            return base.south(4);
        }

        BlockPos controlFeet() {
            return controlOf(base);
        }

        BlockPos controlOf(BlockPos subjectSide) {
            return subjectSide.east(48);
        }

        /**
         * A survival mock player placed through the real player list at the centre of {@code feet} on the given
         * layout, watched by {@link PlayerProbe} and driven by {@link ConnectionDriver}.
         */
        ServerPlayer player(String name, boolean operator, BlockPos feet, Layout layout) {
            build(feet, layout);
            ServerLevel level = level();
            CommonListenerCookie cookie = TestFixture.cookie(name);
            ServerPlayer p = fx.join(
                    new ServerPlayer(level.getServer(), level, cookie.gameProfile(), cookie.clientInformation()), cookie,
                    operator);
            p.setGameMode(GameType.SURVIVAL);
            place(p, feet);
            PlayerProbe.watch(p);
            driven.put(p, ConnectionDriver.drive(p));
            return p;
        }

        /**
         * The rig's first wait: the whole forced area (both sides, every pig and destination a test uses) ticks,
         * and the players stand in it.
         */
        void assertReady(Entity... players) {
            fx.assertFootprintTicking();
            fx.assertEntityTicking(players);
        }

        /** {@link #assertReady} before any player exists: the forced area ticks, positions included. */
        void assertReadyAt(Vec3... positions) {
            fx.assertFootprintTicking();
            fx.assertPositionsTicking(positions);
        }

        ConnectionDriver.Driven driven(ServerPlayer p) {
            return driven.get(p);
        }

        /** A still, silent, invulnerable pig standing at {@code feet} (on the player's floor). */
        Pig pig(BlockPos feet) {
            return fx.stillPig(Vec3.atBottomCenterOf(feet));
        }

        void place(ServerPlayer p, BlockPos feet) {
            Vec3 at = Vec3.atBottomCenterOf(feet);
            p.teleportTo(level(), at.x, at.y, at.z, Set.of(), 0.0F, 0.0F, true);
            p.setDeltaMovement(Vec3.ZERO);
        }

        void build(BlockPos feet, Layout layout) {
            switch (layout) {
                case NONE -> {
                }
                case FLOOR -> floor(feet);
                case ROOFED -> {
                    floor(feet);
                    set(feet.above(3), Blocks.GLASS.defaultBlockState());
                }
                case MINING -> {
                    floor(feet, 3); // wide, so the dropped pumpkin cannot roll off
                    set(feet.east(), Blocks.PUMPKIN.defaultBlockState());
                }
                case TANK -> {
                    for (int x = -2; x <= 2; x++) {
                        for (int z = -2; z <= 2; z++) {
                            set(feet.offset(x, -1, z), Blocks.GLASS.defaultBlockState());
                            boolean wall = Math.abs(x) == 2 || Math.abs(z) == 2;
                            for (int y = 0; y <= 2; y++) {
                                set(feet.offset(x, y, z),
                                        wall ? Blocks.GLASS.defaultBlockState() : Blocks.WATER.defaultBlockState());
                            }
                        }
                    }
                }
            }
        }

        void floor(BlockPos feet) {
            floor(feet, 1);
        }

        void floor(BlockPos feet, int half) {
            for (int x = -half; x <= half; x++) {
                for (int z = -half; z <= half; z++) {
                    set(feet.offset(x, -1, z), Blocks.STONE.defaultBlockState());
                }
            }
        }

        void set(BlockPos pos, BlockState state) {
            BlockPos key = pos.immutable();
            saved.putIfAbsent(key, level().getBlockState(key));
            level().setBlock(key, state, Block.UPDATE_ALL);
        }

        private void restore() {
            for (ServerPlayer p : driven.keySet()) {
                ConnectionDriver.stop(p);
                PlayerProbe.unwatch(p);
            }
            driven.clear();
            List<Map.Entry<BlockPos, BlockState>> entries = new ArrayList<>(saved.entrySet());
            for (int i = entries.size() - 1; i >= 0; i--) { // water before its walls
                level().setBlock(entries.get(i).getKey(), entries.get(i).getValue(), Block.UPDATE_ALL);
            }
            saved.clear();
            for (ItemEntity e : level().getEntitiesOfClass(ItemEntity.class,
                    new AABB(base).inflate(60, 10, 60).move(24, 0, 0))) {
                e.discard();
            }
        }

        void assertTracesDone(PlayerProbe.Trace[] traces) {
            for (PlayerProbe.Trace t : traces) {
                helper.assertTrue(t != null && t.done(), "waiting for local steps"
                        + (t == null ? "" : " (" + t.steps + "/" + t.limit + ")"));
            }
        }

        void assertNoErrors() {
            Throwable a = ConnectionDriver.takeError();
            Throwable b = PlayerProbe.takeError();
            Throwable c = TickProbe.takeError();
            helper.assertTrue(a == null && b == null && c == null,
                    "probe or driver error: " + (a != null ? a : b != null ? b : c));
        }
    }

    /**
     * Per server tick, from the tick after {@link #start}: for each player its {@code Player.tick} runs that tick,
     * {@link PlayerStepper#stepsThisTick} and {@link PlayerStepper#phaseOf} at the end of the tick, and the health
     * packets its connection tick sent.
     */
    static final class PerTick {
        final Rig rig;
        final ServerPlayer[] players;
        final int ticks;
        final int[] last;
        final List<List<Integer>> steps = new ArrayList<>();
        final List<List<Integer>> api = new ArrayList<>();
        final List<List<Integer>> phase = new ArrayList<>();
        final List<List<Integer>> health = new ArrayList<>();
        int taken;

        private PerTick(Rig rig, int ticks, ServerPlayer[] players) {
            this.rig = rig;
            this.players = players;
            this.ticks = ticks;
            this.last = new int[players.length];
            for (int i = 0; i < players.length; i++) {
                last[i] = PlayerProbe.steps(players[i]);
                steps.add(new ArrayList<>());
                api.add(new ArrayList<>());
                phase.add(new ArrayList<>());
                health.add(new ArrayList<>());
            }
        }

        static PerTick start(Rig rig, int ticks, ServerPlayer... players) {
            PerTick r = new PerTick(rig, ticks, players);
            ConnectionDriver.afterEachServerTick(r::take);
            return r;
        }

        private boolean take() {
            for (int i = 0; i < players.length; i++) {
                ServerPlayer p = players[i];
                int n = PlayerProbe.steps(p);
                steps.get(i).add(n - last[i]);
                last[i] = n;
                api.get(i).add(PlayerStepper.stepsThisTick(p));
                phase.get(i).add(PlayerStepper.phaseOf(p));
                ConnectionDriver.Driven d = rig.driven(p);
                List<Integer> h = d == null ? List.of() : d.healthPackets;
                health.get(i).add(h.isEmpty() ? -1 : h.get(h.size() - 1));
            }
            return ++taken >= ticks;
        }

        static void assertDone(GameTestHelper helper, PerTick r) {
            helper.assertTrue(r != null && r.taken >= r.ticks, "waiting for server ticks");
        }

        List<Integer> steps(int i) {
            return steps.get(i);
        }

        List<Integer> api(int i) {
            return api.get(i);
        }

        List<Integer> phase(int i) {
            return phase.get(i);
        }

        List<Integer> health(int i) {
            return health.get(i);
        }
    }
}
