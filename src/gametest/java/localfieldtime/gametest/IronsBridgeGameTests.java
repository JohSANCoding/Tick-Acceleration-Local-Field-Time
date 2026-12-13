package localfieldtime.gametest;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import localfieldtime.LocalFieldTime;
import localfieldtime.compat.irons.IronsBridge;
import localfieldtime.compat.irons.MagicTicker;
import localfieldtime.field.FieldManager;
import localfieldtime.gametest.PlayerStepGameTests.Layout;
import localfieldtime.gametest.PlayerStepGameTests.Rig;
import localfieldtime.gametest.support.GameTest;
import localfieldtime.gametest.support.GameTestHolder;
import localfieldtime.gametest.support.PrefixGameTestTemplate;
import localfieldtime.step.player.PlayerStepper;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * Covers the Iron's Spells bridge without Iron's: a {@link Fake} {@code MagicManager} calls the bridge where the compat
 * hooks would and counts per player its calls, mana pulses and recast advance; the test plays Iron's level-tick
 * listener and forces the bridge on, all undone in clean-up. Rig ({@link PlayerStepGameTests}'s): the subject owns the
 * field, the control stands 48 blocks away outside it.
 */
@GameTestHolder(LocalFieldTime.MODID)
@PrefixGameTestTemplate(false)
public final class IronsBridgeGameTests {
    private static final int QUARTER = 1; // 1/4x
    private static final int FAST = 16; // 4x

    private IronsBridgeGameTests() {
    }

    static final class Counts {
        int calls;
        int pulses;
        int recast;
        /** Calls made by a driven step of this player. */
        int driven;
        /** Calls made while this player was between its own PlayerTickEvent.Pre and Post. */
        int insideOwnStep;
    }

    /** Stand-in for Iron's {@code MagicManager}, active only on the test's level. */
    static final class Fake implements MagicTicker {
        final ServerLevel level;
        final Map<ServerPlayer, Counts> counts = new IdentityHashMap<>();
        final Map<ServerPlayer, Boolean> inside = new IdentityHashMap<>();
        boolean active = true;
        /** Ordinary passes: whether the last one's level had a field, and whether every one got the list unchanged. */
        boolean lastPassHadField;
        boolean allSameList = true;
        /** Server tick count and game time read by the last ordinary pass (what Iron's own pass reads). */
        int lastPassTick;
        long lastPassGameTime;
        /** True from the level's LevelTickEvent.Post until its next Pre: the level tick of this tick is over. */
        boolean levelTickDone;
        /** Runs for each call made by a driven step of a counted player, after the counting; may be null. */
        Consumer<ServerPlayer> onDriven;

        Fake(ServerLevel level) {
            this.level = level;
        }

        Counts of(ServerPlayer p) {
            return counts.computeIfAbsent(p, k -> new Counts());
        }

        @Override
        public void localfieldtime$tick(Level l) {
            if (!active || l != level) {
                return;
            }
            ServerPlayer stepping = IronsBridge.steppingForTests();
            boolean pulse = IronsBridge.pulseClock(level.getServer().getTickCount()) % 10 == 0;
            List<ServerPlayer> original = level.players();
            List<?> pass = IronsBridge.playersForPass(level, original, this);
            if (stepping == null) {
                lastPassTick = level.getServer().getTickCount();
                lastPassGameTime = level.getGameTime();
                lastPassHadField = !FieldManager.indexFor(level).isEmpty();
                if (pass != original) {
                    allSameList = false;
                }
            }
            for (Object o : pass) {
                if (o instanceof ServerPlayer p && counts.containsKey(p)) {
                    Counts c = counts.get(p);
                    c.calls++;
                    if (pulse) {
                        c.pulses++;
                    }
                    if (IronsBridge.recastClock(level.getGameTime()) % 2 == 0) {
                        c.recast += 2;
                    }
                    if (stepping == p) {
                        c.driven++;
                    }
                    if (Boolean.TRUE.equals(inside.get(p))) {
                        c.insideOwnStep++;
                    }
                    if (stepping == p && onDriven != null) {
                        onDriven.accept(p);
                    }
                }
            }
        }
    }

    /** Installs a fake for {@code rig}'s level and forces the bridge on; everything is undone in clean-up. */
    private static Fake install(Rig rig, Boolean followField, ServerPlayer... players) {
        Fake fake = new Fake(rig.level());
        for (ServerPlayer p : players) {
            fake.of(p);
        }
        boolean wasPresent = IronsBridge.presentForTests();
        IronsBridge.resetForTests();
        IronsBridge.setPresentForTests(true);
        IronsBridge.setFollowFieldForTests(followField);
        Consumer<LevelTickEvent.Pre> ironsListener = e -> {
            if (e.getLevel() == fake.level) {
                fake.levelTickDone = false;
            }
            fake.localfieldtime$tick(e.getLevel());
        };
        Consumer<LevelTickEvent.Post> levelDone = e -> {
            if (e.getLevel() == fake.level) {
                fake.levelTickDone = true;
            }
        };
        Consumer<PlayerTickEvent.Pre> enter = e -> {
            if (e.getEntity() instanceof ServerPlayer p && fake.counts.containsKey(p)) {
                fake.inside.put(p, true);
            }
        };
        Consumer<PlayerTickEvent.Post> leave = e -> {
            if (e.getEntity() instanceof ServerPlayer p && fake.counts.containsKey(p)) {
                fake.inside.put(p, false);
            }
        };
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, LevelTickEvent.Pre.class, ironsListener);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, PlayerTickEvent.Pre.class, enter);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, PlayerTickEvent.Post.class, leave);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, LevelTickEvent.Post.class, levelDone);
        rig.fx.onCleanup(() -> {
            fake.active = false;
            fake.onDriven = null;
            NeoForge.EVENT_BUS.unregister(ironsListener);
            NeoForge.EVENT_BUS.unregister(levelDone);
            NeoForge.EVENT_BUS.unregister(enter);
            NeoForge.EVENT_BUS.unregister(leave);
            IronsBridge.setFollowFieldForTests(null);
            IronsBridge.setPresentForTests(wasPresent);
            IronsBridge.resetForTests();
        });
        return fake;
    }

    /**
     * Per server tick, after the connection ticks: each player's living steps and fake calls, and whether the ordinary
     * pass saw a field. {@code onTick} runs after each sample with the number of ticks recorded.
     */
    static final class Record {
        final Fake fake;
        final ServerPlayer[] players;
        final int ticks;
        final int[] lastSteps;
        final int[] lastCalls;
        final List<List<Integer>> steps = new ArrayList<>();
        final List<List<Integer>> calls = new ArrayList<>();
        final List<Boolean> hadField = new ArrayList<>();
        /** Per player and tick: mana pulses, and recast advance in steps of 2 (counted as 1). */
        final List<List<Integer>> pulses = new ArrayList<>();
        final List<List<Integer>> recasts = new ArrayList<>();
        /** Per tick: the server tick count and game time Iron's own pass would read (at the ordinary pass). */
        final List<Integer> passTick = new ArrayList<>();
        final List<Long> passGameTime = new ArrayList<>();
        final int[] lastPulses;
        final int[] lastRecast;
        final java.util.function.IntConsumer onTick;
        int taken;

        Record(Fake fake, int ticks, java.util.function.IntConsumer onTick, ServerPlayer... players) {
            this.fake = fake;
            this.players = players;
            this.ticks = ticks;
            this.onTick = onTick;
            lastSteps = new int[players.length];
            lastCalls = new int[players.length];
            lastPulses = new int[players.length];
            lastRecast = new int[players.length];
            for (int i = 0; i < players.length; i++) {
                lastSteps[i] = PlayerProbe.steps(players[i]);
                lastCalls[i] = fake.of(players[i]).calls;
                lastPulses[i] = fake.of(players[i]).pulses;
                lastRecast[i] = fake.of(players[i]).recast;
                steps.add(new ArrayList<>());
                calls.add(new ArrayList<>());
                pulses.add(new ArrayList<>());
                recasts.add(new ArrayList<>());
            }
            ConnectionDriver.afterEachServerTick(this::take);
        }

        private boolean take() {
            for (int i = 0; i < players.length; i++) {
                int s = PlayerProbe.steps(players[i]);
                int c = fake.of(players[i]).calls;
                steps.get(i).add(s - lastSteps[i]);
                calls.get(i).add(c - lastCalls[i]);
                lastSteps[i] = s;
                lastCalls[i] = c;
                Counts k = fake.of(players[i]);
                pulses.get(i).add(k.pulses - lastPulses[i]);
                recasts.get(i).add((k.recast - lastRecast[i]) / 2);
                lastPulses[i] = k.pulses;
                lastRecast[i] = k.recast;
            }
            hadField.add(fake.lastPassHadField);
            passTick.add(fake.lastPassTick);
            passGameTime.add(fake.lastPassGameTime);
            taken++;
            if (onTick != null) {
                onTick.accept(taken);
            }
            return taken >= ticks;
        }

        boolean done() {
            return taken >= ticks;
        }
    }

    private static void assertDone(GameTestHelper helper, Record r) {
        helper.assertTrue(r != null && r.done(), "waiting for server ticks");
    }

    private static int sum(List<Integer> values) {
        int s = 0;
        for (int v : values) {
            s += v;
        }
        return s;
    }

    // ------------------------------------------------------------------------------------------------------------
    // 1. 4x field

    /**
     * 20 ticks at 4x: 80 living steps, 80 calls each inside its own step, a pulse every 10th magic step (8), recast
     * every 2nd (40 x 2 = 80). The control, driven too because its level has a field: 20 calls, 2 pulses, recast 20.
     */
    @GameTest(template = "empty", batch = "localfieldtime_irons_bridge_fast", timeoutTicks = 400)
    public static void fastFieldDrivesMagicPerLivingStep(GameTestHelper helper) {
        Rig rig = new Rig(helper);
        ServerPlayer subject = rig.player("lt-subject", true, rig.subjectFeet(), Layout.FLOOR);
        ServerPlayer control = rig.player("lt-control", false, rig.controlFeet(), Layout.FLOOR);
        Fake[] fake = new Fake[1];
        Record[] rec = new Record[1];
        int ticks = 20;
        helper.startSequence()
                .thenWaitUntil(() -> rig.assertReady(subject, control))
                .thenIdle(2)
                .thenExecute(rig.fx.step(() -> {
                    fake[0] = install(rig, null, subject, control);
                    rig.fx.activate(subject, FAST);
                    rec[0] = new Record(fake[0], ticks, null, subject, control);
                }))
                .thenWaitUntil(() -> assertDone(helper, rec[0]))
                .thenExecute(rig.fx.step(() -> {
                    rig.assertNoErrors();
                    Counts s = fake[0].of(subject);
                    Counts c = fake[0].of(control);
                    helper.assertValueEqual(sum(rec[0].steps.get(0)), 80, "subject living steps in 20 ticks");
                    helper.assertValueEqual(s.calls, 80, "subject calls");
                    helper.assertValueEqual(s.pulses, 8, "subject mana pulses");
                    helper.assertValueEqual(s.recast, 80, "subject recast advance");
                    helper.assertValueEqual(s.driven, 80, "subject calls from driven steps");
                    helper.assertValueEqual(s.insideOwnStep, 80, "subject calls inside its own living steps");
                    helper.assertValueEqual(rec[0].calls.get(0), rec[0].steps.get(0),
                            "subject calls per tick equal its living steps per tick");
                    helper.assertValueEqual(c.calls, 20, "control calls");
                    helper.assertValueEqual(c.pulses, 2, "control mana pulses");
                    helper.assertValueEqual(c.recast, 20, "control recast advance");
                    helper.assertValueEqual(rec[0].calls.get(1), PlayerStepGameTests.repeat(1, ticks),
                            "control calls per tick");
                }))
                .thenExecute(rig.fx::cleanup)
                .thenSucceed();
    }

    // ------------------------------------------------------------------------------------------------------------
    // 2. 1/4x field

    /**
     * 40 ticks at 1/4x from phase 0 give 10 living steps: 10 calls inside its own steps, 1 pulse (magic step 10),
     * recast on steps 2, 4, 6, 8 and 10 (10).
     */
    @GameTest(template = "empty", batch = "localfieldtime_irons_bridge_quarter", timeoutTicks = 400)
    public static void slowFieldDrivesMagicPerLivingStep(GameTestHelper helper) {
        Rig rig = new Rig(helper);
        ServerPlayer subject = rig.player("lt-subject", true, rig.subjectFeet(), Layout.FLOOR);
        Fake[] fake = new Fake[1];
        Record[] rec = new Record[1];
        int ticks = 40;
        helper.startSequence()
                .thenWaitUntil(() -> rig.assertReady(subject))
                .thenIdle(2)
                .thenExecute(rig.fx.step(() -> {
                    fake[0] = install(rig, null, subject);
                    rig.fx.activate(subject, QUARTER);
                    rec[0] = new Record(fake[0], ticks, null, subject);
                }))
                .thenWaitUntil(() -> assertDone(helper, rec[0]))
                .thenExecute(rig.fx.step(() -> {
                    rig.assertNoErrors();
                    Counts s = fake[0].of(subject);
                    helper.assertValueEqual(sum(rec[0].steps.get(0)), 10, "subject living steps in 40 ticks");
                    helper.assertValueEqual(s.calls, 10, "subject calls");
                    helper.assertValueEqual(s.pulses, 1, "subject mana pulses");
                    helper.assertValueEqual(s.recast, 10, "subject recast advance");
                    helper.assertValueEqual(s.insideOwnStep, 10, "subject calls inside its own living steps");
                    helper.assertValueEqual(rec[0].calls.get(0), rec[0].steps.get(0),
                            "subject calls per tick equal its living steps per tick");
                }))
                .thenExecute(rig.fx::cleanup)
                .thenSucceed();
    }

    // ------------------------------------------------------------------------------------------------------------
    // 3. No field, 4. switch off

    /** No field in the level: the pass list comes back unchanged; one ordinary call per tick each. */
    @GameTest(template = "empty", batch = "localfieldtime_irons_bridge_none", timeoutTicks = 400)
    public static void noFieldLeavesIronsPassAlone(GameTestHelper helper) {
        ordinaryOnly(helper, false);
    }

    /** {@code ironsSpellsFollowField} false with a 4x field: one ordinary call per tick each. */
    @GameTest(template = "empty", batch = "localfieldtime_irons_bridge_off", timeoutTicks = 400)
    public static void switchOffLeavesIronsPassAlone(GameTestHelper helper) {
        ordinaryOnly(helper, true);
    }

    private static void ordinaryOnly(GameTestHelper helper, boolean fieldWithSwitchOff) {
        Rig rig = new Rig(helper);
        ServerPlayer subject = rig.player("lt-subject", true, rig.subjectFeet(), Layout.FLOOR);
        ServerPlayer control = rig.player("lt-control", false, rig.controlFeet(), Layout.FLOOR);
        Fake[] fake = new Fake[1];
        Record[] rec = new Record[1];
        int ticks = 20;
        helper.startSequence()
                .thenWaitUntil(() -> rig.assertReady(subject, control))
                .thenIdle(2)
                .thenExecute(rig.fx.step(() -> {
                    fake[0] = install(rig, fieldWithSwitchOff ? Boolean.FALSE : null, subject, control);
                    if (fieldWithSwitchOff) {
                        rig.fx.activate(subject, FAST);
                    }
                    rec[0] = new Record(fake[0], ticks, null, subject, control);
                }))
                .thenWaitUntil(() -> assertDone(helper, rec[0]))
                .thenExecute(rig.fx.step(() -> {
                    rig.assertNoErrors();
                    String what = fieldWithSwitchOff ? " (switch off, 4x field)" : " (no field)";
                    if (fieldWithSwitchOff) {
                        helper.assertValueEqual(sum(rec[0].steps.get(0)), 80, "subject living steps" + what);
                        helper.assertTrue(rec[0].hadField.stream().allMatch(b -> b), "the level had a field" + what);
                    } else {
                        helper.assertTrue(fake[0].allSameList, "playersForPass returned the same list object" + what);
                        helper.assertTrue(rec[0].hadField.stream().noneMatch(b -> b), "the level had no field" + what);
                    }
                    for (int i = 0; i < 2; i++) {
                        ServerPlayer p = rec[0].players[i];
                        Counts c = fake[0].of(p);
                        helper.assertValueEqual(rec[0].calls.get(i), PlayerStepGameTests.repeat(1, ticks),
                                p.getGameProfile().name() + " calls per tick" + what);
                        helper.assertValueEqual(c.driven, 0, p.getGameProfile().name() + " driven calls" + what);
                    }
                    helper.assertValueEqual(IronsBridge.drivenStepsForTests(), 0, "driven steps" + what);
                }))
                .thenExecute(rig.fx::cleanup)
                .thenSucceed();
    }

    // ------------------------------------------------------------------------------------------------------------
    // 5. Field switched on and off during the run

    /**
     * A 4x field is in the index for ticks 11 to 30 of 40. Each player's calls equal its living steps in ticks whose
     * ordinary pass saw a field and 1 otherwise; the 1x control gets exactly 1 every tick, never 0 or 2.
     */
    @GameTest(template = "empty", batch = "localfieldtime_irons_bridge_toggle", timeoutTicks = 400)
    public static void fieldOnAndOffKeepsOneMechanismPerTick(GameTestHelper helper) {
        Rig rig = new Rig(helper);
        ServerPlayer subject = rig.player("lt-subject", true, rig.subjectFeet(), Layout.FLOOR);
        ServerPlayer control = rig.player("lt-control", false, rig.controlFeet(), Layout.FLOOR);
        Fake[] fake = new Fake[1];
        Record[] rec = new Record[1];
        int ticks = 40;
        helper.startSequence()
                .thenWaitUntil(() -> rig.assertReady(subject, control))
                .thenIdle(2)
                .thenExecute(rig.fx.step(() -> {
                    fake[0] = install(rig, null, subject, control);
                    rec[0] = new Record(fake[0], ticks, n -> {
                        if (n == 10) {
                            rig.fx.activate(subject, FAST);
                        } else if (n == 30) {
                            rig.fx.manager.deactivate(subject);
                        }
                    }, subject, control);
                }))
                .thenWaitUntil(() -> assertDone(helper, rec[0]))
                .thenExecute(rig.fx.step(() -> {
                    rig.assertNoErrors();
                    List<Boolean> had = rec[0].hadField;
                    List<Boolean> expectedHad = new ArrayList<>();
                    for (int t = 1; t <= ticks; t++) {
                        expectedHad.add(t > 10 && t <= 30);
                    }
                    helper.assertValueEqual(had, expectedHad, "ticks in which the level had a field");
                    for (int i = 0; i < 2; i++) {
                        List<Integer> expected = new ArrayList<>();
                        for (int t = 0; t < ticks; t++) {
                            expected.add(had.get(t) ? rec[0].steps.get(i).get(t) : 1);
                        }
                        helper.assertValueEqual(rec[0].calls.get(i), expected,
                                rec[0].players[i].getGameProfile().name()
                                        + " calls per tick (living steps with a field, else 1)");
                    }
                    helper.assertValueEqual(rec[0].calls.get(1), PlayerStepGameTests.repeat(1, ticks),
                            "control calls per tick");
                    helper.assertValueEqual(sum(rec[0].calls.get(0)), 20 + 80,
                            "subject calls: 1 per tick for 20 ticks without a field, 4 per tick for 20 with one");
                }))
                .thenExecute(rig.fx::cleanup)
                .thenSucceed();
    }

    // ------------------------------------------------------------------------------------------------------------
    // 6. A teleport made inside a driven step is not put back by the step's position wrapper

    /** 4x field: the fake teleports the subject 5 blocks east in the first driven step of a tick (a round step). */
    @GameTest(template = "empty", batch = "localfieldtime_irons_bridge_tp_first", timeoutTicks = 400)
    public static void teleportInFirstDrivenStepStays(GameTestHelper helper) {
        teleportStays(helper, true);
    }

    /** 4x field: the same in the last driven step of a tick (the connection path). */
    @GameTest(template = "empty", batch = "localfieldtime_irons_bridge_tp_last", timeoutTicks = 400)
    public static void teleportInLastDrivenStepStays(GameTestHelper helper) {
        teleportStays(helper, false);
    }

    /**
     * In the third tick of a 4x field the fake teleports the subject 5 blocks east, onto a floor, in the first or last
     * driven step; the mock client never acknowledges it. The position must be the destination after that step's
     * wrapper, at the end of the tick and at the end of the next.
     */
    private static void teleportStays(GameTestHelper helper, boolean first) {
        Rig rig = new Rig(helper);
        ServerPlayer subject = rig.player("lt-subject", true, rig.subjectFeet(), Layout.FLOOR);
        rig.floor(rig.subjectFeet().east(5));
        Fake[] fake = new Fake[1];
        int[] target = {-1};
        int[] tick = {-1};
        int[] k = {0};
        int[] at = {0, 0}; // step index of the teleport, planned steps that tick
        boolean[] inLevelTick = new boolean[1];
        Vec3[] origin = new Vec3[1];
        Vec3[] dest = new Vec3[1];
        Vec3[] afterWrapper = new Vec3[1];
        Vec3[] endOfTick = new Vec3[1];
        Vec3[] nextTick = new Vec3[1];
        helper.startSequence()
                .thenWaitUntil(() -> rig.assertReady(subject))
                .thenIdle(2)
                .thenExecute(rig.fx.step(() -> {
                    fake[0] = install(rig, null, subject);
                    rig.fx.activate(subject, FAST);
                    target[0] = rig.fx.server.getTickCount() + 3;
                    fake[0].onDriven = p -> {
                        int t = p.level().getServer().getTickCount();
                        if (t != tick[0]) {
                            tick[0] = t;
                            k[0] = 0;
                        }
                        k[0]++;
                        int planned = PlayerStepper.stepsThisTick(p);
                        if (t == target[0] && origin[0] == null && k[0] == (first ? 1 : planned)) {
                            origin[0] = p.position();
                            dest[0] = origin[0].add(5, 0, 0);
                            at[0] = k[0];
                            at[1] = planned;
                            inLevelTick[0] = !fake[0].levelTickDone;
                            p.teleportTo(dest[0].x, dest[0].y, dest[0].z);
                        }
                    };
                    Consumer<PlayerTickEvent.Pre> nextStep = e -> {
                        if (e.getEntity() == subject && origin[0] != null && afterWrapper[0] == null
                                && subject.level().getServer().getTickCount() == target[0]) {
                            afterWrapper[0] = subject.position();
                        }
                    };
                    NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, PlayerTickEvent.Pre.class, nextStep);
                    rig.fx.onCleanup(() -> NeoForge.EVENT_BUS.unregister(nextStep));
                    ConnectionDriver.afterEachServerTick(() -> {
                        int t = rig.fx.server.getTickCount();
                        if (t == target[0]) {
                            endOfTick[0] = subject.position();
                            if (!first) {
                                afterWrapper[0] = endOfTick[0]; // the connection tick is the last step's wrapper
                            }
                        } else if (t == target[0] + 1) {
                            nextTick[0] = subject.position();
                            return true;
                        }
                        return false;
                    });
                }))
                .thenWaitUntil(() -> helper.assertTrue(nextTick[0] != null, "waiting for server ticks"))
                .thenExecute(rig.fx.step(() -> {
                    rig.assertNoErrors();
                    String which = first ? "first" : "last";
                    helper.assertTrue(origin[0] != null, "the fake teleported in the " + which + " driven step");
                    helper.assertValueEqual(at[1], 4, "planned steps in the teleport tick");
                    helper.assertValueEqual(at[0], first ? 1 : 4, "step index of the teleport");
                    helper.assertValueEqual(inLevelTick[0], first,
                            "the teleport step ran " + (first ? "during" : "after") + " the level tick");
                    helper.assertValueEqual(afterWrapper[0], dest[0], "position at the end of the step's wrapper"
                            + " (origin " + origin[0] + ")");
                    helper.assertValueEqual(endOfTick[0], dest[0], "position at the end of the server tick");
                    helper.assertValueEqual(nextTick[0], dest[0], "position at the end of the next server tick");
                }))
                .thenExecute(rig.fx::cleanup)
                .thenSucceed();
    }

    // ------------------------------------------------------------------------------------------------------------
    // 7. A 1x player's mana pulse and recast phase do not shift when a field appears or disappears

    /**
     * The field is in the index for ticks A to A + 4 with A % 10 == 8 (the window holds a multiple of 10) and B to
     * B + 4 with B % 10 == 1 (none). In every tick the 1x control gets one call, a pulse exactly when the tick count
     * Iron's pass reads is a multiple of 10, and a recast advance exactly when the game time it reads is even.
     */
    @GameTest(template = "empty", batch = "localfieldtime_irons_bridge_phase", timeoutTicks = 400)
    public static void oneTimesPlayerKeepsPulseAndRecastPhase(GameTestHelper helper) {
        Rig rig = new Rig(helper);
        ServerPlayer subject = rig.player("lt-subject", true, rig.subjectFeet(), Layout.FLOOR);
        ServerPlayer control = rig.player("lt-control", false, rig.controlFeet(), Layout.FLOOR);
        Fake[] fake = new Fake[1];
        Record[] rec = new Record[1];
        int[] w = new int[3]; // A, B, first recorded tick
        helper.startSequence()
                .thenWaitUntil(() -> rig.assertReady(subject, control))
                .thenIdle(2)
                .thenExecute(rig.fx.step(() -> {
                    fake[0] = install(rig, null, subject, control);
                    int s = rig.fx.server.getTickCount();
                    int a = s + 3;
                    while (a % 10 != 8) {
                        a++;
                    }
                    int b = a + 8;
                    while (b % 10 != 1) {
                        b++;
                    }
                    w[0] = a;
                    w[1] = b;
                    w[2] = s + 1;
                    int ticks = b + 8 - s;
                    rec[0] = new Record(fake[0], ticks, n -> {
                        int t = rig.fx.server.getTickCount();
                        if (t == w[0] - 1 || t == w[1] - 1) {
                            rig.fx.activate(subject, FAST); // in the index from the next tick on
                        } else if (t == w[0] + 4 || t == w[1] + 4) {
                            rig.fx.manager.deactivate(subject);
                        }
                    }, control);
                }))
                .thenWaitUntil(() -> assertDone(helper, rec[0]))
                .thenExecute(rig.fx.step(() -> {
                    rig.assertNoErrors();
                    Record r = rec[0];
                    List<Boolean> expectedHad = new ArrayList<>();
                    List<Integer> expectedPulse = new ArrayList<>();
                    List<Integer> expectedRecast = new ArrayList<>();
                    List<Integer> expectedTick = new ArrayList<>();
                    for (int i = 0; i < r.taken; i++) {
                        int t = w[2] + i;
                        expectedTick.add(t);
                        expectedHad.add((t >= w[0] && t <= w[0] + 4) || (t >= w[1] && t <= w[1] + 4));
                        expectedPulse.add(r.passTick.get(i) % 10 == 0 ? 1 : 0);
                        expectedRecast.add(r.passGameTime.get(i) % 2 == 0 ? 1 : 0);
                    }
                    helper.assertValueEqual(r.passTick, expectedTick, "server tick of each recorded tick");
                    helper.assertValueEqual(r.hadField, expectedHad, "ticks in which the level had a field");
                    helper.assertValueEqual(r.calls.get(0), PlayerStepGameTests.repeat(1, r.taken),
                            "control calls per tick");
                    helper.assertValueEqual(r.pulses.get(0), expectedPulse,
                            "control pulses per tick (exactly on ticks whose count is a multiple of 10; window A "
                                    + w[0] + ", B " + w[1] + ")");
                    helper.assertValueEqual(r.recasts.get(0), expectedRecast,
                            "control recast advances per tick (exactly on ticks with even game time)");
                    helper.assertTrue(fake[0].of(control).driven > 0, "the control was driven during the windows");
                }))
                .thenExecute(rig.fx::cleanup)
                .thenSucceed();
    }
}
