package localtime.gametest;

import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;
import localtime.LocalTime;
import localtime.config.ServerConfig;
import localtime.field.ActivationResult;
import localtime.field.Field;
import localtime.field.FieldIndex;
import localtime.step.BlockEntityStepper;
import localtime.step.OwnClock;
import localtime.step.BlockOwnTime;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestListener;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.VaultBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.TrialSpawnerBlockEntity;
import net.minecraft.world.level.block.entity.trialspawner.PlayerDetector;
import net.minecraft.world.level.block.entity.trialspawner.TrialSpawnerData;
import net.minecraft.world.level.block.entity.trialspawner.TrialSpawnerState;
import net.minecraft.world.level.block.entity.vault.VaultBlockEntity;
import net.minecraft.world.level.block.entity.vault.VaultConfig;
import net.minecraft.world.level.block.entity.vault.VaultServerData;
import net.minecraft.world.level.block.entity.vault.VaultState;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * GameTests for unit W4e: trial spawners and vaults follow the field on their own time ({@link BlockOwnTime}).
 *
 * <p>Real trial spawners and vaults (vanilla blocks and configs) are placed in the air three blocks above the field
 * owner's feet, inside the field, with an identical control outside it. Every ticker call is seen by the block-entity
 * step observer ({@link BlockEntityStepper#setObserver}), which records the block entity's state and deadlines just
 * before the call, so the tests compare subject and control call by call. Each test has its own batch: fields are per
 * dimension.
 *
 * <p>Set-up that makes the timelines deterministic: each trial spawner spawns an armor stand (no spawn rules, no light
 * check) at a fixed position given in its spawn data ({@code Pos}, no gravity), two in all, two at a time, 20 ticks
 * apart, with a 100-tick cooldown, no reward loot and a detection range of 3 (all vanilla config fields); a survival mock
 * player stands two blocks from it. Each vault drops the loot of a potted dandelion (always two stacks, so two
 * ejections), and sees only its own survival mock player, through a vanilla {@code EntitySelector} that the test opens
 * at a chosen call ({@link Gate}). The armor stands are removed by the test at a fixed call after detection so that the
 * spawner goes on to its reward and cooldown.
 */
@GameTestHolder(LocalTime.MODID)
@PrefixGameTestTemplate(false)
public final class TrialVaultGameTests {
    private static final int QUARTER = 1; // 1/4x
    private static final int FAST = 16; // 4x
    private static final int TIMEOUT = 2400;
    private static final int HEIGHT = 3;

    // Trial spawner timeline, in the spawner's own ticker calls counted from the call that first detects the player.
    /** Vanilla's delay from detection to the first spawn ({@code TrialSpawner.DETECT_PLAYER_SPAWN_BUFFER}). */
    static final int FIRST_SPAWN = 40;
    /** The first spawn plus the config's 20 ticks between spawns. */
    static final int SECOND_SPAWN = 60;
    /** The test removes both armor stands just before this call; the reward cooldown starts in it. */
    static final int MOBS_GONE = 70;
    /** The config's cooldown length ({@code target_cooldown_length}), shortened from 36000. */
    static final int COOLDOWN_LENGTH = 100;
    /** The cooldown start plus vanilla's 40 before the shutter opens. */
    static final int SHUTTER_OPEN = 110;
    /** The first call with {@code (own - cooldown start) % 30 == 0} after the shutter opened: one ejection per player. */
    static final int REWARD_EJECTED = 130;
    /** The next such call, with no player left to reward: the spawner closes and cools down. */
    static final int COOLDOWN_STATE = 160;
    /** The cooldown start plus the cooldown length: the spawner waits for players again. */
    static final int WAITING_AGAIN = 170;

    // Vault timeline.
    /** Normal runs: the vault's player shows up just before this call (counted from placement). */
    static final int GATE_CALL = 30;
    /** Calls (from placement) after which the vault is active: its player checks are 20 calls apart, from call 1. */
    static final int VAULT_ACTIVE = 41;
    /** Normal runs: the key is inserted at the first tick end after this many calls (and the vault is active). */
    static final int INSERT_AFTER = 50;
    /** Calls counted from the key insertion: unlocked (vanilla 14), first ejection (+20), second (+20), done (+20). */
    static final int UNLOCKED = 14;
    static final int EJECTION_1 = 34;
    static final int EJECTION_2 = 54;
    static final int VAULT_DONE = 74;

    private TrialVaultGameTests() {
    }

    // ---------------------------------------------------------------------------------------------------------------
    // 1. Own time counts calls

    /** In a 4x field own time advances by 80 over 20 ticks; outside by 20. After the field ends the offset stays. */
    @GameTest(template = "empty", batch = "localtime_w4e_own_fast", timeoutTicks = TIMEOUT)
    public static void ownTimeCountsCallsAtFourTimes(GameTestHelper helper) {
        ownTimeCountsCalls(helper, FAST, 20, 80);
    }

    /** In a 1/4x field own time advances by 10 over 40 ticks; outside by 40. After the field ends the offset stays. */
    @GameTest(template = "empty", batch = "localtime_w4e_own_quarter", timeoutTicks = TIMEOUT)
    public static void ownTimeCountsCallsAtQuarterSpeed(GameTestHelper helper) {
        ownTimeCountsCalls(helper, QUARTER, 40, 10);
    }

    private static void ownTimeCountsCalls(GameTestHelper helper, int rate, int ticks, int expected) {
        Setup s = new Setup(helper, rate);
        BlockPos[] p = new BlockPos[4]; // trial spawner in, vault in, trial spawner out, vault out
        BlockEntity[] be = new BlockEntity[4];
        long[][] own = new long[ticks + 1][4];
        int[][] calls = new int[ticks + 1][4];
        int[] counts = new int[4];
        long[][] off = new long[2][4];
        long[] game = new long[2];
        long[][] after = new long[2][4];
        boolean[] done = new boolean[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(s.fx.step(() -> {
                    Vec3 c = s.centre();
                    p[0] = at(c, -3, 0);
                    p[1] = at(c, 3, 0);
                    p[2] = at(c, ServerConfig.radius() + 4, 0);
                    p[3] = at(c, ServerConfig.radius() + 8, 0);
                    s.assertInside(p[0], p[1]);
                    s.assertOutside(p[2], p[3]);
                }))
                .thenWaitUntil(() -> s.assertTicking(p))
                .thenExecute(s.fx.step(() -> {
                    be[0] = s.place(p[0], Blocks.TRIAL_SPAWNER.defaultBlockState());
                    be[1] = s.place(p[1], Blocks.VAULT.defaultBlockState());
                    be[2] = s.place(p[2], Blocks.TRIAL_SPAWNER.defaultBlockState());
                    be[3] = s.place(p[3], Blocks.VAULT.defaultBlockState());
                    s.after = stepped -> {
                        for (int i = 0; i < 4; i++) {
                            if (stepped == be[i]) {
                                counts[i]++;
                            }
                        }
                    };
                }))
                .thenIdle(3)
                .thenExecute(s.fx.step(() -> {
                    ServerLevel level = s.level();
                    int[] k = {0};
                    TickProbe.everyLevelTick(level, true, () -> {
                        int t = k[0]++;
                        if (t <= ticks) {
                            for (int i = 0; i < 4; i++) {
                                own[t][i] = BlockOwnTime.ownTime(be[i]);
                                calls[t][i] = counts[i];
                            }
                        }
                        if (t == ticks) {
                            s.fx.manager.deactivate(s.owner);
                        }
                        if (t == ticks + 3 || t == ticks + 8) {
                            int j = t == ticks + 3 ? 0 : 1;
                            game[j] = level.getGameTime();
                            for (int i = 0; i < 4; i++) {
                                off[j][i] = BlockOwnTime.offsetOf(be[i]);
                                after[j][i] = BlockOwnTime.ownTime(be[i]);
                            }
                        }
                        if (t == ticks + 8) {
                            done[0] = true;
                            return true;
                        }
                        return false;
                    });
                }))
                .thenWaitUntil(() -> helper.assertTrue(done[0], "waiting for the samples"))
                .thenExecute(s.fx.step(() -> {
                    helper.assertTrue(TickProbe.takeError() == null, "probe task failed");
                    String[] name = {"trial spawner in the field", "vault in the field", "trial spawner outside",
                            "vault outside"};
                    LocalTime.LOGGER.info("W4e own time (rate {}, {} ticks): advance {} {} {} {}, calls {} {} {} {},"
                            + " offsets after the field {} {}", rate, ticks, own[ticks][0] - own[0][0],
                            own[ticks][1] - own[0][1], own[ticks][2] - own[0][2], own[ticks][3] - own[0][3],
                            calls[ticks][0] - calls[0][0], calls[ticks][1] - calls[0][1], calls[ticks][2] - calls[0][2],
                            calls[ticks][3] - calls[0][3], java.util.Arrays.toString(off[0]),
                            java.util.Arrays.toString(off[1]));
                    for (int i = 0; i < 4; i++) {
                        long advance = own[ticks][i] - own[0][i];
                        int n = calls[ticks][i] - calls[0][i];
                        helper.assertValueEqual(advance, (long) (i < 2 ? expected : ticks),
                                name[i] + ": own time advance over " + ticks + " ticks");
                        helper.assertValueEqual((long) n, advance, name[i] + ": ticker calls over " + ticks + " ticks");
                    }
                    for (int t = 0; t < ticks; t++) {
                        for (int i = 2; i < 4; i++) {
                            helper.assertValueEqual(own[t + 1][i] - own[t][i], 1L, name[i] + ": own time in tick " + t);
                        }
                        if (rate == FAST) {
                            for (int i = 0; i < 2; i++) {
                                helper.assertValueEqual(own[t + 1][i] - own[t][i], 4L,
                                        name[i] + ": own time in tick " + t);
                            }
                        }
                    }
                    if (rate == QUARTER) {
                        for (int t = 0; t + 4 <= ticks; t++) {
                            for (int i = 0; i < 2; i++) {
                                helper.assertValueEqual(own[t + 4][i] - own[t][i], 1L,
                                        name[i] + ": own time in ticks " + t + " to " + (t + 3));
                            }
                        }
                    }
                    // The field is gone: the offset stays as it was and own time follows the game time.
                    for (int i = 0; i < 4; i++) {
                        helper.assertValueEqual(off[1][i], off[0][i], name[i] + ": offset after the field ended");
                        helper.assertValueEqual(after[1][i] - after[0][i], game[1] - game[0],
                                name[i] + ": own time after the field ended");
                    }
                    helper.assertTrue(rate == FAST ? off[1][0] > 0 && off[1][1] > 0 : off[1][0] < 0 && off[1][1] < 0,
                            "subjects keep a non-zero offset: " + off[1][0] + ", " + off[1][1]);
                    helper.assertValueEqual(off[1][2], 0L, "control trial spawner offset");
                    helper.assertValueEqual(off[1][3], 0L, "control vault offset");
                }))
                .thenExecute(s::cleanup)
                .thenSucceed();
    }

    // ---------------------------------------------------------------------------------------------------------------
    // 2 to 4. Timelines, call by call, against a control outside the field

    /** Trial spawner and vault timelines in a 4x field equal their controls' call by call (test 2 and 3). */
    @GameTest(template = "empty", batch = "localtime_w4e_timeline_fast", timeoutTicks = TIMEOUT)
    public static void timelinesAtFourTimesMatchControl(GameTestHelper helper) {
        timeline(helper, FAST, false);
    }

    /** The same in a 1/4x field. */
    @GameTest(template = "empty", batch = "localtime_w4e_timeline_quarter", timeoutTicks = TIMEOUT)
    public static void timelinesAtQuarterSpeedMatchControl(GameTestHelper helper) {
        timeline(helper, QUARTER, false);
    }

    /**
     * Test 4: the 4x field is switched off while the trial spawner waits for its second spawn and the vault waits for
     * its second ejection; the remaining calls are unchanged and they finish at one call per tick.
     */
    @GameTest(template = "empty", batch = "localtime_w4e_off_fast", timeoutTicks = TIMEOUT)
    public static void fieldSwitchedOffMidwayAtFourTimes(GameTestHelper helper) {
        timeline(helper, FAST, true);
    }

    /** The same from a 1/4x field. */
    @GameTest(template = "empty", batch = "localtime_w4e_off_quarter", timeoutTicks = TIMEOUT)
    public static void fieldSwitchedOffMidwayAtQuarterSpeed(GameTestHelper helper) {
        timeline(helper, QUARTER, true);
    }

    private static void timeline(GameTestHelper helper, int rate, boolean switchOff) {
        Setup s = new Setup(helper, rate);
        // 0 trial spawner in the field, 1 its control, 2 vault in the field, 3 its control
        BlockPos[] p = new BlockPos[4];
        BlockPos[] feet = new BlockPos[4];
        BlockEntity[] be = new BlockEntity[4];
        ServerPlayer[] player = new ServerPlayer[4];
        Gate[] gate = new Gate[4];
        Trace[] trace = {new Trace(), new Trace(), new Trace(), new Trace()};
        int gateCall = switchOff ? 1 : GATE_CALL;
        int[] inserted = {-1, -1, -1, -1};
        int[] switchedAt = {-1, -1}; // the trial spawner's calls after detection, the vault's after insertion
        List<Integer> callsPerTickAfter = new ArrayList<>(); // subjects' calls per tick after the field ended
        List<String> wrong = new ArrayList<>();
        boolean[] done = new boolean[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(s.fx.step(() -> {
                    Vec3 c = s.centre();
                    int out = ServerConfig.radius() + 4;
                    p[0] = at(c, -3, 0);
                    p[1] = at(c, out, 0);
                    p[2] = at(c, 3, 0);
                    p[3] = at(c, out + 4, 0);
                    for (int i = 0; i < 4; i++) {
                        feet[i] = p[i].south(2);
                    }
                    s.assertInside(p[0], p[2]);
                    s.assertOutside(p[1], p[3]);
                    if (switchOff) {
                        s.keepStepperAlive(); // so the observer still sees every call after the field has ended
                    }
                }))
                .thenWaitUntil(() -> {
                    s.assertTicking(p);
                    s.assertTicking(feet);
                })
                .thenExecute(s.fx.step(() -> {
                    ServerLevel level = s.level();
                    for (int i = 0; i < 4; i++) {
                        player[i] = s.survivalPlayer(feet[i]);
                    }
                    for (int i = 0; i < 2; i++) {
                        be[i] = s.place(p[i], Blocks.TRIAL_SPAWNER.defaultBlockState());
                        configureTrialSpawner((TrialSpawnerBlockEntity) be[i], level);
                    }
                    for (int i = 2; i < 4; i++) {
                        be[i] = s.place(p[i], Blocks.VAULT.defaultBlockState());
                        gate[i] = new Gate(player[i]);
                        configureVault((VaultBlockEntity) be[i], gate[i]);
                    }
                    s.after = stepped -> {
                        for (int i = 0; i < 4; i++) {
                            if (stepped != be[i]) {
                                continue;
                            }
                            Trace t = trace[i];
                            int n = t.record(i < 2 ? trialSample(be[i]) : vaultSample(be[i]));
                            if (i < 2) {
                                if (t.detection < 0 && n >= 2 && t.state(n - 1) == TrialSpawnerState.WAITING_FOR_PLAYERS
                                        && t.state(n) == TrialSpawnerState.ACTIVE) {
                                    t.detection = n - 1;
                                }
                                if (t.detection >= 0 && n == t.detection + MOBS_GONE) {
                                    removeMobs((TrialSpawnerBlockEntity) be[i], level);
                                }
                            } else if (n == gateCall) {
                                gate[i].open = true;
                            }
                        }
                    };
                    int[] lastSubjectCalls = new int[2];
                    boolean[] switched = {false};
                    TickProbe.everyLevelTick(level, true, () -> {
                        // Key insertion, between ticks, as a player's use would be.
                        for (int i = 2; i < 4; i++) {
                            if (inserted[i] >= 0 || vaultState(level, p[i]) != VaultState.ACTIVE) {
                                continue;
                            }
                            boolean ready = switchOff && i == 2
                                    ? trace[0].detection >= 0 && trace[0].calls() - trace[0].detection >= 10
                                    : trace[i].calls() >= INSERT_AFTER;
                            if (ready) {
                                inserted[i] = trace[i].calls();
                                insertKey(level, p[i], (VaultBlockEntity) be[i], player[i], wrong);
                            }
                        }
                        if (switchOff && !switched[0] && trace[0].detection >= 0
                                && trace[0].calls() - trace[0].detection >= 50) {
                            switched[0] = true;
                            switchedAt[0] = trace[0].calls() - trace[0].detection;
                            switchedAt[1] = inserted[2] < 0 ? -1 : trace[2].calls() - inserted[2];
                            s.fx.manager.deactivate(s.owner);
                            lastSubjectCalls[0] = trace[0].calls();
                            lastSubjectCalls[1] = trace[2].calls();
                        } else if (switched[0]) {
                            callsPerTickAfter.add(trace[0].calls() - lastSubjectCalls[0]);
                            callsPerTickAfter.add(trace[2].calls() - lastSubjectCalls[1]);
                            lastSubjectCalls[0] = trace[0].calls();
                            lastSubjectCalls[1] = trace[2].calls();
                        }
                        boolean all = true;
                        for (int i = 0; i < 2; i++) {
                            all &= trace[i].detection >= 0 && trace[i].calls() > trace[i].detection + WAITING_AGAIN;
                        }
                        for (int i = 2; i < 4; i++) {
                            all &= inserted[i] >= 0 && trace[i].calls() > inserted[i] + VAULT_DONE;
                        }
                        if (all) {
                            done[0] = true;
                        }
                        return all;
                    });
                }))
                .thenWaitUntil(() -> helper.assertTrue(done[0], "waiting for the timelines"))
                .thenExecute(s.fx.step(() -> {
                    s.after = null;
                    helper.assertTrue(TickProbe.takeError() == null, "probe task failed");
                    helper.assertTrue(wrong.isEmpty(), "key insertion: " + wrong);
                    String[] name = {"trial spawner in the field", "control trial spawner", "vault in the field",
                            "control vault"};
                    for (int i = 0; i < 4; i++) {
                        trace[i].assertOwnTimeCountsCalls(helper, name[i]);
                    }
                    List<Integer> trialSubject = trialEvents(helper, trace[0], name[0]);
                    List<Integer> trialControl = trialEvents(helper, trace[1], name[1]);
                    List<Integer> expectedTrial = List.of(FIRST_SPAWN, SECOND_SPAWN, MOBS_GONE, SHUTTER_OPEN,
                            REWARD_EJECTED, COOLDOWN_STATE, WAITING_AGAIN);
                    helper.assertValueEqual(trialControl, expectedTrial, "control trial spawner's calls after detection");
                    helper.assertValueEqual(trialSubject, trialControl, "trial spawner's calls after detection");
                    List<Integer> expectedVault = List.of(switchOff ? 1 : VAULT_ACTIVE, UNLOCKED, EJECTION_1,
                            EJECTION_2, VAULT_DONE);
                    List<Integer> vaultSubject = vaultEvents(helper, trace[2], inserted[2], name[2]);
                    List<Integer> vaultControl = vaultEvents(helper, trace[3], inserted[3], name[3]);
                    LocalTime.LOGGER.info("W4e timeline (rate {}, switch off {}): trial in {}, control {}; vault in {},"
                            + " control {}; switched at {}; subject offsets {} and {}", rate, switchOff, trialSubject,
                            trialControl, vaultSubject, vaultControl, java.util.Arrays.toString(switchedAt),
                            BlockOwnTime.offsetOf(be[0]), BlockOwnTime.offsetOf(be[2]));
                    helper.assertValueEqual(vaultControl, expectedVault, "control vault's calls");
                    helper.assertValueEqual(vaultSubject, vaultControl, "vault's calls");
                    if (switchOff) {
                        helper.assertTrue(switchedAt[0] > FIRST_SPAWN && switchedAt[0] < SECOND_SPAWN,
                                "field ended during the spawn delay: " + switchedAt[0] + " calls after detection");
                        helper.assertTrue(switchedAt[1] > EJECTION_1 && switchedAt[1] < EJECTION_2,
                                "field ended between two ejections: " + switchedAt[1] + " calls after insertion");
                        // The first tick after the switch may still be stepped by the old index; then one per tick.
                        helper.assertTrue(callsPerTickAfter.size() > 40, "ticks after the field ended");
                        for (int k = 2; k < callsPerTickAfter.size(); k++) {
                            helper.assertValueEqual(callsPerTickAfter.get(k), 1,
                                    "calls per tick after the field ended, sample " + k);
                        }
                    }
                }))
                .thenExecute(s::cleanup)
                .thenSucceed();
    }

    /**
     * Calls after detection at which (that is, the call after which) the trial spawner first shows: one mob spawned,
     * two, the reward cooldown state, the shutter open, its one player rewarded, cooldown, waiting for players again.
     * Also checks the detection itself and that {@code cooldownEndsAt} minus own time counts down by one per call.
     */
    private static List<Integer> trialEvents(GameTestHelper helper, Trace t, String name) {
        int d = t.detection;
        helper.assertTrue(d >= 1, name + ": no detection seen");
        Sample atDetection = t.sample(d + 1);
        helper.assertValueEqual(atDetection.b(), 1, name + ": players detected");
        helper.assertValueEqual(atDetection.r1(), (long) FIRST_SPAWN - 1, name + ": spawn delay after detection");
        List<Integer> events = new ArrayList<>();
        events.add(after(t, d, x -> x.a() >= 1));
        events.add(after(t, d, x -> x.a() >= 2));
        events.add(after(t, d, x -> x.state() == TrialSpawnerState.WAITING_FOR_REWARD_EJECTION));
        events.add(after(t, d, x -> x.state() == TrialSpawnerState.EJECTING_REWARD));
        events.add(after(t, d, x -> x.state() == TrialSpawnerState.EJECTING_REWARD && x.b() == 0));
        events.add(after(t, d, x -> x.state() == TrialSpawnerState.COOLDOWN));
        events.add(after(t, d, x -> x.state() == TrialSpawnerState.WAITING_FOR_PLAYERS));
        for (int k = MOBS_GONE + 1; k <= WAITING_AGAIN; k++) {
            helper.assertValueEqual(t.sample(d + k).r2(), (long) (COOLDOWN_LENGTH - (k - MOBS_GONE)),
                    name + ": cooldown end minus own time before call " + k + " after detection");
        }
        return events;
    }

    /** Calls from placement after which the vault is active, then calls after the insertion to each event. */
    private static List<Integer> vaultEvents(GameTestHelper helper, Trace t, int inserted, String name) {
        helper.assertTrue(inserted >= 0, name + ": no key inserted");
        List<Integer> events = new ArrayList<>();
        events.add(after(t, 0, x -> x.state() == VaultState.ACTIVE));
        helper.assertValueEqual(t.sample(inserted + 1).state(), VaultState.UNLOCKING, name + ": after insertion");
        helper.assertValueEqual(t.sample(inserted + 1).r1(), (long) UNLOCKED - 1, name + ": unlock delay");
        events.add(after(t, inserted, x -> x.state() == VaultState.EJECTING));
        events.add(after(t, inserted, x -> x.state() == VaultState.EJECTING && x.a() == 1));
        events.add(after(t, inserted, x -> x.state() == VaultState.EJECTING && x.a() == 0));
        events.add(after(t, inserted, x -> x.state() == VaultState.INACTIVE));
        return events;
    }

    /** The first call {@code from + k} (k >= 1) after which {@code test} holds, as {@code k}; -1 if never. */
    private static int after(Trace t, int from, Predicate<Sample> test) {
        for (int n = from + 1; n < t.calls(); n++) {
            if (test.test(t.sample(n + 1))) {
                return n - from;
            }
        }
        return -1;
    }

    // ---------------------------------------------------------------------------------------------------------------
    // 5. Save and load

    /**
     * A trial spawner and a vault in a 4x field, with a non-zero offset and a pending deadline each, are saved to NBT:
     * the offset is under {@link BlockOwnTime#TAG}, not in the update tag, and a block entity loaded from the tag (a new one,
     * and the live one after its offset was cleared) has the same offset and deadlines, so the same remaining delay in
     * own time. Controls with offset 0 write no key.
     */
    @GameTest(template = "empty", batch = "localtime_w4e_save", timeoutTicks = TIMEOUT)
    public static void offsetIsSavedAndLoaded(GameTestHelper helper) {
        Setup s = new Setup(helper, FAST);
        BlockPos[] p = new BlockPos[4]; // trial spawner in, vault in, trial spawner out, vault out
        BlockEntity[] be = new BlockEntity[4];
        boolean[] done = new boolean[1];
        List<String> wrong = new ArrayList<>();
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(s.fx.step(() -> {
                    Vec3 c = s.centre();
                    p[0] = at(c, -3, 0);
                    p[1] = at(c, 3, 0);
                    p[2] = at(c, ServerConfig.radius() + 4, 0);
                    p[3] = at(c, ServerConfig.radius() + 8, 0);
                    s.assertInside(p[0], p[1]);
                    s.assertOutside(p[2], p[3]);
                }))
                .thenWaitUntil(() -> {
                    s.assertTicking(p);
                    s.assertTicking(p[0].south(2), p[1].south(2));
                })
                .thenExecute(s.fx.step(() -> {
                    ServerLevel level = s.level();
                    ServerPlayer trialPlayer = s.survivalPlayer(p[0].south(2));
                    ServerPlayer vaultPlayer = s.survivalPlayer(p[1].south(2));
                    be[0] = s.place(p[0], Blocks.TRIAL_SPAWNER.defaultBlockState());
                    configureTrialSpawner((TrialSpawnerBlockEntity) be[0], level);
                    be[1] = s.place(p[1], Blocks.VAULT.defaultBlockState());
                    Gate gate = new Gate(vaultPlayer);
                    gate.open = true;
                    configureVault((VaultBlockEntity) be[1], gate);
                    be[2] = s.place(p[2], Blocks.TRIAL_SPAWNER.defaultBlockState());
                    be[3] = s.place(p[3], Blocks.VAULT.defaultBlockState());
                    helper.assertTrue(trialPlayer.isAlive(), "trial player");
                    TickProbe.everyLevelTick(level, true, () -> {
                        Sample trial = trialSample(be[0]);
                        Sample vault = vaultSample(be[1]);
                        if (trial.state() != TrialSpawnerState.ACTIVE || trial.r1() <= 0 || trial.r1() >= FIRST_SPAWN
                                || vault.state() != VaultState.ACTIVE || vault.r1() <= 0) {
                            return false;
                        }
                        saveAndLoad(level, be, p, wrong);
                        done[0] = true;
                        return true;
                    });
                }))
                .thenWaitUntil(() -> helper.assertTrue(done[0], "waiting for pending deadlines"))
                .thenExecute(s.fx.step(() -> {
                    helper.assertTrue(TickProbe.takeError() == null, "probe task failed");
                    helper.assertTrue(wrong.isEmpty(), "save and load: " + wrong);
                }))
                .thenExecute(s::cleanup)
                .thenSucceed();
    }

    private static void saveAndLoad(ServerLevel level, BlockEntity[] be, BlockPos[] p, List<String> wrong) {
        HolderLookup.Provider registries = level.registryAccess();
        long game = level.getGameTime();
        for (int i = 0; i < 2; i++) {
            BlockEntity b = be[i];
            long offset = BlockOwnTime.offsetOf(b);
            check(wrong, offset > 0, i + ": offset in a 4x field " + offset);
            long[] deadlines = deadlines(b);
            LocalTime.LOGGER.info("W4e save: {} offset {}, deadlines minus own time {}", b.getClass().getSimpleName(),
                    offset, java.util.Arrays.toString(java.util.Arrays.stream(deadlines)
                            .map(d -> d - BlockOwnTime.ownTime(b)).toArray()));
            CompoundTag tag = b.saveWithFullMetadata(registries);
            check(wrong, tag.contains(BlockOwnTime.TAG) && tag.getLong(BlockOwnTime.TAG) == offset,
                    i + ": saved offset " + tag.get(BlockOwnTime.TAG) + ", expected " + offset);
            check(wrong, !b.getUpdateTag(registries).contains(BlockOwnTime.TAG), i + ": offset in the update tag");
            BlockEntity copy = BlockEntity.loadStatic(p[i], level.getBlockState(p[i]), tag, registries);
            check(wrong, copy != null && BlockOwnTime.offsetOf(copy) == offset, i + ": loaded offset");
            if (copy != null) {
                long[] loaded = deadlines(copy);
                for (int k = 0; k < deadlines.length; k++) {
                    // Same offset and same stored deadline: the same delay remains in own time.
                    check(wrong, loaded[k] == deadlines[k], i + ": deadline " + k + " " + loaded[k] + " vs "
                            + deadlines[k]);
                    check(wrong, loaded[k] - (game + BlockOwnTime.offsetOf(copy)) == deadlines[k] - BlockOwnTime.ownTime(b),
                            i + ": remaining delay " + k);
                }
            }
            // The live block entity, its offset cleared, loads it back.
            ((OwnClock.Holder) b).localtime$setTimeOffset(0L);
            b.loadWithComponents(tag, registries);
            check(wrong, BlockOwnTime.offsetOf(b) == offset, i + ": offset loaded into the live block entity");
            long[] reloaded = deadlines(b);
            for (int k = 0; k < deadlines.length; k++) {
                check(wrong, reloaded[k] == deadlines[k], i + ": live deadline " + k);
            }
        }
        for (int i = 2; i < 4; i++) {
            check(wrong, BlockOwnTime.offsetOf(be[i]) == 0L, i + ": control offset");
            check(wrong, !be[i].saveWithFullMetadata(registries).contains(BlockOwnTime.TAG), i + ": control wrote the key");
        }
    }

    /** Trial spawner: next spawn, cooldown end. Vault: state updating resumes at. */
    private static long[] deadlines(BlockEntity b) {
        if (b instanceof TrialSpawnerBlockEntity t) {
            TrialSpawnerData data = t.getTrialSpawner().getData();
            return new long[] {getLong(data, TrialSpawnerData.class, "nextMobSpawnsAt"),
                    getLong(data, TrialSpawnerData.class, "cooldownEndsAt")};
        }
        VaultServerData data = serverData((VaultBlockEntity) b);
        return new long[] {getLong(data, VaultServerData.class, "stateUpdatingResumesAt")};
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Trial spawner and vault pieces

    /**
     * Vanilla config fields, loaded as NBT: an armor stand at a fixed position two blocks above the spawner (no
     * gravity), two mobs in all and at a time, 20 ticks between spawns, no reward loot, a 100-tick cooldown and a
     * player range of 3. The spawner ignores the peaceful difficulty and the mob-spawning rule (vanilla's test hook).
     */
    @SuppressWarnings("removal") // vanilla's own GameTest hook
    private static void configureTrialSpawner(TrialSpawnerBlockEntity spawner, ServerLevel level) {
        BlockPos pos = spawner.getBlockPos();
        CompoundTag config = new CompoundTag();
        config.putFloat("total_mobs", 2.0F);
        config.putFloat("simultaneous_mobs", 2.0F);
        config.putFloat("total_mobs_added_per_player", 0.0F);
        config.putFloat("simultaneous_mobs_added_per_player", 0.0F);
        config.putInt("ticks_between_spawn", SECOND_SPAWN - FIRST_SPAWN);
        config.put("loot_tables_to_eject", new ListTag());
        CompoundTag entity = new CompoundTag();
        entity.putString("id", "minecraft:armor_stand");
        ListTag xyz = new ListTag();
        xyz.add(DoubleTag.valueOf(pos.getX() + 0.5));
        xyz.add(DoubleTag.valueOf(pos.getY() + 2.0));
        xyz.add(DoubleTag.valueOf(pos.getZ() + 0.5));
        entity.put("Pos", xyz);
        entity.putBoolean("NoGravity", true);
        CompoundTag spawnData = new CompoundTag();
        spawnData.put("entity", entity);
        CompoundTag tag = new CompoundTag();
        tag.put("normal_config", config);
        tag.putInt("target_cooldown_length", COOLDOWN_LENGTH);
        tag.putInt("required_player_range", 3);
        tag.put("spawn_data", spawnData);
        spawner.loadWithComponents(tag, level.registryAccess());
        spawner.getTrialSpawner().overridePeacefulAndMobSpawnRule();
    }

    /** Loot of a potted dandelion (a flower pot and a dandelion: two ejections), a trial key, only {@code gate}. */
    private static void configureVault(VaultBlockEntity vault, Gate gate) {
        vault.setConfig(new VaultConfig(Blocks.POTTED_DANDELION.getLootTable(), 4.0, 4.5,
                new ItemStack(Items.TRIAL_KEY), Optional.empty(), PlayerDetector.INCLUDING_CREATIVE_PLAYERS, gate));
    }

    /** The player inserts a key through the block's own use, outside the ticker; checks it works exactly once. */
    private static void insertKey(ServerLevel level, BlockPos pos, VaultBlockEntity vault, ServerPlayer player,
            List<String> wrong) {
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.TRIAL_KEY, 2));
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.SOUTH, pos, false);
        long own = BlockOwnTime.ownTime(vault);
        ItemInteractionResult result = level.getBlockState(pos)
                .useItemOn(player.getMainHandItem(), level, player, InteractionHand.MAIN_HAND, hit);
        VaultServerData data = serverData(vault);
        check(wrong, result == ItemInteractionResult.SUCCESS, pos + ": use result " + result);
        check(wrong, player.getMainHandItem().getCount() == 1, pos + ": keys left " + player.getMainHandItem());
        check(wrong, vaultState(level, pos) == VaultState.UNLOCKING, pos + ": state " + vaultState(level, pos));
        check(wrong, itemsToEject(vault) == 2, pos + ": items to eject " + itemsToEject(vault));
        check(wrong, getLong(data, VaultServerData.class, "stateUpdatingResumesAt") - own == UNLOCKED,
                pos + ": unlocking ends " + (getLong(data, VaultServerData.class, "stateUpdatingResumesAt") - own)
                        + " after own time");
        @SuppressWarnings("unchecked")
        Set<UUID> rewarded = (Set<UUID>) get(data, VaultServerData.class, "rewardedPlayers");
        check(wrong, rewarded.contains(player.getUUID()), pos + ": player not rewarded");
        // A second use with the remaining key changes nothing.
        level.getBlockState(pos).useItemOn(player.getMainHandItem(), level, player, InteractionHand.MAIN_HAND, hit);
        check(wrong, player.getMainHandItem().getCount() == 1, pos + ": second use took a key");
        check(wrong, itemsToEject(vault) == 2, pos + ": second use changed the items " + itemsToEject(vault));
    }

    @SuppressWarnings("unchecked")
    private static void removeMobs(TrialSpawnerBlockEntity spawner, ServerLevel level) {
        Set<UUID> mobs = (Set<UUID>) get(spawner.getTrialSpawner().getData(), TrialSpawnerData.class, "currentMobs");
        for (UUID id : mobs) {
            Entity e = level.getEntity(id);
            if (e != null) {
                e.discard();
            }
        }
    }

    /** The trial spawner just before a call: state, mobs spawned, players detected, next spawn and cooldown left. */
    private static Sample trialSample(BlockEntity b) {
        TrialSpawnerBlockEntity t = (TrialSpawnerBlockEntity) b;
        TrialSpawnerData data = t.getTrialSpawner().getData();
        long own = BlockOwnTime.ownTime(b);
        Set<?> detected = (Set<?>) get(data, TrialSpawnerData.class, "detectedPlayers");
        return new Sample(t.getBlockState().getValue(BlockStateProperties.TRIAL_SPAWNER_STATE),
                (int) get(data, TrialSpawnerData.class, "totalMobsSpawned"), detected.size(),
                getLong(data, TrialSpawnerData.class, "nextMobSpawnsAt") - own,
                getLong(data, TrialSpawnerData.class, "cooldownEndsAt") - own, own);
    }

    /** The vault just before a call: state, items left to eject, state updating resumes in. */
    private static Sample vaultSample(BlockEntity b) {
        VaultBlockEntity v = (VaultBlockEntity) b;
        long own = BlockOwnTime.ownTime(b);
        return new Sample(v.getBlockState().getValue(VaultBlock.STATE), itemsToEject(v), 0,
                getLong(serverData(v), VaultServerData.class, "stateUpdatingResumesAt") - own, 0L, own);
    }

    private static VaultState vaultState(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.hasProperty(VaultBlock.STATE) ? state.getValue(VaultBlock.STATE) : null;
    }

    private static VaultServerData serverData(VaultBlockEntity vault) {
        VaultServerData data = vault.getServerData();
        if (data == null) {
            // A block entity loaded outside a level has no server data getter; read the field.
            data = (VaultServerData) get(vault, VaultBlockEntity.class, "serverData");
        }
        return data;
    }

    private static int itemsToEject(VaultBlockEntity vault) {
        return ((List<?>) get(serverData(vault), VaultServerData.class, "itemsToEject")).size();
    }

    private static Object get(Object target, Class<?> owner, String name) {
        try {
            java.lang.reflect.Field f = owner.getDeclaredField(name);
            f.setAccessible(true);
            return f.get(target);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("cannot read " + owner.getSimpleName() + "." + name, e);
        }
    }

    private static long getLong(Object target, Class<?> owner, String name) {
        return (long) get(target, owner, name);
    }

    private static void check(List<String> failures, boolean ok, String what) {
        if (!ok && failures.size() < 20) {
            failures.add(what);
        }
    }

    private static BlockPos at(Vec3 centre, double dx, double dz) {
        return BlockPos.containing(centre.x + dx, centre.y + HEIGHT, centre.z + dz);
    }

    /** One block entity's state just before a ticker call: two counts and two remaining delays, and its own time. */
    private record Sample(Object state, int a, int b, long r1, long r2, long own) {
    }

    /** The samples of one block entity, one per ticker call; sample {@code n} (from 1) is taken before call n. */
    private static final class Trace {
        private final List<Sample> samples = new ArrayList<>();
        int detection = -1;

        int record(Sample s) {
            samples.add(s);
            return samples.size();
        }

        int calls() {
            return samples.size();
        }

        Sample sample(int n) {
            return samples.get(n - 1);
        }

        Object state(int n) {
            return sample(n).state();
        }

        void assertOwnTimeCountsCalls(GameTestHelper helper, String name) {
            for (int n = 2; n <= samples.size(); n++) {
                helper.assertValueEqual(sample(n).own() - sample(n - 1).own(), 1L,
                        name + ": own time from call " + (n - 1) + " to call " + n);
            }
        }
    }

    /**
     * A vanilla {@code PlayerDetector.EntitySelector} that offers one player, once {@link #open}. The vault's own
     * detector still applies its range and spectator checks.
     */
    private static final class Gate implements PlayerDetector.EntitySelector {
        private final Player player;
        boolean open;

        Gate(Player player) {
            this.player = player;
        }

        @Override
        public List<? extends Player> getPlayers(ServerLevel level, Predicate<? super Player> predicate) {
            return open && predicate.test(player) ? List.of(player) : List.of();
        }

        @Override
        public <T extends Entity> List<T> getEntities(ServerLevel level, EntityTypeTest<Entity, T> typeTest,
                AABB boundingBox, Predicate<? super T> predicate) {
            return List.of();
        }
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Fixture

    /** One test's fixture: the shared {@link TestFixture}, the owner with an active field, placed blocks, observer. */
    private static final class Setup {
        final GameTestHelper helper;
        final TestFixture fx;
        final ServerPlayer owner;
        private final List<BlockPos> placed = new ArrayList<>();
        Consumer<BlockEntity> after;
        private Vec3 centre;

        Setup(GameTestHelper helper, int rate) {
            this.helper = helper;
            helper.testInfo.addListener(new GameTestListener() {
                @Override
                public void testStructureLoaded(GameTestInfo testInfo) {
                }

                @Override
                public void testPassed(GameTestInfo test, GameTestRunner runner) {
                    cleanupOwn();
                }

                @Override
                public void testFailed(GameTestInfo test, GameTestRunner runner) {
                    cleanupOwn();
                }

                @Override
                public void testAddedForRerun(GameTestInfo oldTest, GameTestInfo newTest, GameTestRunner runner) {
                }
            });
            this.fx = new TestFixture(helper);
            this.owner = fx.player(true);
            helper.assertValueEqual(fx.manager.activate(owner, rate), ActivationResult.ACTIVATED, "activation");
            BlockEntityStepper.setObserver(be -> {
                Consumer<BlockEntity> a = after;
                if (a != null) {
                    a.accept(be);
                }
            });
        }

        ServerLevel level() {
            return helper.getLevel();
        }

        Vec3 centre() {
            FieldIndex index = fx.index();
            helper.assertValueEqual(index.size(), 1, "fields in the index");
            Field f = index.fields().get(0);
            centre = new Vec3(f.x(), f.y(), f.z());
            fx.forceChunksAround(centre, ServerConfig.radius() + 16);
            return centre;
        }

        /**
         * A second field far from the test blocks (48 blocks south, 1/4x), so the level keeps its block-entity stepper
         * and the observer still sees every call once the test's own field has ended.
         */
        void keepStepperAlive() {
            ServerPlayer keeper = fx.player(true);
            Vec3 at = centre.add(0, 0, 48);
            fx.forceChunksAround(at, 2);
            keeper.moveTo(at.x, at.y, at.z, 0.0F, 0.0F);
            helper.assertValueEqual(fx.manager.activate(keeper, QUARTER), ActivationResult.ACTIVATED,
                    "keeper activation");
        }

        void assertInside(BlockPos... positions) {
            for (BlockPos p : positions) {
                helper.assertTrue(fx.index().resolveBlock(p.getX(), p.getY(), p.getZ()) != null, p + " in the field");
            }
        }

        void assertOutside(BlockPos... positions) {
            for (BlockPos p : positions) {
                helper.assertTrue(fx.index().resolveBlock(p.getX(), p.getY(), p.getZ()) == null,
                        p + " outside the field");
            }
        }

        void assertTicking(BlockPos... positions) {
            for (BlockPos p : positions) {
                helper.assertTrue(p != null && level().shouldTickBlocksAt(p), "waiting for block-ticking positions");
            }
        }

        BlockEntity place(BlockPos pos, BlockState state) {
            if (!level().getBlockState(pos).isAir()) {
                throw new IllegalStateException("test position " + pos + " is not air: " + level().getBlockState(pos));
            }
            placed.add(pos.immutable());
            level().setBlock(pos, state, Block.UPDATE_ALL);
            return level().getBlockEntity(pos);
        }

        /** A survival mock player standing on a glass block at {@code feet}; removed by the fixture's clean-up. */
        ServerPlayer survivalPlayer(BlockPos feet) {
            place(feet.below(), Blocks.GLASS.defaultBlockState());
            ServerLevel level = level();
            CommonListenerCookie cookie =
                    CommonListenerCookie.createInitial(new GameProfile(UUID.randomUUID(), "w4e-survivor"), false);
            ServerPlayer p = new ServerPlayer(level.getServer(), level, cookie.gameProfile(), cookie.clientInformation()) {
                @Override
                public boolean isSpectator() {
                    return false;
                }

                @Override
                public boolean isCreative() {
                    return false;
                }
            };
            Connection connection = new Connection(PacketFlow.SERVERBOUND);
            new EmbeddedChannel(connection);
            level.getServer().getPlayerList().placeNewPlayer(connection, p, cookie);
            fx.adopt(p, false);
            p.setGameMode(GameType.SURVIVAL);
            p.setInvulnerable(true);
            p.moveTo(feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5, 0.0F, 0.0F);
            return p;
        }

        void cleanup() {
            cleanupOwn();
            fx.cleanup();
        }

        private void cleanupOwn() {
            BlockEntityStepper.setObserver(null);
            after = null;
            ServerLevel level = level();
            for (BlockPos pos : placed) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                AABB box = new AABB(pos).inflate(8.0);
                for (Entity e : level.getEntitiesOfClass(Entity.class, box,
                        e -> e instanceof ItemEntity || e instanceof ExperienceOrb || e instanceof ArmorStand)) {
                    e.discard();
                }
            }
            placed.clear();
        }
    }
}
