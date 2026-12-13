package localtime.gametest;

import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import localtime.LocalTime;
import localtime.clock.StepClock;
import localtime.config.ServerConfig;
import localtime.field.ActivationResult;
import localtime.step.PlayerStepper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * GameTests for unit W3a: a player's server-side simulation on the local clock.
 *
 * <p><b>How the mock players are ticked.</b> A GameTest mock player's connection is not in the server's connection
 * list, so the server never runs its connection path ({@code ServerGamePacketListenerImpl.tick} → {@code doTick} →
 * {@code Player.tick}). These tests therefore drive it by hand with {@link ConnectionDriver}: once per server tick,
 * after every level has ticked, {@code Connection.tick()} is called on each test player's connection, which is what
 * {@code ServerConnectionListener.tick} does for a real connection. The level path ({@code ServerPlayer.tick} from the
 * entity loop) is the server's own. The real connection path with a real client is not exercised here.
 *
 * <p><b>Layout.</b> Each test builds its scene in the air above its structure and restores every block it changed on
 * every outcome. The subject stands inside a field, the control 48 blocks away, outside it; when the field owner is a
 * third player it stands 4 blocks from the subject and is not driven. Players are survival players created like
 * {@code GameTestHelper.makeMockServerPlayerInLevel} does, but without its creative override. Every comparison is made
 * after equal local steps: a {@link PlayerProbe.Trace} samples each player after each of its own
 * {@code Player.tick} runs, and the two sample lists must be identical.
 *
 * <p>Each test has its own batch: fields are per dimension.
 */
@GameTestHolder(LocalTime.MODID)
@PrefixGameTestTemplate(false)
public final class PlayerStepGameTests {
    private static final int QUARTER = 1; // 1/4x
    private static final int HALF = 2; // 1/2x
    private static final int DOUBLE = 8; // 2x
    private static final int FAST = 16; // 4x
    private static final int EIGHT = 32; // 8x
    /** Ticks to wait after creating players so their 60-tick spawn invulnerability has run out at the normal rate. */
    private static final int SPAWN_PROTECTION_WAIT = 70;

    private PlayerStepGameTests() {
    }

    // ------------------------------------------------------------------------------------------------------------
    // 1. Step count per server tick

    @GameTest(template = "empty", batch = "localtime_player_steps_quarter", timeoutTicks = 400)
    public static void stepCountAtQuarterRate(GameTestHelper helper) {
        stepCount(helper, QUARTER);
    }

    @GameTest(template = "empty", batch = "localtime_player_steps_half", timeoutTicks = 400)
    public static void stepCountAtHalfRate(GameTestHelper helper) {
        stepCount(helper, HALF);
    }

    @GameTest(template = "empty", batch = "localtime_player_steps_double", timeoutTicks = 400)
    public static void stepCountAtDoubleRate(GameTestHelper helper) {
        stepCount(helper, DOUBLE);
    }

    @GameTest(template = "empty", batch = "localtime_player_steps_fast", timeoutTicks = 400)
    public static void stepCountAtFourTimes(GameTestHelper helper) {
        stepCount(helper, FAST);
    }

