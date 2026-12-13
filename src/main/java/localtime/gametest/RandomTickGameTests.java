package localtime.gametest;

import java.util.ArrayList;
import java.util.List;
import localtime.LocalTime;
import localtime.config.ServerConfig;
import localtime.field.ActivationResult;
import localtime.field.Field;
import localtime.field.FieldIndex;
import localtime.step.LevelStepper;
import localtime.step.RandomTickStepper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestListener;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RedStoneOreBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * GameTests for unit W4b: random ticks inside a field.
 *
 * <p><b>Game rule.</b> The GameTest server sets {@code randomTickSpeed} to 0. Each test sets it and restores the value
 * it found on every outcome (pass, fail, timeout), through a listener registered before anything else. Each test has
 * its own batch, so no other test runs while the rule is changed.
 *
 * <p><b>Random-ticked chunks.</b> Vanilla random-ticks a chunk only if it is block-ticking and either a non-spectator
 * player is within 128 blocks (and the distance manager counts a player within 8 chunks) or a force-ticks ticket holds it.
 * The fixture's mock player is added through {@code PlayerList.placeNewPlayer}, which registers it with the chunk map and
 * distance manager at its own position; it never moves and {@code isSpectator()} is false. The field is centred on it,
 * so every test position (all within 40 blocks of it) passes the player test. The chunks are also force-loaded, as in
 * the other tests, so they are entity- and block-ticking; each test waits until they are. Tests that need vanilla draws
 * outside the field check that some happened.
 *
 * <p><b>Markers.</b> Ice is randomly ticking and does nothing without block light (it melts only above block light 10),
 * so it fills sections with ticking blocks without changing. Lit redstone ore is randomly ticking only while lit and its
 * random tick always unlights it.
 *
 * <p>Counts come from {@link RandomTickStepper}'s observer and per-tick counters, sampled at the end of level ticks.
 */
@GameTestHolder(LocalTime.MODID)
@PrefixGameTestTemplate(false)
public final class RandomTickGameTests {
    private static final int QUARTER = 1; // 1/4x
    private static final int FAST = 16; // 4x
    private static final int TIMEOUT = 1200;
    private static final BlockState ICE = Blocks.ICE.defaultBlockState();
    private static final BlockState LIT_ORE = Blocks.REDSTONE_ORE.defaultBlockState().setValue(RedStoneOreBlock.LIT, true);

    private RandomTickGameTests() {
    }

