package localtime.gametest;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import localtime.LocalTime;
import localtime.compat.irons.IronsBridge;
import localtime.compat.irons.MagicTicker;
import localtime.field.FieldManager;
import localtime.gametest.PlayerStepGameTests.Layout;
import localtime.gametest.PlayerStepGameTests.Rig;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * GameTests for unit W7a (Iron's Spells bridge), without Iron's Spells. A {@link Fake} stands in for Iron's
 * {@code MagicManager}: its {@code tick(level)} does what Iron's does, through the bridge's public methods (the values
 * the compat hooks H1, H2 and H3 would modify), and counts per player the calls, mana pulses and recast advance. The
 * test plays the part of Iron's own level-tick listener ({@code LevelTickEvent.Pre}, normal priority) and forces the
 * bridge on through its test-only hooks; all are restored in clean-up.
 *
 * <p>Players are survival mock players driven by {@link ConnectionDriver} (see {@link PlayerStepGameTests}): the
 * subject owns the field, the control stands 48 blocks away in the same level, outside it. Each test has its own batch.
 */
@GameTestHolder(LocalTime.MODID)
@PrefixGameTestTemplate(false)
public final class IronsBridgeGameTests {
    private static final int QUARTER = 1; // 1/4x
    private static final int FAST = 16; // 4x

    private IronsBridgeGameTests() {
    }

    /** Per player counts of the fake's work. */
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
        /** Ordinary passes, and those in which the level had a field / the list came back unchanged. */
        int ordinaryPasses;
        boolean lastPassHadField;
        boolean allSameList = true;

        Fake(ServerLevel level) {
            this.level = level;
        }

        Counts of(ServerPlayer p) {
            return counts.computeIfAbsent(p, k -> new Counts());
        }

        @Override
        public void localtime$tick(Level l) {
            if (!active || l != level) {
                return;
            }
            ServerPlayer stepping = IronsBridge.steppingForTests();
            boolean pulse = IronsBridge.pulseClock(level.getServer().getTickCount()) % 10 == 0;
            List<ServerPlayer> original = level.players();
            List<?> pass = IronsBridge.playersForPass(level, original, this);
            if (stepping == null) {
                ordinaryPasses++;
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
        Consumer<LevelTickEvent.Pre> ironsListener = e -> fake.localtime$tick(e.getLevel());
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
        rig.fx.onCleanup(() -> {
            fake.active = false;
            NeoForge.EVENT_BUS.unregister(ironsListener);
            NeoForge.EVENT_BUS.unregister(enter);
            NeoForge.EVENT_BUS.unregister(leave);
            IronsBridge.setFollowFieldForTests(null);
            IronsBridge.setPresentForTests(wasPresent);
            IronsBridge.resetForTests();
        });
        return fake;
    }

    /**
     * Per server tick (sampled after the driven connection ticks): each player's living steps and fake calls in that
     * tick, and whether that tick's ordinary pass saw a field in the level. {@code onTick} runs after each sample with
     * the number of ticks recorded so far.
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
        final java.util.function.IntConsumer onTick;
        int taken;

        Record(Fake fake, int ticks, java.util.function.IntConsumer onTick, ServerPlayer... players) {
            this.fake = fake;
            this.players = players;
            this.ticks = ticks;
            this.onTick = onTick;
            lastSteps = new int[players.length];
            lastCalls = new int[players.length];
            for (int i = 0; i < players.length; i++) {
                lastSteps[i] = PlayerProbe.steps(players[i]);
                lastCalls[i] = fake.of(players[i]).calls;
                steps.add(new ArrayList<>());
                calls.add(new ArrayList<>());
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
            }
            hadField.add(fake.lastPassHadField);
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
     * 4x field, 20 ticks from the first tick of the field: the subject takes 80 living steps and gets 80 calls, all
     * from driven steps, each inside one of its own living steps, as many per tick as living steps; mana pulses on its
     * 10th, 20th ... 80th magic step (8) and recasts advance on every 2nd (40 x 2 = 80). The control, in the same level
     * outside the field, is driven too (its level has a field), one step per tick: 20 calls, 2 pulses, recast 20.
     */
    @GameTest(template = "empty", batch = "localtime_irons_bridge_fast", timeoutTicks = 400)
    public static void fastFieldDrivesMagicPerLivingStep(GameTestHelper helper) {
        Rig rig = new Rig(helper);
        ServerPlayer subject = rig.player("lt-subject", true, rig.subjectFeet(), Layout.FLOOR);
        ServerPlayer control = rig.player("lt-control", false, rig.controlFeet(), Layout.FLOOR);
        Fake[] fake = new Fake[1];
        Record[] rec = new Record[1];
        int ticks = 20;
        helper.startSequence()
                .thenWaitUntil(() -> rig.fx.assertEntityTicking(subject, control))
                .thenIdle(2)
                .thenExecute(rig.fx.step(() -> {
                    fake[0] = install(rig, null, subject, control);
                    rig.activate(subject, FAST);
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
     * 1/4x field, 40 ticks from the first tick of the field (the owner starts from phase 0: one living step every 4th
     * tick, 10 in all): 10 calls, all inside its own steps; 1 pulse (magic step 10); recast advances on steps 2, 4, 6,
     * 8 and 10: 10.
     */
    @GameTest(template = "empty", batch = "localtime_irons_bridge_quarter", timeoutTicks = 400)
    public static void slowFieldDrivesMagicPerLivingStep(GameTestHelper helper) {
        Rig rig = new Rig(helper);
        ServerPlayer subject = rig.player("lt-subject", true, rig.subjectFeet(), Layout.FLOOR);
        Fake[] fake = new Fake[1];
        Record[] rec = new Record[1];
        int ticks = 40;
        helper.startSequence()
                .thenWaitUntil(() -> rig.fx.assertEntityTicking(subject))
                .thenIdle(2)
                .thenExecute(rig.fx.step(() -> {
                    fake[0] = install(rig, null, subject);
                    rig.activate(subject, QUARTER);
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

    /** No field in the level, 20 ticks: the pass list comes back unchanged; one ordinary call per tick each. */
    @GameTest(template = "empty", batch = "localtime_irons_bridge_none", timeoutTicks = 400)
    public static void noFieldLeavesIronsPassAlone(GameTestHelper helper) {
        ordinaryOnly(helper, false);
    }

    /** {@code ironsSpellsFollowField} false (test override) with a 4x field: one ordinary call per tick each. */
    @GameTest(template = "empty", batch = "localtime_irons_bridge_off", timeoutTicks = 400)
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
                .thenWaitUntil(() -> rig.fx.assertEntityTicking(subject, control))
                .thenIdle(2)
                .thenExecute(rig.fx.step(() -> {
                    fake[0] = install(rig, fieldWithSwitchOff ? Boolean.FALSE : null, subject, control);
                    if (fieldWithSwitchOff) {
                        rig.activate(subject, FAST);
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
                                p.getGameProfile().getName() + " calls per tick" + what);
                        helper.assertValueEqual(c.driven, 0, p.getGameProfile().getName() + " driven calls" + what);
                    }
                    helper.assertValueEqual(IronsBridge.drivenStepsForTests(), 0, "driven steps" + what);
                }))
                .thenExecute(rig.fx::cleanup)
                .thenSucceed();
    }

    // ------------------------------------------------------------------------------------------------------------
    // 5. Field switched on and off during the run

    /**
     * 40 recorded ticks: a 4x field is switched on after tick 10 and off after tick 30 (at the end of those ticks, so
     * the level's index has the field in ticks 11 to 30). For every tick and player: calls equal that player's living
     * steps in that tick when the tick's ordinary pass saw a field, and 1 otherwise; the 1x control gets exactly 1 call
     * in every tick (never 0, never 2).
     */
    @GameTest(template = "empty", batch = "localtime_irons_bridge_toggle", timeoutTicks = 400)
    public static void fieldOnAndOffKeepsOneMechanismPerTick(GameTestHelper helper) {
        Rig rig = new Rig(helper);
        ServerPlayer subject = rig.player("lt-subject", true, rig.subjectFeet(), Layout.FLOOR);
        ServerPlayer control = rig.player("lt-control", false, rig.controlFeet(), Layout.FLOOR);
        Fake[] fake = new Fake[1];
        Record[] rec = new Record[1];
        int ticks = 40;
        helper.startSequence()
                .thenWaitUntil(() -> rig.fx.assertEntityTicking(subject, control))
                .thenIdle(2)
                .thenExecute(rig.fx.step(() -> {
                    fake[0] = install(rig, null, subject, control);
                    rec[0] = new Record(fake[0], ticks, n -> {
                        if (n == 10) {
                            rig.activate(subject, FAST);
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
                                rec[0].players[i].getGameProfile().getName()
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
}