    @GameTest(template = "empty", batch = "localtime_player_steps_eight", timeoutTicks = 400)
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
                .thenWaitUntil(() -> rig.fx.assertEntityTicking(subject, control))
                .thenIdle(2)
                .thenExecute(rig.fx.step(() -> {
                    rig.activate(subject, rate);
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

    @GameTest(template = "empty", batch = "localtime_player_drown_fast", timeoutTicks = 600)
    public static void drowningMatchesAfterEqualLocalStepsAtFourTimes(GameTestHelper helper) {
        drowning(helper, FAST, false);
    }

    @GameTest(template = "empty", batch = "localtime_player_drown_quarter", timeoutTicks = 900)
    public static void drowningMatchesAfterEqualLocalStepsAtQuarterRate(GameTestHelper helper) {
        drowning(helper, QUARTER, false);
    }

    @GameTest(template = "empty", batch = "localtime_player_respiration_fast", timeoutTicks = 600)
    public static void respirationMatchesAfterEqualLocalStepsAtFourTimes(GameTestHelper helper) {
        drowning(helper, FAST, true);
    }

    @GameTest(template = "empty", batch = "localtime_player_respiration_quarter", timeoutTicks = 1000)
    public static void respirationMatchesAfterEqualLocalStepsAtQuarterRate(GameTestHelper helper) {
        drowning(helper, QUARTER, true);
    }

    /**
     * Page 6, "Survival": submerged players compared after equal local steps: air, first drowning damage, health and
     * death. Without Respiration: air 10, health 5, no regeneration (food 17); drowning at air -20 every 20 steps
     * kills on the third hit within 90 steps. With Respiration III (air is lost with probability 1/4 per step, drawn
     * from the player's own random, which both players reseed identically at the start): air -10, health 20, 100 steps.
     */
    private static void drowning(GameTestHelper helper, int rate, boolean respiration) {
        int steps = respiration ? 100 : 90;
        Consumer<ServerPlayer> setup = p -> {
            p.getFoodData().setFoodLevel(17);
            p.getFoodData().setSaturation(0.0F);
            p.getFoodData().setExhaustion(0.0F);
            p.setHealth(respiration ? 20.0F : 5.0F);
            p.setAirSupply(respiration ? -10 : 10);
            p.getRandom().setSeed(20261213L);
        };
        Consumer<ServerPlayer> prepare = respiration ? p -> {
            ItemStack helmet = new ItemStack(Items.LEATHER_HELMET);
            helmet.enchant(p.level().registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                    .getHolderOrThrow(Enchantments.RESPIRATION), 3);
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
    // 3. Hurt immunity and spawn invulnerability

    @GameTest(template = "empty", batch = "localtime_player_immunity_fast", timeoutTicks = 600)
    public static void hurtImmunityRunsOnLocalTimeAtFourTimes(GameTestHelper helper) {
        hurtImmunity(helper, FAST);
    }

    @GameTest(template = "empty", batch = "localtime_player_immunity_quarter", timeoutTicks = 900)
    public static void hurtImmunityRunsOnLocalTimeAtQuarterRate(GameTestHelper helper) {
        hurtImmunity(helper, QUARTER);
    }

    /**
     * Two fresh players (60 ticks of spawn invulnerability each), one created inside a field, try to take 1 damage at
     * the start of every local step. Spawn invulnerability must end, and each later hit land or be refused, at the same
     * local step for both; the hurt immunity timer has the same value after every step.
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
                    rig.fx.assertEntityTicking(owner);
                    rig.fx.assertPositionsTicking(Vec3.atBottomCenterOf(rig.subjectFeet()),
                            Vec3.atBottomCenterOf(rig.controlFeet()));
                })
                .thenExecute(rig.fx.step(() -> rig.activate(owner, rate)))
                .thenIdle(2)
                .thenExecute(rig.fx.step(() -> {
                    pair[0] = rig.player("lt-subject", false, rig.subjectFeet(), Layout.FLOOR);
                    pair[1] = rig.player("lt-control", false, rig.controlFeet(), Layout.FLOOR);
                    for (int i = 0; i < 2; i++) {
                        int k = i;
                        traces[i] = PlayerProbe.trace(pair[i], steps,
                                p -> "hp=" + p.getHealth() + " inv=" + p.invulnerableTime + " hit=" + p.hurtTime,
                                (p, step) -> landed[k][step] = p.hurt(p.damageSources().generic(), 1.0F));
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
                    // Vanilla: 60 steps of spawn protection, then a hit every 10 steps (immunity 20, refused while > 10).
                    helper.assertValueEqual(hits.get(0), 59, "control: first step a hit lands (0-based)");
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

    @GameTest(template = "empty", batch = "localtime_player_food_fast", timeoutTicks = 600)
    public static void foodRunsOnLocalTimeAtFourTimes(GameTestHelper helper) {
        food(helper, FAST);
    }

    @GameTest(template = "empty", batch = "localtime_player_food_quarter", timeoutTicks = 900)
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
                + " sat=" + x.getFoodData().getSaturationLevel() + " exh=" + x.getFoodData().getExhaustionLevel()
                + " hp=" + x.getHealth();
        PlayerProbe.Trace[] traces = new PlayerProbe.Trace[4];
        helper.startSequence()
                .thenWaitUntil(() -> rig.fx.assertEntityTicking(owner, p[0], p[1], p[2], p[3]))
                .thenIdle(SPAWN_PROTECTION_WAIT)
                .thenExecute(rig.fx.step(() -> rig.activate(owner, rate)))
                .thenIdle(2)
                .thenExecute(rig.fx.step(() -> {
                    for (int i = 0; i < 4; i++) {
                        ServerPlayer x = p[i];
                        boolean regen = i < 2;
                        x.getFoodData().setFoodLevel(regen ? 20 : 0);
                        x.getFoodData().setSaturation(regen ? 5.0F : 0.0F);
                        x.getFoodData().setExhaustion(0.0F);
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
    // 5. A tickCount-modulo timer: freeze damage every 40 steps

    @GameTest(template = "empty", batch = "localtime_player_freeze_quarter", timeoutTicks = 800)
    public static void freezeDamageCadenceAtQuarterRate(GameTestHelper helper) {
        freezeCadence(helper, QUARTER);
    }

    @GameTest(template = "empty", batch = "localtime_player_freeze_fast", timeoutTicks = 600)
    public static void freezeDamageCadenceAtFourTimes(GameTestHelper helper) {
        freezeCadence(helper, FAST);
    }

    /**
     * {@code LivingEntity.aiStep}: a fully frozen player takes freeze damage when {@code tickCount % 40 == 0}. Both
     * players start with {@code tickCount = 0} and a large frozen counter; over 85 equal local steps both must be hit
     * at exactly the same steps, and for the control those are steps 40 and 80. Without a per-step counter, at 1/4x the
     * 0, 0, 0, 1 pattern would hit at every 10th step or never; at 4x four steps would share one counter value.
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

    @GameTest(template = "empty", batch = "localtime_player_effects_fast", timeoutTicks = 600)
    public static void effectAndBurningLastEqualLocalStepsAtFourTimes(GameTestHelper helper) {
        effectsAndFire(helper, FAST);
    }

    @GameTest(template = "empty", batch = "localtime_player_effects_quarter", timeoutTicks = 800)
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

    @GameTest(template = "empty", batch = "localtime_player_use_fast", timeoutTicks = 600)
    public static void itemUseAttackRecoveryAndCooldownAtFourTimes(GameTestHelper helper) {
        itemUseAndAttackRecovery(helper, FAST);
    }

    @GameTest(template = "empty", batch = "localtime_player_use_quarter", timeoutTicks = 800)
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
            p.getCooldowns().addCooldown(Items.ENDER_PEARL, 20);
        };
        Function<ServerPlayer, String> sampler = p -> "use=" + p.getUseItemRemainingTicks() + " food="
                + p.getFoodData().getFoodLevel() + " bread=" + p.getMainHandItem().getCount()
                + " attack=" + p.getAttackStrengthScale(0.0F)
                + " cooldown=" + p.getCooldowns().getCooldownPercent(Items.ENDER_PEARL, 0.0F);
        compare(helper, rate, Layout.FLOOR, 45, null, setup, sampler, null, control -> {
            List<String> s = control.samples;
            helper.assertTrue(s.get(0).startsWith("use=31 food=10 bread=4"), "control: first sample " + s.get(0));
            helper.assertTrue(control.player.getFoodData().getFoodLevel() == 15 && !control.player.isUsingItem(),
                    "control: did not finish eating: " + s.get(s.size() - 1));
            helper.assertTrue(control.player.getAttackStrengthScale(0.0F) == 1.0F, "control: attack not recovered");
            helper.assertFalse(control.player.getCooldowns().isOnCooldown(Items.ENDER_PEARL), "control: cooldown");
        });
    }

    // ------------------------------------------------------------------------------------------------------------
    // 7. Mining clock

    @GameTest(template = "empty", batch = "localtime_player_mining_fast", timeoutTicks = 600)
    public static void miningClockRunsOnLocalTimeAtFourTimes(GameTestHelper helper) {
        mining(helper, FAST);
    }

    @GameTest(template = "empty", batch = "localtime_player_mining_quarter", timeoutTicks = 900)
    public static void miningClockRunsOnLocalTimeAtQuarterRate(GameTestHelper helper) {
        mining(helper, QUARTER);
    }

    /**
     * A survival player starts breaking a pumpkin by hand and the client reports the end at once (START then STOP, as
     * a client that finished early would): the server defers the destroy until
     * {@code ServerPlayerGameMode.tick()} has counted enough of its own ticks. The block must go after the same number
     * of local steps as for the control, in the server tick in which the subject's cumulative steps reach that number,
     * with exactly one pumpkin dropped. Then a second break is started and aborted after 10 local steps; 40 local steps
     * later the block is still there and nothing more has dropped.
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
                .thenWaitUntil(() -> rig.fx.assertEntityTicking(subject, control))
                .thenExecute(rig.fx.step(() -> rig.activate(subject, rate)))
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
        p.gameMode.handleBlockBreakAction(pos, action, Direction.UP, p.level().getMaxBuildHeight(), 0);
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

    @GameTest(template = "empty", batch = "localtime_player_outer_quarter", timeoutTicks = 400)
    public static void outerWorkOncePerTickAtQuarterRate(GameTestHelper helper) {
        outerWorkOncePerTick(helper, QUARTER);
    }

    @GameTest(template = "empty", batch = "localtime_player_outer_fast", timeoutTicks = 400)
    public static void outerWorkOncePerTickAtFourTimes(GameTestHelper helper) {
        outerWorkOncePerTick(helper, FAST);
    }

    @GameTest(template = "empty", batch = "localtime_player_outer_eight", timeoutTicks = 400)
    public static void outerWorkOncePerTickAtEightTimes(GameTestHelper helper) {
        outerWorkOncePerTick(helper, EIGHT);
    }

    /**
     * The code after the {@code Player.tick()} call in {@code doTick} runs exactly once per server tick at every rate,
     * including 0-step ticks: each server tick, before the connection tick, the last sent health is reset
     * ({@code resetSentInfo}), and each local step changes the health. {@code doTick} sends a health packet whenever
     * the health differs from the last one sent, so each run of its tail sends exactly one: one per server tick if it
     * runs once, N per tick if it were replayed per step, none on a 0-step tick if it were skipped.
     */
    private static void outerWorkOncePerTick(GameTestHelper helper, int rate) {
        Rig rig = new Rig(helper);
        ServerPlayer subject = rig.player("lt-subject", true, rig.subjectFeet(), Layout.FLOOR);
        ServerPlayer control = rig.player("lt-control", false, rig.controlFeet(), Layout.FLOOR);
        int ticks = 20;
        PerTick[] rec = new PerTick[1];
        PlayerProbe.Trace[] traces = new PlayerProbe.Trace[2];
        helper.startSequence()
                .thenWaitUntil(() -> rig.fx.assertEntityTicking(subject, control))
                .thenExecute(rig.fx.step(() -> rig.activate(subject, rate)))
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
    @GameTest(template = "empty", batch = "localtime_player_exit", timeoutTicks = 600)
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
                    rig.fx.assertEntityTicking(owner, b);
                    rig.fx.assertPositionsTicking(Vec3.atBottomCenterOf(outside));
                })
                .thenExecute(rig.fx.step(() -> rig.activate(owner, HALF)))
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
                    rig.activate(owner, FAST);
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

    /** Inside a 4x field, a player riding a pig and a spectator take 1 step per tick; the owner is stepped. */
    @GameTest(template = "empty", batch = "localtime_player_mounted", timeoutTicks = 400)
    public static void mountedPlayerAndSpectatorStayOrdinary(GameTestHelper helper) {
        Rig rig = new Rig(helper);
        ServerPlayer owner = rig.player("lt-owner", true, rig.ownerFeet(), Layout.FLOOR);
        ServerPlayer rider = rig.player("lt-rider", false, rig.subjectFeet(), Layout.FLOOR);
        ServerPlayer spectator = rig.player("lt-spectator", false, rig.subjectFeet().west(3), Layout.FLOOR);
        Pig[] pig = new Pig[1];
        int[] pigTicks = new int[2];
        PerTick[] rec = new PerTick[1];
        helper.startSequence()
                .thenWaitUntil(() -> rig.fx.assertEntityTicking(owner, rider, spectator))
                .thenExecute(rig.fx.step(() -> {
                    Pig p = EntityType.PIG.create(rig.level());
                    helper.assertTrue(p != null, "pig");
                    Vec3 at = Vec3.atBottomCenterOf(rig.subjectFeet());
                    p.moveTo(at.x, at.y, at.z, 0.0F, 0.0F);
                    p.setNoAi(true);
                    p.setNoGravity(true);
                    p.setInvulnerable(true);
                    p.setPersistenceRequired();
                    p.setSilent(true);
                    pig[0] = rig.fx.add(p);
                    helper.assertTrue(rider.startRiding(p, true), "rider should mount");
                    spectator.setGameMode(GameType.SPECTATOR);
                    rig.activate(owner, FAST);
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
                    helper.assertValueEqual(rec[0].steps(0), repeat(1, 8), "mounted player's steps per tick");
                    helper.assertValueEqual(rec[0].api(0), repeat(1, 8), "mounted player's stepsThisTick");
                    helper.assertValueEqual(rec[0].phase(0), repeat(0, 8), "mounted player's phase");
                    helper.assertValueEqual(rec[0].steps(1), repeat(1, 8), "spectator's steps per tick");
                    helper.assertValueEqual(rec[0].api(1), repeat(1, 8), "spectator's stepsThisTick");
                    helper.assertValueEqual(rec[0].api(2), repeat(4, 8), "the owner (not driven) is stepped");
                    helper.assertValueEqual(pig[0].tickCount - pigTicks[0], 8, "the pig carrying a player");
                }))
                .thenExecute(rig.fx::cleanup)
                .thenSucceed();
    }

    /**
     * {@code /tick freeze}: vanilla still ticks players ({@code TickRateManager.isEntityFrozen} is false for players and
     * the connection tick does not look at the tick-rate manager). Inside a 1/4x field a frozen player takes exactly 1
     * step per tick and keeps its phase; after unfreezing it continues from that phase. The frozen ticks are run by
     * the connection driver's after-tick task (the GameTest ticker does not run while frozen), which then unfreezes.
     */
    @GameTest(template = "empty", batch = "localtime_player_freeze_rate_manager", timeoutTicks = 400)
    public static void frozenServerTicksPlayersOrdinarilyAndKeepsTheirPhase(GameTestHelper helper) {
        Rig rig = new Rig(helper);
        ServerPlayer owner = rig.player("lt-owner", true, rig.ownerFeet(), Layout.FLOOR);
        ServerPlayer b = rig.player("lt-b", false, rig.subjectFeet(), Layout.FLOOR);
        PerTick[] frozen = new PerTick[1];
        PerTick[] after = new PerTick[1];
        int[] held = {-1};
        helper.startSequence()
                .thenWaitUntil(() -> rig.fx.assertEntityTicking(owner, b))
                .thenExecute(rig.fx.step(() -> rig.activate(owner, QUARTER)))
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

    /** "Everyone inside is affected, including other players": a non-owner in a 2x field takes 2 steps per tick. */
    @GameTest(template = "empty", batch = "localtime_player_other_field", timeoutTicks = 400)
    public static void secondPlayerIsSteppedAtTheFieldRate(GameTestHelper helper) {
        Rig rig = new Rig(helper);
        ServerPlayer owner = rig.player("lt-owner", true, rig.ownerFeet(), Layout.FLOOR);
        ServerPlayer other = rig.player("lt-other", false, rig.subjectFeet(), Layout.FLOOR);
        ServerPlayer control = rig.player("lt-control", false, rig.controlFeet(), Layout.FLOOR);
        PerTick[] rec = new PerTick[1];
        helper.startSequence()
                .thenWaitUntil(() -> rig.fx.assertEntityTicking(owner, other, control))
                .thenExecute(rig.fx.step(() -> rig.activate(owner, DOUBLE)))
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
    // Position between steps

    /**
     * The server's own {@code travel} moves a server player in every {@code Player.tick}; the connection tick puts it
     * back afterwards. A player standing in mid-air at 4x must start every one of its 4 steps per tick at that same
     * position (while the server-side fall speed it accumulates shows the moves really happen).
     */
    @GameTest(template = "empty", batch = "localtime_player_position", timeoutTicks = 400)
    public static void everyStepStartsFromTheRestoredPosition(GameTestHelper helper) {
        Rig rig = new Rig(helper);
        ServerPlayer subject = rig.player("lt-subject", true, rig.subjectFeet(), Layout.NONE);
        int steps = 20;
        PlayerProbe.Trace[] trace = new PlayerProbe.Trace[1];
        List<String> starts = new ArrayList<>();
        double[] fall = {0.0};
        helper.startSequence()
                .thenWaitUntil(() -> rig.fx.assertEntityTicking(subject))
                .thenExecute(rig.fx.step(() -> rig.activate(subject, FAST)))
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
    // Shared comparison

    /**
     * Owner 4 blocks from the subject, control outside; waits out spawn invulnerability at the normal rate, turns the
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
                .thenWaitUntil(() -> rig.fx.assertEntityTicking(owner, subject, control))
                .thenIdle(SPAWN_PROTECTION_WAIT)
                .thenExecute(rig.fx.step(() -> {
                    rig.activate(owner, rate);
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

    private static int firstIndexContaining(List<String> samples, String part) {
        for (int i = 0; i < samples.size(); i++) {
            if (samples.get(i).contains(part)) {
                return i;
            }
        }
        return -1;
    }

    /** Steps per tick of a clock starting at {@code phase} with {@code rate} quarters, for {@code ticks} ticks. */
    private static List<Integer> expectedSteps(int phase, int rate, int ticks) {
        List<Integer> out = new ArrayList<>();
        int p = phase;
        for (int i = 0; i < ticks; i++) {
            out.add(StepClock.steps(p, rate));
            p = StepClock.nextPhase(p, rate);
        }
        return out;
    }

    private static <T> List<T> repeat(T value, int n) {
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

    private enum Layout {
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
    private static final class Rig {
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
            fx.forceChunksAround(Vec3.atCenterOf(base).add(20, 0, 0), 48);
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

        void activate(ServerPlayer owner, int rate) {
            helper.assertValueEqual(fx.manager.activate(owner, rate), ActivationResult.ACTIVATED, "activation");
        }

        /**
         * A survival mock player placed through the real {@link net.minecraft.server.players.PlayerList} (like
         * {@code GameTestHelper.makeMockServerPlayerInLevel}, without its creative override), standing at the centre
         * of {@code feet} on the given layout, watched by {@link PlayerProbe} and driven by {@link ConnectionDriver}.
         */
        ServerPlayer player(String name, boolean operator, BlockPos feet, Layout layout) {
            build(feet, layout);
            ServerLevel level = level();
            CommonListenerCookie cookie = CommonListenerCookie.createInitial(new GameProfile(UUID.randomUUID(), name), false);
            ServerPlayer p = new ServerPlayer(level.getServer(), level, cookie.gameProfile(), cookie.clientInformation());
            Connection connection = new Connection(PacketFlow.SERVERBOUND);
            new EmbeddedChannel(connection);
            level.getServer().getPlayerList().placeNewPlayer(connection, p, cookie);
            fx.adopt(p, operator);
            p.setGameMode(GameType.SURVIVAL);
            place(p, feet);
            PlayerProbe.watch(p);
            driven.put(p, ConnectionDriver.drive(p));
            return p;
        }

        ConnectionDriver.Driven driven(ServerPlayer p) {
            return driven.get(p);
        }

        void place(ServerPlayer p, BlockPos feet) {
            Vec3 at = Vec3.atBottomCenterOf(feet);
            p.teleportTo(level(), at.x, at.y, at.z, 0.0F, 0.0F);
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
    private static final class PerTick {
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