    /**
     * At 4x, every extra draw that is accepted lies inside the field and in rounds 2 to 4, and per tick there are at
     * most {@code randomTickSpeed x 3} per touched, randomly ticking section. No ordinary draw is rejected.
     */
    @GameTest(template = "empty", batch = "localtime_random_fast", timeoutTicks = TIMEOUT)
    public static void fourTimesExtraDrawsOnlyInsideInRoundsTwoToFour(GameTestHelper helper) {
        int speed = 32;
        Setup s = new Setup(helper, FAST);
        Window[] w = new Window[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(s.fx.step(s::prepare))
                .thenWaitUntil(s::assertRandomTicked)
                .thenExecute(s.fx.step(() -> {
                    s.placeAll(s.cap(2, 6, 0.5, 0), ICE);
                    s.speed(speed);
                    w[0] = s.window(40, true);
                }))
                .thenWaitUntil(() -> w[0].assertDone())
                .thenExecute(s.fx.step(() -> {
                    Window win = w[0];
                    int total = 0;
                    for (int i = 0; i < win.n; i++) {
                        helper.assertValueEqual(win.steps[i], 4, "field steps at 4x in tick " + i);
                        helper.assertValueEqual(win.rejected[i], 0, "rejected ordinary draws at 4x in tick " + i);
                        int logged = s.log.extrasAt(win.time[i]);
                        helper.assertValueEqual(win.accepted[i], logged, "counter equals observer in tick " + i);
                        int bound = speed * 3 * win.tickingSections[i];
                        helper.assertTrue(logged <= bound, "tick " + i + ": " + logged + " extra draws, bound " + bound);
                        total += logged;
                    }
                    helper.assertTrue(total > 0, "no extra draw was accepted in 40 ticks");
                    for (Draw d : s.log.extras) {
                        helper.assertTrue(d.round >= 2 && d.round <= 4, "extra draw in round " + d.round);
                        helper.assertTrue(s.field.containsBlock(d.pos.getX(), d.pos.getY(), d.pos.getZ()),
                                "extra draw outside the field at " + d.pos);
                    }
                    helper.assertTrue(s.log.rejected.isEmpty(), "rejected draws at 4x: " + s.log.rejected.size());
                }))
                .thenExecute(s::cleanup)
                .thenSucceed();
    }

    /**
     * At 1/4x the field earns one step on exactly one tick in four. Ordinary draws inside the field are rejected on the
     * three other ticks (the field is filled with ice, so some draw lands on a ticking block every tick) and never on
     * the stepping tick; no draw outside the field (an equal block of ice) is ever rejected.
     */
    @GameTest(template = "empty", batch = "localtime_random_quarter", timeoutTicks = TIMEOUT)
    public static void quarterSpeedRejectsOrdinaryDrawsOnThreeTicksOfFour(GameTestHelper helper) {
        Setup s = new Setup(helper, QUARTER);
        Window[] w = new Window[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(s.fx.step(s::prepare))
                .thenWaitUntil(s::assertRandomTicked)
                .thenExecute(s.fx.step(() -> {
                    List<BlockPos> inside = s.cap(2, 6, 0.5, 0);
                    helper.assertTrue(inside.size() >= 300, "only " + inside.size() + " ice positions inside");
                    s.placeAll(inside, ICE);
                    s.placeAll(s.cap(2, 6, 0.5, s.controlShift()), ICE);
                    s.speed(100);
                    w[0] = s.window(40, false);
                }))
                .thenWaitUntil(() -> w[0].assertDone())
                .thenExecute(s.fx.step(() -> {
                    Window win = w[0];
                    // A single zero-step tick can by chance draw no ice at all, so rejections are required over all
                    // zero-step ticks together, not in each one.
                    int rejectedOnZeroStepTicks = 0;
                    for (int i = 0; i < win.n; i++) {
                        int st = win.steps[i];
                        helper.assertTrue(st == 0 || st == 1, "steps at 1/4x must be 0 or 1, got " + st);
                        helper.assertValueEqual(win.rejected[i], s.log.rejectedAt(win.time[i]),
                                "counter equals observer in tick " + i);
                        if (st == 1) {
                            helper.assertValueEqual(win.rejected[i], 0, "rejections on the stepping tick " + i);
                        } else {
                            rejectedOnZeroStepTicks += win.rejected[i];
                        }
                        helper.assertValueEqual(win.accepted[i], 0, "extra draws at 1/4x in tick " + i);
                    }
                    helper.assertTrue(rejectedOnZeroStepTicks > 0, "no rejection on any zero-step tick");
                    for (int i = 0; i + 4 <= win.n; i++) {
                        int sum = win.steps[i] + win.steps[i + 1] + win.steps[i + 2] + win.steps[i + 3];
                        helper.assertValueEqual(sum, 1, "steps in ticks " + i + " to " + (i + 3));
                    }
                    for (Draw d : s.log.rejected) {
                        helper.assertTrue(s.field.containsBlock(d.pos.getX(), d.pos.getY(), d.pos.getZ()),
                                "rejected draw outside the field at " + d.pos);
                    }
                }))
                .thenExecute(s::cleanup)
                .thenSucceed();
    }

    /** With the game rule at 0 nothing is drawn: no extra draw at 4x, no rejection at 1/4x, every lit ore stays lit. */
    @GameTest(template = "empty", batch = "localtime_random_zero", timeoutTicks = TIMEOUT)
    public static void gameRuleZeroMeansNoDrawsAnywhere(GameTestHelper helper) {
        Setup s = new Setup(helper, FAST);
        Window[] w = new Window[2];
        List<BlockPos> ore = new ArrayList<>();
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(s.fx.step(s::prepare))
                .thenWaitUntil(s::assertRandomTicked)
                .thenExecute(s.fx.step(() -> {
                    ore.addAll(s.placeAll(s.cap(2, 4, 1.5, 0), LIT_ORE));
                    ore.addAll(s.placeAll(s.cap(2, 4, 1.5, s.controlShift()), LIT_ORE));
                    s.speed(0);
                    w[0] = s.window(20, false);
                }))
                .thenWaitUntil(() -> w[0].assertDone())
                .thenExecute(s.fx.step(() -> {
                    helper.assertValueEqual(s.fx.manager.activate(s.owner, QUARTER), ActivationResult.RATE_CHANGED,
                            "rate change");
                    w[1] = s.window(20, false);
                }))
                .thenWaitUntil(() -> w[1].assertDone())
                .thenExecute(s.fx.step(() -> {
                    for (Window win : w) {
                        for (int i = 0; i < win.n; i++) {
                            helper.assertValueEqual(win.accepted[i], 0, "extra draws with the rule at 0");
                            helper.assertValueEqual(win.rejected[i], 0, "rejected draws with the rule at 0");
                        }
                    }
                    helper.assertTrue(s.log.extras.isEmpty() && s.log.rejected.isEmpty(), "observer calls at 0");
                    for (BlockPos p : ore) {
                        helper.assertTrue(s.level().getBlockState(p).getValue(RedStoneOreBlock.LIT),
                                "ore at " + p + " was random-ticked with the rule at 0");
                    }
                }))
                .thenExecute(s::cleanup)
                .thenSucceed();
    }

    /**
     * Lit redstone ore inside a 4x field unlights much faster than the same shape of ore outside. With
     * {@code randomTickSpeed} 64 over 20 ticks a block outside is hit with probability {@code 1 - (63/64)^20 = 0.27}
     * and one inside with {@code 1 - (63/64)^80 = 0.72}. The test requires the inside count to exceed the outside count
     * by a fifth of the blocks and the estimated hit rates ({@code -ln(1 - unlit/N)}) to differ by a factor of at least
     * 2 (expected: 4). This is a live smoke test, not a statistical fixture: vanilla's coordinate generator has
     * correlations, so no exact margin is claimed. The seeded 99% opportunity checks of page 6 belong to W5.
     */
    @GameTest(template = "empty", batch = "localtime_random_ore", timeoutTicks = TIMEOUT)
    public static void litOreUnlightsFasterInsideAFourTimesField(GameTestHelper helper) {
        Setup s = new Setup(helper, FAST);
        Window[] w = new Window[1];
        List<BlockPos> inside = new ArrayList<>();
        List<BlockPos> outside = new ArrayList<>();
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(s.fx.step(s::prepare))
                .thenWaitUntil(s::assertRandomTicked)
                .thenExecute(s.fx.step(() -> {
                    int shift = s.controlShift();
                    for (BlockPos p : s.cap(2, 6, 1.5, 0)) {
                        BlockPos q = p.offset(shift, 0, 0);
                        if (s.level().getBlockState(q).isAir()) {
                            inside.add(p);
                            outside.add(q);
                        }
                    }
                    helper.assertTrue(inside.size() >= 200, "only " + inside.size() + " ore pairs");
                    s.placeAll(inside, LIT_ORE);
                    s.placeAll(outside, LIT_ORE);
                    s.speed(64);
                    w[0] = s.window(20, false);
                }))
                .thenWaitUntil(() -> w[0].assertDone())
                .thenExecute(s.fx.step(() -> {
                    int n = inside.size();
                    int in = s.unlit(inside);
                    int out = s.unlit(outside);
                    LocalTime.LOGGER.info("W4b ore test: {} pairs, unlit inside {}, outside {}", n, in, out);
                    helper.assertTrue(out > 0, "no ore outside was random-ticked: the control chunks do not tick");
                    helper.assertTrue(in < n, "every ore inside unlit: the test saturated");
                    helper.assertTrue(in - out >= n / 5, "unlit inside " + in + ", outside " + out + " of " + n);
                    double rateIn = -Math.log(1.0 - (double) in / n);
                    double rateOut = -Math.log(1.0 - (double) out / n);
                    helper.assertTrue(rateIn >= 2.0 * rateOut,
                            "hit rates inside " + rateIn + ", outside " + rateOut + " (unlit " + in + "/" + out + ")");
                }))
                .thenExecute(s::cleanup)
                .thenSucceed();
    }

    /**
     * A 1/4x field rejects ordinary draws; once it is switched off, the next tick has no stepper, no rejection and no
     * extra draw, and neither do the following ones.
     */
    @GameTest(template = "empty", batch = "localtime_random_off", timeoutTicks = TIMEOUT)
    public static void switchedOffFieldIsVanillaAtOnce(GameTestHelper helper) {
        Setup s = new Setup(helper, QUARTER);
        Window[] w = new Window[2];
        int[] logged = new int[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(s.fx.step(s::prepare))
                .thenWaitUntil(s::assertRandomTicked)
                .thenExecute(s.fx.step(() -> {
                    s.placeAll(s.cap(2, 6, 0.5, 0), ICE);
                    s.speed(100);
                    w[0] = s.window(8, false);
                }))
                .thenWaitUntil(() -> w[0].assertDone())
                .thenExecute(s.fx.step(() -> {
                    int before = 0;
                    for (int i = 0; i < w[0].n; i++) {
                        before += w[0].rejected[i];
                    }
                    helper.assertTrue(before > 0, "no rejection while the 1/4x field was on");
                    logged[0] = s.log.rejected.size() + s.log.extras.size();
                    s.fx.manager.deactivate(s.owner);
                    w[1] = s.window(20, false);
                }))
                .thenWaitUntil(() -> w[1].assertDone())
                .thenExecute(s.fx.step(() -> {
                    for (int i = 0; i < w[1].n; i++) {
                        helper.assertTrue(!w[1].active[i], "stepper still active in tick " + i + " after switch-off");
                        helper.assertValueEqual(w[1].rejected[i], 0, "rejections after switch-off");
                        helper.assertValueEqual(w[1].accepted[i], 0, "extra draws after switch-off");
                    }
                    helper.assertValueEqual(s.log.rejected.size() + s.log.extras.size(), logged[0],
                            "observer calls after switch-off");
                }))
                .thenExecute(s::cleanup)
                .thenSucceed();
    }

    // ---------------------------------------------------------------------------------------------------------------

    private record Draw(long time, BlockPos pos, int round) {
    }

    /** The observer: every accepted extra draw and every rejected ordinary draw in the test level. */
    private static final class DrawLog implements RandomTickStepper.Observer {
        private final ServerLevel level;
        final List<Draw> extras = new ArrayList<>();
        final List<Draw> rejected = new ArrayList<>();

        DrawLog(ServerLevel level) {
            this.level = level;
        }

        @Override
        public void extraDrawAccepted(ServerLevel l, BlockPos pos, int round) {
            if (l == level) {
                extras.add(new Draw(l.getGameTime(), pos, round));
            }
        }

        @Override
        public void ordinaryDrawRejected(ServerLevel l, BlockPos pos) {
            if (l == level) {
                rejected.add(new Draw(l.getGameTime(), pos, 1));
            }
        }

        int extrasAt(long time) {
            return count(extras, time);
        }

        int rejectedAt(long time) {
            return count(rejected, time);
        }

        private static int count(List<Draw> draws, long time) {
            int n = 0;
            for (Draw d : draws) {
                if (d.time == time) {
                    n++;
                }
            }
            return n;
        }
    }

    /**
     * Samples {@code n} consecutive level ticks, starting with the next one: at the end of each, the counters, the
     * field's steps and whether the level has a stepper; optionally the number of touched, randomly ticking sections at
     * the start and end of each (the larger is kept).
     */
    private static final class Window {
        final int n;
        final long[] time;
        final int[] steps;
        final int[] accepted;
        final int[] rejected;
        final int[] tickingSections;
        final boolean[] active;
        private int pre;
        private int post;

        Window(int n) {
            this.n = n;
            time = new long[n];
            steps = new int[n];
            accepted = new int[n];
            rejected = new int[n];
            tickingSections = new int[n];
            active = new boolean[n];
        }

        void assertDone() {
            Throwable e = TickProbe.takeError();
            if (e != null) {
                throw new net.minecraft.gametest.framework.GameTestAssertException("probe failed: " + e);
            }
            if (post < n) {
                throw new net.minecraft.gametest.framework.GameTestAssertException("window " + post + " of " + n);
            }
        }
    }

    /** One test's fixture: the shared {@link TestFixture}, the owner with an active field, blocks and the game rule. */
    private static final class Setup {
        final GameTestHelper helper;
        final TestFixture fx;
        final ServerPlayer owner;
        final DrawLog log;
        final List<BlockPos> placed = new ArrayList<>();
        private final int originalSpeed;
        private boolean done;
        Field field;
        Vec3 centre;

        Setup(GameTestHelper helper, int rate) {
            this.helper = helper;
            ServerLevel level = helper.getLevel();
            this.originalSpeed = level.getGameRules().getInt(GameRules.RULE_RANDOMTICKING);
            this.log = new DrawLog(level);
            // Registered before the fixture's own listener: restores the game rule, the blocks and the observer on
            // every outcome, including a failure outside a step or a timeout.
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
            RandomTickStepper.setObserver(log);
        }

        ServerLevel level() {
            return helper.getLevel();
        }

        /** Reads the test's one field from this tick's index and force-loads the chunks around it and the control. */
        void prepare() {
            FieldIndex index = fx.index();
            helper.assertValueEqual(index.size(), 1, "fields in the index");
            field = index.fields().get(0);
            centre = new Vec3(field.x(), field.y(), field.z());
            fx.forceChunksAround(centre, controlShift() + ServerConfig.radius() + 8);
        }

        /** Shift along x from the field to the control region: twice the radius plus 8 blocks. */
        int controlShift() {
            return 2 * ServerConfig.radius() + 8;
        }

        /** Fails (so a sequence wait retries) until the field's and the control's chunks pass vanilla's gates. */
        void assertRandomTicked() {
            int r = ServerConfig.radius();
            ServerLevel level = level();
            for (int dx = -r; dx <= controlShift() + r; dx += 4) {
                for (int dz = -r; dz <= r; dz += 4) {
                    ChunkPos cp = new ChunkPos(BlockPos.containing(centre.x + dx, centre.y, centre.z + dz));
                    helper.assertTrue(level.shouldTickBlocksAt(cp.toLong()) && level.isNaturalSpawningAllowed(cp),
                            "waiting for block- and entity-ticking chunks at " + cp);
                }
            }
        }

        /**
         * Block positions {@code minDy..maxDy} above the field centre's block whose centres are at least {@code margin}
         * inside the radius, shifted by {@code shiftX} along x. Only air positions are returned.
         */
        List<BlockPos> cap(int minDy, int maxDy, double margin, int shiftX) {
            int r = ServerConfig.radius();
            int cx = Mth.floor(centre.x);
            int cy = Mth.floor(centre.y);
            int cz = Mth.floor(centre.z);
            double limit = (r - margin) * (r - margin);
            List<BlockPos> out = new ArrayList<>();
            for (int dy = minDy; dy <= maxDy; dy++) {
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        int x = cx + dx;
                        int y = cy + dy;
                        int z = cz + dz;
                        double ex = x + 0.5 - centre.x;
                        double ey = y + 0.5 - centre.y;
                        double ez = z + 0.5 - centre.z;
                        if (ex * ex + ey * ey + ez * ez > limit) {
                            continue;
                        }
                        BlockPos p = new BlockPos(x + shiftX, y, z);
                        if (level().getBlockState(p).isAir()) {
                            out.add(p);
                        }
                    }
                }
            }
            return out;
        }

        /** Places {@code state} at every air position given; removed again on cleanup. Returns the positions. */
        List<BlockPos> placeAll(List<BlockPos> positions, BlockState state) {
            for (BlockPos p : positions) {
                if (!level().getBlockState(p).isAir()) {
                    throw new IllegalStateException("test position " + p + " is not air");
                }
                placed.add(p);
                level().setBlock(p, state, Block.UPDATE_CLIENTS);
            }
            return positions;
        }

        int unlit(List<BlockPos> positions) {
            int n = 0;
            for (BlockPos p : positions) {
                BlockState st = level().getBlockState(p);
                if (!st.is(Blocks.REDSTONE_ORE)) {
                    throw new IllegalStateException("ore at " + p + " became " + st);
                }
                if (!st.getValue(RedStoneOreBlock.LIT)) {
                    n++;
                }
            }
            return n;
        }

        void speed(int value) {
            level().getGameRules().getRule(GameRules.RULE_RANDOMTICKING).set(value, level().getServer());
        }

        /** Starts sampling the next {@code n} level ticks; {@code sections} also counts ticking touched sections. */
        Window window(int n, boolean sections) {
            Window w = new Window(n);
            ServerLevel level = level();
            if (sections) {
                TickProbe.everyLevelTick(level, false, () -> {
                    if (done || w.pre >= n) {
                        return true;
                    }
                    w.tickingSections[w.pre++] = tickingTouchedSections();
                    return w.pre >= n;
                });
            }
            TickProbe.everyLevelTick(level, true, () -> {
                if (done || w.post >= n) {
                    return true;
                }
                int i = w.post;
                w.time[i] = level.getGameTime();
                w.active[i] = LevelStepper.isActive(level);
                FieldIndex index = fx.index();
                w.steps[i] = index.isEmpty() ? -1 : RandomTickStepper.fieldSteps(level, index.fields().get(0));
                w.accepted[i] = RandomTickStepper.acceptedExtraDraws(level);
                w.rejected[i] = RandomTickStepper.rejectedOrdinaryDraws(level);
                if (sections) {
                    w.tickingSections[i] = Math.max(w.tickingSections[i], tickingTouchedSections());
                }
                w.post++;
                return w.post >= n;
            });
            return w;
        }

        /** Sections the field touches (its index bucket) that are loaded and randomly ticking now. */
        int tickingTouchedSections() {
            FieldIndex index = fx.index();
            if (index.isEmpty()) {
                return 0;
            }
            int r = ServerConfig.radius();
            int n = 0;
            for (int sx = SectionPos.blockToSectionCoord(Mth.floor(centre.x - r)) - 1;
                    sx <= SectionPos.blockToSectionCoord(Mth.floor(centre.x + r)) + 1; sx++) {
                for (int sz = SectionPos.blockToSectionCoord(Mth.floor(centre.z - r)) - 1;
                        sz <= SectionPos.blockToSectionCoord(Mth.floor(centre.z + r)) + 1; sz++) {
                    LevelChunk chunk = level().getChunkSource().getChunkNow(sx, sz);
                    if (chunk == null) {
                        continue;
                    }
                    LevelChunkSection[] sections = chunk.getSections();
                    for (int sy = SectionPos.blockToSectionCoord(Mth.floor(centre.y - r)) - 1;
                            sy <= SectionPos.blockToSectionCoord(Mth.floor(centre.y + r)) + 1; sy++) {
                        int i = chunk.getSectionIndexFromSectionY(sy);
                        if (i >= 0 && i < sections.length && sections[i].isRandomlyTicking()
                                && index.maxOverSection(sx, sy, sz, f -> 1, 0) == 1) {
                            n++;
                        }
                    }
                }
            }
            return n;
        }

        void cleanup() {
            cleanupOwn();
            fx.cleanup();
        }

        private void cleanupOwn() {
            done = true;
            RandomTickStepper.setObserver(null);
            speed(originalSpeed);
            for (BlockPos p : placed) {
                level().setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
            placed.clear();
        }
    }
}
