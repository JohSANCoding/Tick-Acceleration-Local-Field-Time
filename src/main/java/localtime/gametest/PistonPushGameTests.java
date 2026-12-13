package localtime.gametest;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import localtime.LocalTime;
import localtime.config.ServerConfig;
import localtime.field.ActivationResult;
import localtime.field.Field;
import localtime.field.FieldIndex;
import localtime.step.BlockEntityStepper;
import localtime.step.LevelStepper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestListener;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * GameTests for audit 1, the piston push cap ({@code Entity.limitPistonMovement}) on local clocks
 * ({@code localtime.step.PistonPushClock}, {@code localtime.mixin.EntityPistonPushMixin}).
 *
 * <p><b>Method.</b> Each test builds the same machine twice, inside (or, for the edge case, at the rim of) the field and
 * as a control far outside it: a piston facing south, a full block in front of it and a non-marker armor stand standing
 * flush with the block's front face on a flat stone floor with free space ahead. Both pistons are powered at the same
 * moment (a redstone block set behind them at the end of a level tick). Right before every call of the moving block's
 * ticker ({@link BlockEntityStepper#setObserver}, which also sees the control's calls while the level has a stepper) the
 * stand's z is recorded, so the displacement each call produced is the difference of two consecutive records; the last
 * record is the one before the call that replaces the moving block (the stand's position before the final block
 * replacement). After both machines have finished, the stand's final position is recorded. The test requires the same
 * displacement per call inside as in the control (whose calls are one per game tick), the same position before the
 * replacement and at the end, and the stand clear of the pushed block and of every block.
 *
 * <p>Each test has its own batch (fields are per dimension, and the step observer is global) and removes every block
 * of both machines on every outcome.
 */
@GameTestHolder(LocalTime.MODID)
@PrefixGameTestTemplate(false)
public final class PistonPushGameTests {
    private static final int QUARTER = 1; // 1/4x
    private static final int DOUBLE = 8; // 2x
    private static final int FAST = 16; // 4x
    private static final int TIMEOUT = 600;
    private static final double EPS = 1.0E-6;
    /** Vanilla's displacements of one piston extension, one call per game tick: 0.5 + 0.01, then the rest. */
    private static final double[] VANILLA = {0.51, 0.50};

    private static final BlockState STONE = Blocks.STONE.defaultBlockState();
    private static final BlockState PUSHED = Blocks.IRON_BLOCK.defaultBlockState();

    private PistonPushGameTests() {
    }

    private enum Layout {
        /** One piston; the stand centred in front of the block; machine inside the field. */
        SINGLE(1, 0.5, false),
        /** Two stacked pistons whose blocks both touch the (1.975 high) stand; machine inside the field. */
        STACKED(2, 0.5, false),
        /** One piston and its block inside the field, the stand (offset sideways, still touching) just outside. */
        EDGE(1, 1.2, true);

        final int pistons;
        final double standX;
        final boolean standOutside;

        Layout(int pistons, double standX, boolean standOutside) {
            this.pistons = pistons;
            this.standX = standX;
            this.standOutside = standOutside;
        }
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Tests

    /** Test 1: one piston in a 2x field: 2 calls in one game tick, each pushes as vanilla's one call per tick. */
    @GameTest(template = "empty", batch = "localtime_piston_push_double", timeoutTicks = TIMEOUT)
    public static void pistonPushesStandClearAtTwiceSpeed(GameTestHelper helper) {
        run(helper, DOUBLE, Layout.SINGLE, "1 single 2x");
    }

    /** Test 1: one piston in a 4x field (the moving block's calls, including the replacement, in one game tick). */
    @GameTest(template = "empty", batch = "localtime_piston_push_fast", timeoutTicks = TIMEOUT)
    public static void pistonPushesStandClearAtFourTimes(GameTestHelper helper) {
        run(helper, FAST, Layout.SINGLE, "1 single 4x");
    }

    /** Test 2: two stacked pistons push one stand in the same rounds; the displacement per round is one piston's. */
    @GameTest(template = "empty", batch = "localtime_piston_push_stacked", timeoutTicks = TIMEOUT)
    public static void twoPistonsShareOneCapPerRoundAtTwiceSpeed(GameTestHelper helper) {
        run(helper, DOUBLE, Layout.STACKED, "2 stacked 2x");
    }

    /** Test 3: piston and block inside a 2x field, the stand just outside it: pushed clear as in the control. */
    @GameTest(template = "empty", batch = "localtime_piston_push_edge", timeoutTicks = TIMEOUT)
    public static void standOutsideTheFieldIsPushedClearAtTwiceSpeed(GameTestHelper helper) {
        run(helper, DOUBLE, Layout.EDGE, "3 edge 2x");
    }

    /** Test 4: one piston in a 1/4x field: one call every few game ticks; total displacement equals the control's. */
    @GameTest(template = "empty", batch = "localtime_piston_push_quarter", timeoutTicks = TIMEOUT)
    public static void pistonPushesStandClearAtQuarterSpeed(GameTestHelper helper) {
        run(helper, QUARTER, Layout.SINGLE, "4 single 1/4x");
    }

    /**
     * Test 5: the cap is shared within a round and reset between rounds, shown without piston geometry. Two separate
     * non-marker armor stands without gravity hang in open air above the control machine. The hook is the
     * {@link BlockEntityStepper#setObserver} call before each call of a watched moving block. At the inside moving
     * block's first call in an extra round (round r >= 2 of a 4x field) the test calls
     * {@code move(MoverType.PISTON, +0.40 z)} twice on the first stand: +0.51 in all (one cap); at the inside block's
     * next call, round r + 1 of the same game tick, once more: +0.40 (a fresh cap). The same sequence on the second
     * stand at the control's calls (round one, outside every field: vanilla's key): +0.51 within the game tick, +0.40 in
     * the next game tick. The machines themselves are checked as in test 1.
     */
    @GameTest(template = "empty", batch = "localtime_piston_push_cap", timeoutTicks = TIMEOUT)
    public static void pushCapIsSharedWithinARoundAndResetBetweenRounds(GameTestHelper helper) {
        run(helper, FAST, Layout.SINGLE, "5 cap per round 4x", true);
    }

    private static void run(GameTestHelper helper, int rate, Layout layout, String name) {
        run(helper, rate, layout, name, false);
    }

    private static void run(GameTestHelper helper, int rate, Layout layout, String name, boolean capProbe) {
        Setup s = new Setup(helper, rate, layout, name);
        s.capProbe = capProbe;
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(s.fx.step(s::origins))
                .thenWaitUntil(s::assertTicking)
                .thenExecute(s.fx.step(s::build))
                .thenIdle(5)
                .thenWaitUntil(s::assertSettled)
                .thenExecute(s.fx.step(s::start))
                .thenWaitUntil(s::assertDone)
                .thenExecute(s.fx.step(s::check))
                .thenExecute(s::cleanup)
                .thenSucceed();
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Machines

    /** One call of a watched moving block's ticker: when, in which round, its progress before the call, stand z. */
    private record Sample(long gameTime, int round, BlockPos cell, float progress, double standZ) {
        @Override
        public String toString() {
            return String.format(Locale.ROOT, "t%d/r%d@%d p%.2f z%.4f", gameTime, round, cell.getY(), progress,
                    standZ);
        }
    }

    /** One machine: origin (the lower piston), the moving blocks' destination cells, the stand and its records. */
    private static final class Machine {
        final String name;
        final BlockPos origin;
        final Layout layout;
        final List<BlockPos> cells = new ArrayList<>();
        final List<Sample> samples = new ArrayList<>();
        ArmorStand stand;
        double startZ;
        double endZ;
        long finishedAt = -1;

        Machine(String name, BlockPos origin, Layout layout) {
            this.name = name;
            this.origin = origin;
            this.layout = layout;
            for (int y = 0; y < layout.pistons; y++) {
                cells.add(origin.offset(0, y, 2));
            }
        }

        Vec3 standStart() {
            return new Vec3(origin.getX() + layout.standX, origin.getY(), origin.getZ() + 2.25);
        }

        BlockPos min() {
            return origin.offset(-2, -2, -3);
        }

        BlockPos max() {
            return origin.offset(3, 3, 6);
        }

        /**
         * The first record of each piston step (one (game tick, round) pair; with two pistons, the first of their two
         * calls in that round), in order. The stand's z there is its position after all pushes of the previous step.
         */
        List<Sample> primary() {
            List<Sample> out = new ArrayList<>();
            for (Sample x : samples) {
                Sample last = out.isEmpty() ? null : out.get(out.size() - 1);
                if (last == null || last.gameTime() != x.gameTime() || last.round() != x.round()) {
                    out.add(x);
                }
            }
            return out;
        }

        /** Displacement produced by each piston step before the last (the replacement), from consecutive records. */
        List<Double> deltas() {
            List<Sample> p = primary();
            List<Double> d = new ArrayList<>();
            for (int i = 1; i < p.size(); i++) {
                d.add(p.get(i).standZ() - p.get(i - 1).standZ());
            }
            return d;
        }

        double beforeReplacement() {
            List<Sample> p = primary();
            return p.isEmpty() ? Double.NaN : p.get(p.size() - 1).standZ() - startZ;
        }

        String report() {
            List<String> d = new ArrayList<>();
            for (double x : deltas()) {
                d.add(String.format(Locale.ROOT, "%.4f", x));
            }
            return String.format(Locale.ROOT, "%s: per call %s, before replacement %.4f, end %.4f, calls %s", name, d,
                    beforeReplacement(), endZ - startZ, samples);
        }
    }

    /**
     * Test 5: a free stand pushed directly with {@code move(MoverType.PISTON, ...)} from inside the watched moving
     * block's calls: twice +0.40 z at the first call it is given, once +0.40 z at the next.
     */
    private static final class CapProbe {
        static final double PUSH = 0.40;
        final String name;
        final ArmorStand stand;
        int calls;
        long firstTime = -1;
        int firstRound;
        double first = Double.NaN;
        long secondTime = -1;
        int secondRound;
        double second = Double.NaN;

        CapProbe(String name, ArmorStand stand) {
            this.name = name;
            this.stand = stand;
        }

        void call(long gameTime, int round) {
            if (calls == 0) {
                double z0 = stand.getZ();
                push();
                push();
                first = stand.getZ() - z0;
                firstTime = gameTime;
                firstRound = round;
            } else if (calls == 1) {
                double z0 = stand.getZ();
                push();
                second = stand.getZ() - z0;
                secondTime = gameTime;
                secondRound = round;
            }
            calls++;
        }

        private void push() {
            stand.move(MoverType.PISTON, new Vec3(0.0, 0.0, PUSH));
        }

        String report() {
            return String.format(Locale.ROOT, "%s: two pushes at t%d/r%d moved %.4f, one push at t%d/r%d moved %.4f",
                    name, firstTime, firstRound, first, secondTime, secondRound, second);
        }
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Fixture

    private static final class Setup {
        final GameTestHelper helper;
        final TestFixture fx;
        final ServerPlayer owner;
        final Layout layout;
        final String name;
        final int rate;
        Machine inside;
        Machine control;
        boolean triggered;
        boolean ended;
        /** Test 5: the two free stands moved from inside the moving blocks' calls ({@link CapProbe}). */
        boolean capProbe;
        CapProbe roundProbe;
        CapProbe tickProbe;

        Setup(GameTestHelper helper, int rate, Layout layout, String name) {
            this.helper = helper;
            this.layout = layout;
            this.name = name;
            this.rate = rate;
            // Registered before the fixture's own listener: removes the machines on every outcome.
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
        }

        ServerLevel level() {
            return helper.getLevel();
        }

        /** Chooses both origins: inside (or at the rim of) the field, and far east of it; force-loads the chunks. */
        void origins() {
            FieldIndex index = fx.index();
            helper.assertValueEqual(index.size(), 1, "fields in the index");
            Field f = index.fields().get(0);
            Vec3 centre = new Vec3(f.x(), f.y(), f.z());
            int r = ServerConfig.radius();
            fx.forceChunksAround(centre, 2 * r + 30);
            BlockPos base = BlockPos.containing(centre);
            BlockPos in = null;
            if (!layout.standOutside) {
                BlockPos candidate = base.offset(-4, 3, -2);
                if (placement(index, candidate, true)) {
                    in = candidate;
                }
            } else {
                // The rim: every machine cell covered, the stand (start and end) not. Searched, since it depends on the
                // radius and on where the owner stands within its block.
                search:
                for (int h = 3; h >= 1; h--) {
                    for (int dz = -r - 3; dz <= r + 3; dz++) {
                        for (int dx = 0; dx <= r + 3; dx++) {
                            BlockPos candidate = base.offset(dx, h, dz);
                            if (placement(index, candidate, false)) {
                                in = candidate;
                                break search;
                            }
                        }
                    }
                }
            }
            if (in == null) {
                throw new GameTestAssertException(name + ": no placement found for the machine in the field");
            }
            BlockPos out = in.offset(2 * r + 12, 0, 0);
            inside = new Machine("inside", in, layout);
            control = new Machine("control", out, layout);
            for (BlockPos p : BlockPos.betweenClosed(control.min(), control.max())) {
                helper.assertTrue(index.resolveBlock(p.getX(), p.getY(), p.getZ()) == null,
                        name + ": control " + p + " is inside a field");
            }
        }

        /** Whether a machine at {@code o} has its cells covered and its stand (start and end) covered or not. */
        private boolean placement(FieldIndex index, BlockPos o, boolean standInside) {
            for (int y = 0; y < layout.pistons; y++) {
                for (int z = -1; z <= 2; z++) {
                    BlockPos p = o.offset(0, y, z);
                    if (index.resolveBlock(p.getX(), p.getY(), p.getZ()) == null) {
                        return false;
                    }
                }
            }
            double sx = o.getX() + layout.standX;
            for (double dz : new double[] {2.25, 3.26, 3.5}) {
                boolean covered = index.resolve(sx, o.getY(), o.getZ() + dz) != null;
                if (covered != standInside) {
                    return false;
                }
            }
            return true;
        }

        void assertTicking() {
            for (Machine m : new Machine[] {inside, control}) {
                for (BlockPos p : new BlockPos[] {m.min(), m.max(), m.origin}) {
                    helper.assertTrue(level().shouldTickBlocksAt(p) && level().isPositionEntityTicking(p),
                            "waiting for ticking chunks at " + p);
                }
            }
        }

        void build() {
            for (Machine m : new Machine[] {inside, control}) {
                for (BlockPos p : BlockPos.betweenClosed(m.min(), m.max())) {
                    if (!level().getBlockState(p).isAir()) {
                        throw new IllegalStateException("test position " + p + " is not air: "
                                + level().getBlockState(p));
                    }
                }
            }
            for (Machine m : new Machine[] {inside, control}) {
                BlockPos o = m.origin;
                for (int x = -1; x <= 2; x++) {
                    for (int z = -2; z <= 5; z++) {
                        level().setBlock(o.offset(x, -1, z), STONE, Block.UPDATE_ALL);
                    }
                }
                for (int y = 0; y < layout.pistons; y++) {
                    level().setBlock(o.offset(0, y, 0), Blocks.PISTON.defaultBlockState()
                            .setValue(PistonBaseBlock.FACING, Direction.SOUTH), Block.UPDATE_ALL);
                    level().setBlock(o.offset(0, y, 1), PUSHED, Block.UPDATE_ALL);
                }
                Vec3 at = m.standStart();
                m.stand = fx.add(new ArmorStand(level(), at.x, at.y, at.z));
            }
            if (capProbe) {
                // In open air above the control machine (whose box ends 3 above its origin), outside every field.
                roundProbe = new CapProbe("extra rounds", freeStand(control.origin.offset(-1, 5, 0)));
                tickProbe = new CapProbe("round one", freeStand(control.origin.offset(2, 5, 0)));
                for (CapProbe p : new CapProbe[] {roundProbe, tickProbe}) {
                    helper.assertTrue(fx.index().resolve(p.stand.getX(), p.stand.getY(), p.stand.getZ()) == null,
                            name + ": a cap probe stand is inside a field");
                }
            }
            BlockEntityStepper.setObserver(be -> {
                if (!(be instanceof PistonMovingBlockEntity moving) || be.getLevel() != level()) {
                    return;
                }
                for (Machine m : new Machine[] {inside, control}) {
                    if (m.cells.contains(be.getBlockPos())) {
                        int round = LevelStepper.runningRound(level());
                        if (capProbe) {
                            if (m == inside && (roundProbe.calls > 0 || round >= 2)) {
                                roundProbe.call(level().getGameTime(), round);
                            } else if (m == control) {
                                tickProbe.call(level().getGameTime(), round);
                            }
                        }
                        m.samples.add(new Sample(level().getGameTime(), Math.max(round, 1), be.getBlockPos().immutable(),
                                moving.getProgress(1.0F), m.stand.getZ()));
                    }
                }
            });
        }

        /** A non-marker armor stand without gravity, centred on the block {@code p}, with free space around it. */
        private ArmorStand freeStand(BlockPos p) {
            for (BlockPos q : BlockPos.betweenClosed(p.offset(-1, -1, -1), p.offset(1, 3, 2))) {
                helper.assertTrue(level().getBlockState(q).isAir(), name + ": cap probe space not free at " + q);
            }
            ArmorStand stand = new ArmorStand(level(), p.getX() + 0.5, p.getY(), p.getZ() + 0.5);
            stand.setNoGravity(true);
            helper.assertFalse(stand.isMarker(), "the cap probe stand is not a marker");
            return fx.add(stand);
        }

        /** Fails (so the wait retries) until both stands have taken a step and stand on the floor. */
        void assertSettled() {
            for (Machine m : new Machine[] {inside, control}) {
                helper.assertTrue(m.stand.onGround(), "waiting for the " + m.name + " stand to land");
            }
        }

        /** Powers both machines at the end of this level tick, then watches them until both have finished. */
        void start() {
            for (Machine m : new Machine[] {inside, control}) {
                Vec3 at = m.standStart();
                helper.assertTrue(m.stand.position().distanceTo(at) < EPS,
                        name + ": " + m.name + " stand moved before the push: " + m.stand.position());
                boolean covered = fx.index().resolve(m.stand.getX(), m.stand.getY(), m.stand.getZ()) != null;
                boolean expected = m == inside && !layout.standOutside;
                helper.assertTrue(covered == expected, name + ": " + m.name + " stand covered " + covered);
            }
            TickProbe.everyLevelTick(level(), true, () -> {
                if (!triggered) {
                    triggered = true;
                    for (Machine m : new Machine[] {inside, control}) {
                        m.startZ = m.stand.getZ();
                        for (int y = 0; y < layout.pistons; y++) {
                            level().setBlock(m.origin.offset(0, y, -1), Blocks.REDSTONE_BLOCK.defaultBlockState(),
                                    Block.UPDATE_ALL);
                        }
                    }
                    return false;
                }
                long now = level().getGameTime();
                boolean all = true;
                for (Machine m : new Machine[] {inside, control}) {
                    if (m.finishedAt < 0) {
                        boolean done = !m.samples.isEmpty();
                        for (BlockPos c : m.cells) {
                            done &= level().getBlockState(c).is(Blocks.IRON_BLOCK);
                        }
                        if (done) {
                            m.finishedAt = now;
                        }
                    }
                    all &= m.finishedAt >= 0 && now - m.finishedAt >= 3;
                }
                if (all) {
                    inside.endZ = inside.stand.getZ();
                    control.endZ = control.stand.getZ();
                    ended = true;
                    return true;
                }
                return false;
            });
        }

        void assertDone() {
            Throwable e = TickProbe.takeError();
            if (e != null) {
                throw new GameTestAssertException("probe task failed: " + e);
            }
            if (!ended) {
                throw new GameTestAssertException(name + ": machines not finished");
            }
        }

        void check() {
            LocalTime.LOGGER.info("PISTON-PUSH {} | {}", name, inside.report());
            LocalTime.LOGGER.info("PISTON-PUSH {} | {}", name, control.report());
            // The control is vanilla: one call per game tick, 0.51 then 0.50.
            List<Double> c = control.deltas();
            helper.assertTrue(c.size() == VANILLA.length, name + ": control calls " + control.report());
            for (int i = 0; i < VANILLA.length; i++) {
                helper.assertTrue(Math.abs(c.get(i) - VANILLA[i]) < EPS, name + ": control " + control.report());
            }
            List<Sample> cp = control.primary();
            for (int i = 1; i < cp.size(); i++) {
                helper.assertTrue(cp.get(i).gameTime() == cp.get(i - 1).gameTime() + 1,
                        name + ": control calls not one per game tick " + control.report());
            }
            // The field really runs the moving block's calls as intended: several in one game tick when fast, one
            // every few game ticks at 1/4x.
            List<Sample> ip = inside.primary();
            helper.assertTrue(ip.size() == cp.size(), name + ": inside calls " + inside.report());
            if (rate > 4) {
                helper.assertTrue(ip.get(0).gameTime() == ip.get(1).gameTime() && ip.get(1).round() >= 2,
                        name + ": the first two calls are not in one game tick " + inside.report());
            } else {
                for (int i = 1; i < ip.size(); i++) {
                    helper.assertTrue(ip.get(i).gameTime() > ip.get(i - 1).gameTime(),
                            name + ": two calls in one game tick at 1/4x " + inside.report());
                }
            }
            // The same displacement per call as the control per tick, before the replacement and at the end.
            List<Double> d = inside.deltas();
            for (int i = 0; i < c.size(); i++) {
                helper.assertTrue(Math.abs(d.get(i) - c.get(i)) < EPS,
                        name + ": displacement of call " + (i + 1) + " differs: " + inside.report() + " | "
                                + control.report());
            }
            helper.assertTrue(Math.abs(inside.beforeReplacement() - control.beforeReplacement()) < EPS,
                    name + ": before replacement " + inside.report() + " | " + control.report());
            helper.assertTrue(Math.abs((inside.endZ - inside.startZ) - (control.endZ - control.startZ)) < EPS,
                    name + ": end " + inside.report() + " | " + control.report());
            // Clear of the pushed blocks and of every block.
            for (Machine m : new Machine[] {inside, control}) {
                AABB box = m.stand.getBoundingBox();
                for (BlockPos cell : m.cells) {
                    helper.assertTrue(level().getBlockState(cell).is(Blocks.IRON_BLOCK),
                            name + ": " + m.name + " pushed block not at " + cell);
                    helper.assertFalse(box.intersects(new AABB(cell)),
                            name + ": " + m.name + " stand " + box + " intersects the pushed block at " + cell);
                }
                helper.assertTrue(level().noCollision(m.stand, box.deflate(1.0E-4)),
                        name + ": " + m.name + " stand is inside a block: " + box);
            }
            if (layout.standOutside) {
                helper.assertTrue(fx.index().resolve(inside.stand.getX(), inside.stand.getY(), inside.stand.getZ())
                        == null, name + ": the stand ended inside the field");
            }
            if (capProbe) {
                checkCap();
            }
        }

        /** Test 5: one cap per (game tick, round) in the field's extra rounds, one per game tick in round one. */
        private void checkCap() {
            LocalTime.LOGGER.info("PISTON-PUSH {} | {}", name, roundProbe.report());
            LocalTime.LOGGER.info("PISTON-PUSH {} | {}", name, tickProbe.report());
            // In a fast field: two calls of the moving block in consecutive extra rounds of one game tick.
            helper.assertTrue(roundProbe.calls >= 2 && roundProbe.firstRound >= 2
                    && roundProbe.secondTime == roundProbe.firstTime
                    && roundProbe.secondRound == roundProbe.firstRound + 1,
                    name + ": no two calls in consecutive extra rounds " + roundProbe.report());
            helper.assertTrue(Math.abs(roundProbe.first - 0.51) < EPS,
                    name + ": two pushes in one extra round share one cap (0.51) " + roundProbe.report());
            helper.assertTrue(Math.abs(roundProbe.second - CapProbe.PUSH) < EPS,
                    name + ": the next round has a fresh cap (0.40) " + roundProbe.report());
            // Round one outside every field: vanilla's per-game-tick cap.
            helper.assertTrue(tickProbe.calls >= 2 && tickProbe.firstRound < 2 && tickProbe.secondRound < 2
                    && tickProbe.secondTime == tickProbe.firstTime + 1,
                    name + ": control calls not in round one of consecutive game ticks " + tickProbe.report());
            helper.assertTrue(Math.abs(tickProbe.first - 0.51) < EPS,
                    name + ": two pushes in one game tick share one cap (0.51) " + tickProbe.report());
            helper.assertTrue(Math.abs(tickProbe.second - CapProbe.PUSH) < EPS,
                    name + ": the next game tick has a fresh cap (0.40) " + tickProbe.report());
        }

        void cleanup() {
            cleanupOwn();
            fx.cleanup();
        }

        private void cleanupOwn() {
            BlockEntityStepper.setObserver(null);
            for (CapProbe p : new CapProbe[] {roundProbe, tickProbe}) {
                if (p != null && !p.stand.isRemoved()) {
                    p.stand.discard();
                }
            }
            for (Machine m : new Machine[] {inside, control}) {
                if (m == null) {
                    continue;
                }
                if (m.stand != null && !m.stand.isRemoved()) {
                    m.stand.discard();
                }
                if (m.samples.isEmpty() && m.stand == null) {
                    continue; // never built
                }
                for (BlockPos p : BlockPos.betweenClosed(m.min(), m.max())) {
                    if (!level().getBlockState(p).isAir()) {
                        level().setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                    }
                }
            }
        }
    }
}
