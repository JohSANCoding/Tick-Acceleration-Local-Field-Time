package localtime.gametest;

import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.util.ReferenceCountUtil;
import java.io.IOException;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.BooleanSupplier;
import javax.management.MBeanServer;
import javax.management.ObjectName;
import jdk.jfr.Recording;
import jdk.jfr.consumer.RecordedEvent;
import jdk.jfr.consumer.RecordedFrame;
import jdk.jfr.consumer.RecordedStackTrace;
import jdk.jfr.consumer.RecordedThread;
import jdk.jfr.consumer.RecordingFile;
import localtime.LocalTime;
import localtime.field.ActivationResult;
import localtime.field.FieldIndex;
import localtime.field.FieldManager;
import localtime.field.FieldRegistry;
import localtime.step.LevelStepper;
import localtime.step.world.RandomTickStepper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.RedStoneWireBlock;
import net.minecraft.world.level.block.RepeaterBlock;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Performance benchmark (unit W5 profile), in its own GameTest namespace so it never runs in the ordinary
 * {@code localtime} run:
 *
 * <pre>
 * tools\gradle.ps1 runGameTestServer -PgameTestNamespaces=localtime_perf --console=plain
 * </pre>
 *
 * <p>It measures the server tick wall time ({@code ServerTickEvent.Pre} at highest priority to
 * {@code ServerTickEvent.Post} at lowest priority, {@link System#nanoTime()}) of scenes built from code, with and
 * without a field, and logs every result on lines starting {@code [PERF]}. The mode is read from the first word of
 * {@code localtime_perf.txt} in the server's working directory ({@code run/}); without that file it is {@code full}:
 *
 * <ul>
 * <li>{@code full}: empty world, mob pen (none, 1/4x, 2x, 4x, 8x), machine room (same), both scenes (none, far field
 * at 8x, one 4x field on each scene); 3 rounds in rotated order; 300 warm-up and 600 measured ticks each.</li>
 * <li>{@code profile}: mob pen 8x, machine room 8x, distant field 8x, once each, with a Flight Recorder recording
 * (execution samples every 2 ms, allocation samples) over 1200 measured ticks, dumped to {@code run/prof-*.jfr} and
 * analysed in process.</li>
 * <li>{@code lithium}: mob pen and machine room, none and 8x, 3 rounds (for a run with other mods loaded).</li>
 * <li>{@code quick}: as full with 20 + 40 ticks and one round (to check the scenes).</li>
 * </ul>
 *
 * <p>Overload protection is switched off for the whole run ({@link FieldManager#setOverloadBudgetForTests}); every
 * measurement asserts at its end that the expected fields are still on with their rate and that no overload trip
 * happened. Natural mob spawning, cramming damage, the daylight cycle (fixed at noon) and the weather cycle are
 * switched off for the run, randomTickSpeed (0 on the GameTest server) is set to vanilla's 3, and all are restored
 * afterwards. A measurement during which other processes used more than
 * {@value #BUSY} of all CPUs (machine load minus this process's load, from the platform OperatingSystemMXBean) is
 * logged as {@code DISCARDED} and repeated. Each scene is left to settle for 600 ticks after it is built.
 */
@GameTestHolder(PerfBenchmarkGameTests.NAMESPACE)
@PrefixGameTestTemplate(false)
public final class PerfBenchmarkGameTests {
    static final String NAMESPACE = "localtime_perf";
    private static final String TAG = "[PERF] ";
    private static final com.sun.management.OperatingSystemMXBean OS =
            (com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
    /**
     * A measurement during which other processes used more than this share of all CPUs (machine load minus this
     * process's load) is discarded and repeated, at most {@link #MAX_RETRIES} times.
     */
    private static final double BUSY = 0.08;
    private static final int MAX_RETRIES = 6;

    private PerfBenchmarkGameTests() {
    }

    @GameTest(template = "empty", batch = "localtime_perf", timeoutTicks = 120_000)
    public static void benchmark(GameTestHelper helper) {
        Bench b = new Bench(helper);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(b.done, "benchmark running"))
                .thenExecute(() -> {
                    current = null;
                    b.fx.cleanup();
                    if (b.error != null) {
                        helper.fail(b.error);
                    }
                })
                .thenSucceed();
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Tick timing

    private static boolean registered;
    private static Bench current;

    private static void register() {
        if (registered) {
            return;
        }
        registered = true;
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, ServerTickEvent.Pre.class, e -> {
            Bench b = current;
            if (b != null) {
                b.t0 = System.nanoTime();
            }
        });
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.entity.living.LivingDeathEvent.class, e -> {
            Bench b = current;
            if (b != null && b.penMobs.contains(e.getEntity())) {
                b.deaths.merge(EntityType.getKey(e.getEntity().getType()).getPath() + ":"
                        + e.getSource().getMsgId(), 1, Integer::sum);
            }
        });
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, ServerTickEvent.Post.class, e -> {
            long now = System.nanoTime();
            Bench b = current;
            if (b != null) {
                b.onPost(now);
            }
        });
    }

    private static void log(String format, Object... args) {
        LocalTime.LOGGER.info(TAG + format, args);
    }

    private static String ms(double nanos) {
        return String.format(Locale.ROOT, "%.3f", nanos / 1e6);
    }

    private static String pct(double share) {
        return String.format(Locale.ROOT, "%.1f%%", share * 100.0);
    }

    // ---------------------------------------------------------------------------------------------------------------
    // The benchmark

    private interface Stage {
        /** Runs at the end of a server tick; returns true when done. */
        boolean tick(long lastTickNanos);
    }

    private record Config(String label, double rate, List<ServerPlayer> owners, int quarters) {
    }

    private static final class Bench {
        final GameTestHelper helper;
        final TestFixture fx;
        final ServerLevel level;
        final String mode;
        final int warmup;
        final int measure;
        final int rounds;
        final BlockPos p1;
        final BlockPos p2;
        final BlockPos far;
        final ServerPlayer a;
        final ServerPlayer b;
        final ServerPlayer f;
        final Deque<Stage> stages = new ArrayDeque<>();
        final Map<String, Map<String, List<long[]>>> results = new LinkedHashMap<>();
        final Map<String, Double> rates = new HashMap<>();
        final int tripsAtStart;
        long t0;
        Stage retry;
        boolean done;
        String error;

        // Scene state
        final List<Entity> penMobs = new ArrayList<>();
        final Map<String, Integer> deaths = new LinkedHashMap<>();
        final List<BlockPos> furnaces = new ArrayList<>();
        final List<BlockPos> smokers = new ArrayList<>();
        final List<BlockPos> hoppers = new ArrayList<>();
        final List<BlockPos> wheat = new ArrayList<>();
        final List<BlockPos[]> clocks = new ArrayList<>();
        boolean penBuilt;
        boolean roomBuilt;

        Bench(GameTestHelper helper) {
            this.helper = helper;
            this.fx = new TestFixture(helper);
            this.level = helper.getLevel();
            this.mode = readMode();
            boolean quick = mode.equals("quick");
            this.warmup = quick ? 20 : 300;
            this.measure = quick ? 40 : mode.equals("profile") ? 1200 : 600;
            this.rounds = quick || mode.equals("profile") ? 1 : 3;
            BlockPos base = helper.absolutePos(BlockPos.ZERO);
            int y = Math.max(base.getY() + 12, level.getMinBuildHeight() + 12);
            this.p1 = new BlockPos(base.getX() + 24, y, base.getZ() + 24);
            this.p2 = p1.offset(48, 0, 0);
            this.far = p1.offset(300, 0, 0);

            GameRules.BooleanValue spawning = level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING);
            boolean spawningBefore = spawning.get();
            spawning.set(false, level.getServer());
            GameRules.IntegerValue cramming = level.getGameRules().getRule(GameRules.RULE_MAX_ENTITY_CRAMMING);
            int crammingBefore = cramming.get();
            cramming.set(0, level.getServer()); // no cramming damage: the crowded pen keeps its mobs
            // A fixed time of day: villager schedules (and so the pen's cost) change with the time of day.
            GameRules.BooleanValue daylight = level.getGameRules().getRule(GameRules.RULE_DAYLIGHT);
            boolean daylightBefore = daylight.get();
            daylight.set(false, level.getServer());
            GameRules.BooleanValue weather = level.getGameRules().getRule(GameRules.RULE_WEATHER_CYCLE);
            boolean weatherBefore = weather.get();
            weather.set(false, level.getServer());
            // The GameTest server sets randomTickSpeed to 0; the scenes need vanilla's default 3 (farmland, wheat).
            GameRules.IntegerValue randomTicks = level.getGameRules().getRule(GameRules.RULE_RANDOMTICKING);
            int randomTicksBefore = randomTicks.get();
            randomTicks.set(3, level.getServer());
            fx.onCleanup(() -> randomTicks.set(randomTicksBefore, level.getServer()));
            level.setDayTime(6000L);
            level.setWeatherParameters(12000, 0, false, false);
            FieldManager.setOverloadBudgetForTests(0);
            fx.onCleanup(() -> {
                current = null;
                FieldManager.setOverloadBudgetForTests(-1);
                spawning.set(spawningBefore, level.getServer());
                cramming.set(crammingBefore, level.getServer());
                daylight.set(daylightBefore, level.getServer());
                weather.set(weatherBefore, level.getServer());
            });
            this.tripsAtStart = fx.manager.overloadTrips(level);

            fx.forceChunksAround(Vec3.atCenterOf(p1), 24);
            fx.forceChunksAround(Vec3.atCenterOf(p2), 24);
            fx.forceChunksAround(Vec3.atCenterOf(far), 16);
            clear(p1);
            clear(p2);
            this.a = placedPlayer(p1);
            this.b = placedPlayer(p2);
            this.f = placedPlayer(far);

            logMachine();
            plan();
            register();
            current = this;
        }

        private String readMode() {
            Path file = Path.of("localtime_perf.txt").toAbsolutePath();
            String m = "full";
            try {
                if (Files.exists(file)) {
                    String text = Files.readString(file).trim().toLowerCase(Locale.ROOT);
                    if (!text.isEmpty()) {
                        m = text.split("\\s+")[0];
                    }
                }
            } catch (IOException e) {
                LocalTime.LOGGER.warn(TAG + "could not read {}", file, e);
            }
            log("mode {} (from {})", m, file);
            return m;
        }

        private void logMachine() {
            Runtime rt = Runtime.getRuntime();
            log("machine: java {} ({}), {} available processors, max heap {} MiB, os {} {}",
                    System.getProperty("java.version"), System.getProperty("java.vm.name"), rt.availableProcessors(),
                    rt.maxMemory() / (1024 * 1024), System.getProperty("os.name"), System.getProperty("os.version"));
            log("jvm args: {}", ManagementFactory.getRuntimeMXBean().getInputArguments());
            log("randomTickSpeed {} (set for the run)", level.getGameRules().getInt(GameRules.RULE_RANDOMTICKING));
            log("scene positions: pen {} room {} far owner {}; warm-up {} measured {} rounds {}", p1, p2, far, warmup,
                    measure, rounds);
        }

        private ServerPlayer placedPlayer(BlockPos feet) {
            ServerPlayer p = fx.player(true);
            level.setBlock(feet.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
            Vec3 at = Vec3.atBottomCenterOf(feet);
            p.teleportTo(level, at.x, at.y, at.z, 0.0F, 0.0F);
            p.setDeltaMovement(Vec3.ZERO);
            level.getChunkSource().move(p);
            return p;
        }

        // ---- plan ----

        private void plan() {
            List<ServerPlayer> none = List.of();
            Config cNone = new Config("none", 1.0, none, 0);
            Config[] penConfigs = {cNone, new Config("0.25x", 0.25, List.of(a), 1), new Config("2x", 2.0, List.of(a), 8),
                    new Config("4x", 4.0, List.of(a), 16), new Config("8x", 8.0, List.of(a), 32)};
            Config[] roomConfigs = {cNone, new Config("0.25x", 0.25, List.of(b), 1), new Config("2x", 2.0, List.of(b), 8),
                    new Config("4x", 4.0, List.of(b), 16), new Config("8x", 8.0, List.of(b), 32)};
            Config[] bothConfigs = {cNone, new Config("far-8x", 8.0, List.of(f), 32),
                    new Config("multi-4x", 4.0, List.of(a, b), 16)};
            switch (mode) {
                case "profile" -> {
                    act(() -> buildPen(p1));
                    settle();
                    stages.add(new Measure("pen", penConfigs[4], 0, true, 1200));
                    act(() -> teardown(p1));
                    act(() -> buildRoom(p2));
                    settle();
                    stages.add(new Measure("room", roomConfigs[4], 0, true, 8000));
                    act(() -> buildPen(p1));
                    settle();
                    stages.add(new Measure("both", bothConfigs[1], 0, true, 3000));
                }
                case "lithium" -> {
                    act(() -> buildPen(p1));
                    settle();
                    rounds("pen", new Config[] {penConfigs[0], penConfigs[4]});
                    act(() -> teardown(p1));
                    act(() -> buildRoom(p2));
                    settle();
                    rounds("room", new Config[] {roomConfigs[0], roomConfigs[4]});
                }
                default -> {
                    act(() -> buildPen(p1));
                    settle();
                    rounds("pen", penConfigs);
                    act(() -> teardown(p1));
                    settle();
                    rounds("empty", new Config[] {cNone});
                    act(() -> buildRoom(p2));
                    settle();
                    rounds("room", roomConfigs);
                    act(() -> buildPen(p1));
                    settle();
                    rounds("both", bothConfigs);
                }
            }
            act(this::summary);
        }

        private void rounds(String scene, Config[] configs) {
            for (int r = 0; r < rounds; r++) {
                for (int i = 0; i < configs.length; i++) {
                    stages.add(new Measure(scene, configs[(i + r) % configs.length], r, false, measure));
                }
            }
        }

        private void act(Runnable action) {
            stages.add(last -> {
                action.run();
                return true;
            });
        }

        /** Waits until every scene position is entity-ticking, then 40 more ticks. */
        private void settle() {
            int[] waited = {0};
            BooleanSupplier ready = () -> level.isPositionEntityTicking(p1) && level.isPositionEntityTicking(p2)
                    && level.isPositionEntityTicking(far);
            stages.add(last -> {
                if (++waited[0] > 1200) {
                    throw new IllegalStateException("scene chunks never became entity-ticking");
                }
                return ready.getAsBoolean();
            });
            // Let a freshly built scene settle (mobs spread out, furnaces light, JIT) before the first measurement, so
            // the first configuration of round 0 is not measured on a cold scene.
            int settleTicks = mode.equals("quick") ? 40 : 600;
            int[] idle = {0};
            stages.add(last -> ++idle[0] >= settleTicks);
        }

        // ---- tick ----

        void onPost(long now) {
            long dt = t0 == 0 ? 0 : now - t0;
            drainConnections();
            if (done) {
                return;
            }
            try {
                Stage s = stages.peekFirst();
                if (s == null) {
                    done = true;
                    return;
                }
                if (s.tick(dt)) {
                    stages.pollFirst();
                    if (retry != null) {
                        stages.addFirst(retry);
                        retry = null;
                    }
                    if (stages.isEmpty()) {
                        done = true;
                    }
                }
            } catch (RuntimeException | Error e) {
                LocalTime.LOGGER.error(TAG + "benchmark stage failed", e);
                error = "benchmark stage failed: " + e;
                done = true;
            }
        }

        /** Mock player connections are never ticked; drop what the server queued so the queues do not grow. */
        private void drainConnections() {
            for (ServerPlayer p : new ServerPlayer[] {a, b, f}) {
                if (p == null) {
                    continue;
                }
                Connection c = p.connection.getConnection();
                if (c.channel() instanceof EmbeddedChannel ch) {
                    Object m;
                    while ((m = ch.readOutbound()) != null) {
                        ReferenceCountUtil.release(m);
                    }
                }
            }
        }

        // ---- scenes ----

        private void set(BlockPos pos, BlockState state) {
            level.setBlock(pos, state, Block.UPDATE_CLIENTS);
        }

        private AABB box(BlockPos c) {
            return new AABB(c.getX() - 9, c.getY() - 8, c.getZ() - 9, c.getX() + 10, c.getY() + 8, c.getZ() + 10);
        }

        /** Discards every non-player entity near {@code c}, empties containers, sets the scene box to air. */
        private void clear(BlockPos c) {
            for (Entity e : level.getEntitiesOfClass(Entity.class, box(c), e -> !(e instanceof Player))) {
                e.discard();
            }
            for (BlockPos pos : BlockPos.betweenClosed(c.offset(-8, -7, -8), c.offset(8, 6, 8))) {
                BlockEntity be = level.getBlockEntity(pos);
                if (be instanceof Container container) {
                    container.clearContent();
                }
                set(pos, Blocks.AIR.defaultBlockState());
            }
            set(c.below(), Blocks.STONE.defaultBlockState()); // the player's support
        }

        private void teardown(BlockPos c) {
            clear(c);
            penMobs.clear();
            penBuilt = false;
            log("teardown at {}", c);
        }

        /**
         * Mob pen around the owner's feet {@code c}: floor y-1, walls at x/z = +-6 (y 0..2), stone roof at y 3. Inner
         * wall x=0 (the owner stands in an enclosed cell at x=0,z=0); cows west (x -5..-1), villagers north-east
         * (x 1..5, z -5..-1) and zombies south-east (x 1..5, z 1..5), separated by stone (no line of sight). 50 single
         * items of 50 different kinds (unlimited lifetime) lie in the cows' part.
         */
        private void buildPen(BlockPos c) {
            clear(c);
            deaths.clear();
            BlockState stone = Blocks.STONE.defaultBlockState();
            for (int x = -6; x <= 6; x++) {
                for (int z = -6; z <= 6; z++) {
                    set(c.offset(x, -1, z), stone);
                    set(c.offset(x, 3, z), stone);
                    boolean outer = Math.abs(x) == 6 || Math.abs(z) == 6;
                    boolean inner = (x == 0 && Math.abs(z) <= 5) || ((z == 0 || z == 1) && x >= 1 && x <= 5);
                    if (outer || inner) {
                        for (int y = 0; y <= 2; y++) {
                            set(c.offset(x, y, z), stone);
                        }
                    }
                }
            }
            set(c, Blocks.AIR.defaultBlockState());
            set(c.above(), Blocks.AIR.defaultBlockState());
            set(c.offset(-1, 0, 0), stone);
            set(c.offset(-1, 1, 0), stone);
            Random rnd = new Random(12345L);
            spawn(EntityType.COW, 60, c, -5, -1, -5, 5, rnd);
            spawn(EntityType.VILLAGER, 40, c, 1, 5, -5, -1, rnd);
            spawn(EntityType.ZOMBIE, 50, c, 1, 5, 2, 5, rnd);
            int items = 0;
            for (Item item : BuiltInRegistries.ITEM) {
                if (items >= 50) {
                    break;
                }
                if (item == Items.AIR || new ItemStack(item).getMaxStackSize() != 64) {
                    continue;
                }
                double x = c.getX() - 5 + rnd.nextDouble() * 4.0 + 0.0;
                double z = c.getZ() - 5 + rnd.nextDouble() * 11.0;
                if (x > c.getX() - 1.0 && Math.abs(z - (c.getZ() + 0.5)) < 1.0) {
                    z += 2.0; // not on the pillar next to the owner's cell
                }
                ItemEntity e = new ItemEntity(level, x, c.getY() + 0.1, z, new ItemStack(item));
                e.setUnlimitedLifetime();
                e.setDeltaMovement(Vec3.ZERO);
                fx.add(e);
                penMobs.add(e);
                items++;
            }
            penBuilt = true;
            log("built mob pen at {}: {} entities", c, penMobs.size());
        }

        private <M extends Mob> void spawn(EntityType<M> type, int count, BlockPos c, int x0, int x1, int z0, int z1,
                Random rnd) {
            for (int i = 0; i < count; i++) {
                M m = type.create(level);
                if (m == null) {
                    throw new IllegalStateException("could not create " + type);
                }
                int x;
                int z;
                do {
                    x = x0 + rnd.nextInt(x1 - x0 + 1);
                    z = z0 + rnd.nextInt(z1 - z0 + 1);
                } while (x == -1 && z == 0); // the pillar
                // At the cell's centre: a mob whose eyes overlap a wall at spawn suffocates.
                m.moveTo(c.getX() + x + 0.45 + rnd.nextDouble() * 0.1, c.getY(), c.getZ() + z + 0.45
                        + rnd.nextDouble() * 0.1, rnd.nextFloat() * 360.0F, 0.0F);
                m.setPersistenceRequired();
                fx.add(m);
                penMobs.add(m);
            }
        }

        /**
         * Machine room around the owner's feet {@code c} (owner on a stone at y-1): 10x10 farmland at y-1 (four water
         * sources, the owner's stone) with wheat at y0; 64 furnaces at y+2 (8x8); 16 smokers at y+3 (4x4); 16 rings of 4
         * hoppers (64) at y-3, each ring passing items round; four repeater clocks (3x3 rings of 4 repeaters and 4 dust
         * corners) at y-5 on stone at y-6.
         */
        private void buildRoom(BlockPos c) {
            clear(c);
            furnaces.clear();
            smokers.clear();
            hoppers.clear();
            wheat.clear();
            clocks.clear();
            BlockState stone = Blocks.STONE.defaultBlockState();
            BlockState farmland = Blocks.FARMLAND.defaultBlockState().setValue(FarmBlock.MOISTURE, 7);
            for (int x = -5; x <= 4; x++) {
                for (int z = -5; z <= 4; z++) {
                    set(c.offset(x, -2, z), stone);
                    boolean water = (x == -3 || x == 2) && (z == -3 || z == 2);
                    if (x == 0 && z == 0) {
                        set(c.offset(x, -1, z), stone);
                    } else if (water) {
                        set(c.offset(x, -1, z), Blocks.WATER.defaultBlockState());
                    } else {
                        set(c.offset(x, -1, z), farmland);
                        BlockPos w = c.offset(x, 0, z);
                        set(w, ((CropBlock) Blocks.WHEAT).getStateForAge(0));
                        wheat.add(w);
                    }
                }
            }
            for (int x = -4; x <= 3; x++) {
                for (int z = -4; z <= 3; z++) {
                    BlockPos pos = c.offset(x, 2, z);
                    set(pos, Blocks.FURNACE.defaultBlockState());
                    furnaces.add(pos);
                }
            }
            for (int x = -2; x <= 1; x++) {
                for (int z = -2; z <= 1; z++) {
                    BlockPos pos = c.offset(x, 3, z);
                    set(pos, Blocks.SMOKER.defaultBlockState());
                    smokers.add(pos);
                }
            }
            // Hopper rings: (0,0) east -> (1,0) south -> (1,1) west -> (0,1) north -> (0,0).
            for (int rx = -4; rx <= 2; rx += 2) {
                for (int rz = -4; rz <= 2; rz += 2) {
                    hopper(c.offset(rx, -3, rz), Direction.EAST);
                    hopper(c.offset(rx + 1, -3, rz), Direction.SOUTH);
                    hopper(c.offset(rx + 1, -3, rz + 1), Direction.WEST);
                    hopper(c.offset(rx, -3, rz + 1), Direction.NORTH);
                }
            }
            for (int ox : new int[] {-4, 1}) {
                for (int oz : new int[] {-4, 1}) {
                    clock(c.offset(ox, -5, oz));
                }
            }
            refreshRoom();
            roomBuilt = true;
            log("built machine room at {}: {} furnaces, {} smokers, {} hoppers, {} wheat, {} clocks", c,
                    furnaces.size(), smokers.size(), hoppers.size(), wheat.size(), clocks.size());
        }

        private void hopper(BlockPos pos, Direction facing) {
            set(pos, Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, facing));
            if (level.getBlockEntity(pos) instanceof Container h) {
                h.setItem(0, new ItemStack(Items.COBBLESTONE, 16));
            }
            hoppers.add(pos);
        }

        /** A 3x3 ring at {@code o} (its north-west corner): repeaters on the sides, dust on the corners. */
        private void clock(BlockPos o) {
            BlockState stone = Blocks.STONE.defaultBlockState();
            for (int i = 0; i <= 2; i++) {
                for (int k = 0; k <= 2; k++) {
                    set(o.offset(i, -1, k), stone);
                }
            }
            // A repeater's input is at pos.relative(FACING), its output at the opposite side.
            BlockPos[] reps = {o.offset(1, 0, 0), o.offset(2, 0, 1), o.offset(1, 0, 2), o.offset(0, 0, 1)};
            Direction[] facing = {Direction.WEST, Direction.NORTH, Direction.EAST, Direction.SOUTH};
            for (int i = 0; i < 4; i++) {
                set(reps[i], Blocks.REPEATER.defaultBlockState().setValue(RepeaterBlock.FACING, facing[i]));
            }
            BlockPos[] corners = {o, o.offset(2, 0, 0), o.offset(2, 0, 2), o.offset(0, 0, 2)};
            for (BlockPos corner : corners) {
                set(corner, Blocks.REDSTONE_WIRE.defaultBlockState());
            }
            for (BlockPos corner : corners) {
                set(corner, Block.updateFromNeighbourShapes(Blocks.REDSTONE_WIRE.defaultBlockState(), level, corner));
            }
            clocks.add(reps);
            level.scheduleTick(reps[0], Blocks.REPEATER, 2);
        }

        /** Tops up furnaces and smokers (input, fuel, empty output); resets the wheat to age 0. */
        private void refreshRoom() {
            if (furnaces.isEmpty()) {
                return;
            }
            topUp(furnaces, Items.RAW_IRON);
            topUp(smokers, Items.BEEF);
            for (BlockPos w : wheat) {
                set(w, ((CropBlock) Blocks.WHEAT).getStateForAge(0));
            }
        }

        private void topUp(List<BlockPos> list, Item input) {
            for (BlockPos pos : list) {
                if (level.getBlockEntity(pos) instanceof AbstractFurnaceBlockEntity be) {
                    if (be.getItem(0).getCount() < 40) {
                        be.setItem(0, new ItemStack(input, 64));
                    }
                    if (be.getItem(1).getCount() < 40) {
                        be.setItem(1, new ItemStack(Items.COAL_BLOCK, 64));
                    }
                    be.setItem(2, ItemStack.EMPTY);
                }
            }
        }

        private void midWindowTopUp() {
            if (roomBuilt) {
                topUp(furnaces, Items.RAW_IRON);
                topUp(smokers, Items.BEEF);
            }
        }

        private String sceneState(Config cfg) {
            StringBuilder s = new StringBuilder();
            FieldIndex index = fx.index();
            if (penBuilt) {
                int alive = 0;
                int inside = 0;
                int covered = 0;
                AABB pen = new AABB(p1.getX() - 6, p1.getY() - 1, p1.getZ() - 6, p1.getX() + 7, p1.getY() + 3,
                        p1.getZ() + 7);
                for (Entity e : penMobs) {
                    if (!e.isRemoved()) {
                        alive++;
                        if (pen.contains(e.position())) {
                            inside++;
                        }
                        if (index.resolve(e.getX(), e.getY(), e.getZ()) != null) {
                            covered++;
                        }
                    }
                }
                Map<String, Integer> byType = new LinkedHashMap<>();
                for (Entity e : penMobs) {
                    if (!e.isRemoved()) {
                        byType.merge(e instanceof ItemEntity ? "item" : EntityType.getKey(e.getType()).getPath(), 1,
                                Integer::sum);
                    }
                }
                s.append(String.format(Locale.ROOT, " pen[alive=%d/%d inPen=%d covered=%d %s deaths=%s]", alive,
                        penMobs.size(), inside, covered, byType, deaths));
            }
            if (roomBuilt) {
                int furnLit = countLit(furnaces);
                int smokLit = countLit(smokers);
                int clocksAlive = 0;
                for (BlockPos[] reps : clocks) {
                    boolean on = false;
                    for (BlockPos r : reps) {
                        on |= level.getBlockState(r).getValue(BlockStateProperties.POWERED);
                    }
                    for (BlockPos r : reps) {
                        BlockPos o = r; // dust next to the repeater's output also counts
                        Direction out = level.getBlockState(r).getValue(RepeaterBlock.FACING).getOpposite();
                        BlockState dust = level.getBlockState(o.relative(out));
                        if (dust.is(Blocks.REDSTONE_WIRE) && dust.getValue(RedStoneWireBlock.POWER) > 0) {
                            on = true;
                        }
                    }
                    if (on) {
                        clocksAlive++;
                    }
                }
                int ageSum = 0;
                for (BlockPos w : wheat) {
                    BlockState st = level.getBlockState(w);
                    if (st.getBlock() instanceof CropBlock crop) {
                        ageSum += crop.getAge(st);
                    }
                }
                int covered = 0;
                List<BlockPos> all = new ArrayList<>();
                all.addAll(furnaces);
                all.addAll(smokers);
                all.addAll(hoppers);
                all.addAll(wheat);
                for (BlockPos[] reps : clocks) {
                    all.addAll(Arrays.asList(reps));
                }
                for (BlockPos pos : all) {
                    if (index.resolveBlock(pos.getX(), pos.getY(), pos.getZ()) != null) {
                        covered++;
                    }
                }
                s.append(String.format(Locale.ROOT,
                        " room[furnacesLit=%d/%d smokersLit=%d/%d clocksRunning=%d/%d wheatAgeSum=%d covered=%d/%d]",
                        furnLit, furnaces.size(), smokLit, smokers.size(), clocksAlive, clocks.size(), ageSum, covered,
                        all.size()));
            }
            return s.toString();
        }

        private int countLit(List<BlockPos> list) {
            int n = 0;
            for (BlockPos pos : list) {
                BlockState st = level.getBlockState(pos);
                if (st.hasProperty(BlockStateProperties.LIT) && st.getValue(BlockStateProperties.LIT)) {
                    n++;
                }
            }
            return n;
        }

        // ---- configuration ----

        private void apply(Config cfg) {
            for (ServerPlayer p : new ServerPlayer[] {a, b, f}) {
                fx.manager.deactivate(p);
            }
            for (ServerPlayer p : cfg.owners()) {
                ActivationResult r = fx.manager.activate(p, cfg.quarters());
                if (r != ActivationResult.ACTIVATED) {
                    throw new IllegalStateException("activation of " + cfg.label() + " gave " + r);
                }
            }
        }

        private void checkStillOn(Config cfg) {
            for (ServerPlayer p : cfg.owners()) {
                FieldRegistry.ActiveField<?> field = fx.manager.activeField(p.getUUID());
                if (field == null || field.rateQuarters() != cfg.quarters()) {
                    throw new IllegalStateException("field of " + p.getName().getString() + " not on at "
                            + cfg.label() + " at the end of the measurement: " + field);
                }
            }
            if (LevelStepper.isActive(level) != !cfg.owners().isEmpty()) {
                throw new IllegalStateException("stepper presence wrong for " + cfg.label());
            }
            if (fx.manager.overloadTrips(level) != tripsAtStart) {
                throw new IllegalStateException("overload protection tripped");
            }
        }

        // ---- a measurement ----

        private final class Measure implements Stage {
            final String scene;
            final Config cfg;
            final int round;
            final boolean profile;
            final int count;
            final long[] samples;
            int tick = -1;
            int n;
            long wallStart;
            long gcCount0;
            long gcTime0;
            long dispatchSum;
            long randomDrawSum;
            Recording recording;
            int attempt;
            double sysLoadSum;
            double procLoadSum;
            int loadSamples;

            Measure(String scene, Config cfg, int round, boolean profile, int count) {
                this(scene, cfg, round, profile, count, 0);
            }

            Measure(String scene, Config cfg, int round, boolean profile, int count, int attempt) {
                this.attempt = attempt;
                this.count = count;
                this.samples = new long[count];
                this.scene = scene;
                this.cfg = cfg;
                this.round = round;
                this.profile = profile;
            }

            @Override
            public boolean tick(long lastTickNanos) {
                if (tick < 0) {
                    apply(cfg);
                    refreshRoom();
                    tick = 0;
                    return false;
                }
                tick++;
                if (tick <= warmup) {
                    if (tick == warmup) {
                        startWindow();
                    }
                    return false;
                }
                samples[n++] = lastTickNanos;
                dispatchSum += LevelStepper.extraDispatches(level);
                randomDrawSum += localtime.step.world.RandomTickStepper.acceptedExtraDraws(level);
                if (n % 100 == 0) {
                    midWindowTopUp();
                }
                if (n % 50 == 0) {
                    sampleLoad();
                }
                if (n == count) {
                    finish();
                    return true;
                }
                return false;
            }

            private void startWindow() {
                long[] gc = gc();
                gcCount0 = gc[0];
                gcTime0 = gc[1];
                if (profile) {
                    recording = startRecording();
                }
                OS.getCpuLoad(); // resets the "recent" interval of both readings
                OS.getProcessCpuLoad();
                wallStart = System.nanoTime();
            }

            /** Machine-wide and this process's CPU load since the previous reading (fractions of all CPUs). */
            private void sampleLoad() {
                double sys = OS.getCpuLoad();
                double proc = OS.getProcessCpuLoad();
                if (sys >= 0 && proc >= 0) {
                    sysLoadSum += sys;
                    procLoadSum += proc;
                    loadSamples++;
                }
            }

            private void finish() {
                long wall = System.nanoTime() - wallStart;
                long[] gc = gc();
                if (n % 50 != 0) {
                    sampleLoad();
                }
                double sysLoad = loadSamples == 0 ? -1 : sysLoadSum / loadSamples;
                double procLoad = loadSamples == 0 ? -1 : procLoadSum / loadSamples;
                double others = sysLoad - procLoad;
                String load = String.format(Locale.ROOT, " load[machine=%.1f%% this=%.1f%% others=%.1f%% of %d cpus]",
                        sysLoad * 100, procLoad * 100, others * 100, Runtime.getRuntime().availableProcessors());
                if (others > BUSY && attempt < MAX_RETRIES) {
                    if (recording != null) {
                        recording.close();
                    }
                    log("DISCARDED (machine busy) scene={} config={} round={} attempt={}{} mean={} ms", scene,
                            cfg.label(), round, attempt, load, ms(stats(samples)[0]));
                    retry = new Measure(scene, cfg, round, profile, count, attempt + 1);
                    return;
                }
                Path jfr = null;
                if (recording != null) {
                    recording.stop();
                    jfr = Path.of("prof-" + scene + "-" + cfg.label() + ".jfr").toAbsolutePath();
                    try {
                        recording.dump(jfr);
                    } catch (IOException e) {
                        throw new IllegalStateException("could not dump " + jfr, e);
                    } finally {
                        recording.close();
                    }
                }
                checkStillOn(cfg);
                double[] st = stats(samples);
                log("RESULT scene={} config={} round={} mean={} median={} p95={} max={} ms ticks={} wallTps={} "
                                + "extraDispatchesPerTick={} extraRandomDrawsPerTick={} gc={} gcMs={} attempt={}{} "
                                + "fieldStillOn=yes{}",
                        scene, cfg.label(), round, ms(st[0]), ms(st[1]), ms(st[2]), ms(st[3]), n,
                        String.format(Locale.ROOT, "%.1f", n / (wall / 1e9)),
                        String.format(Locale.ROOT, "%.1f", dispatchSum / (double) n),
                        String.format(Locale.ROOT, "%.2f", randomDrawSum / (double) n), gc[0] - gcCount0,
                        gc[1] - gcTime0, attempt, load, sceneState(cfg));
                results.computeIfAbsent(scene, k -> new LinkedHashMap<>())
                        .computeIfAbsent(cfg.label(), k -> new ArrayList<>()).add(samples);
                rates.put(cfg.label(), cfg.rate());
                if (jfr != null) {
                    try {
                        analyse(scene + " " + cfg.label(), jfr);
                    } catch (IOException e) {
                        LocalTime.LOGGER.error(TAG + "analysis of {} failed", jfr, e);
                    }
                }
            }
        }

        // ---- summary ----

        private void summary() {
            log("================ SUMMARY (server tick wall time, ms; pooled over rounds) ================");
            double empty = Double.NaN;
            Map<String, List<long[]>> e = results.get("empty");
            if (e != null && e.containsKey("none")) {
                empty = stats(concat(e.get("none")))[0];
            }
            if (!Double.isNaN(empty)) {
                log("empty world (3 players, no scene, no field): mean {} ms", ms(empty));
            }
            for (Map.Entry<String, Map<String, List<long[]>>> sc : results.entrySet()) {
                String scene = sc.getKey();
                List<long[]> base = sc.getValue().get("none");
                double baseline = base == null ? Double.NaN : stats(concat(base))[0];
                log("--- scene {} ---", scene);
                log("{}", String.format(Locale.ROOT, "%-9s %9s %9s %9s %26s %9s %9s %7s %9s %7s", "config", "mean",
                        "median", "p95", "round means", "spread", "ideal", "ratio", "idealRef", "ratioR"));
                for (Map.Entry<String, List<long[]>> c : sc.getValue().entrySet()) {
                    String label = c.getKey();
                    double[] st = stats(concat(c.getValue()));
                    StringBuilder means = new StringBuilder();
                    double lo = Double.MAX_VALUE;
                    double hi = 0;
                    for (long[] s : c.getValue()) {
                        double m = stats(s)[0];
                        lo = Math.min(lo, m);
                        hi = Math.max(hi, m);
                        means.append(means.length() == 0 ? "" : "/").append(ms(m));
                    }
                    double rate = rates.getOrDefault(label, 1.0);
                    String ideal = "-";
                    String ratio = "-";
                    String idealRef = "-";
                    String ratioRef = "-";
                    if (!label.equals("none") && !label.startsWith("far") && !Double.isNaN(baseline)) {
                        double i = baseline * rate;
                        ideal = ms(i);
                        ratio = String.format(Locale.ROOT, "%.2f", st[0] / i);
                        if (!Double.isNaN(empty)) {
                            double ir = empty + (baseline - empty) * rate;
                            idealRef = ms(ir);
                            ratioRef = String.format(Locale.ROOT, "%.2f", st[0] / ir);
                        }
                    }
                    log("{}", String.format(Locale.ROOT, "%-9s %9s %9s %9s %26s %9s %9s %7s %9s %7s", label,
                            ms(st[0]), ms(st[1]), ms(st[2]), means, pct((hi - lo) / st[0]), ideal, ratio, idealRef,
                            ratioRef));
                    if (label.startsWith("far") && !Double.isNaN(baseline)) {
                        log("far field overhead over baseline: {} ms ({})", ms(st[0] - baseline),
                                pct((st[0] - baseline) / baseline));
                    }
                    if (label.equals("0.25x") && !Double.isNaN(baseline)) {
                        log("0.25x cheaper than baseline: {} ({} vs {} ms)", st[0] < baseline, ms(st[0]),
                                ms(baseline));
                    }
                }
            }
            log("ideal = baseline x rate (whole-tick baseline, so fixed per-tick costs are multiplied too); idealRef = "
                    + "empty + (baseline - empty) x rate (only the scene's own cost multiplied)");
            log("================ END SUMMARY ================");
        }
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Statistics

    private static long[] concat(List<long[]> parts) {
        int n = 0;
        for (long[] p : parts) {
            n += p.length;
        }
        long[] all = new long[n];
        int i = 0;
        for (long[] p : parts) {
            System.arraycopy(p, 0, all, i, p.length);
            i += p.length;
        }
        return all;
    }

    /** mean, median, 95th percentile, max (nanoseconds). */
    private static double[] stats(long[] s) {
        long[] c = s.clone();
        Arrays.sort(c);
        int n = c.length;
        double sum = 0;
        for (long v : c) {
            sum += v;
        }
        double median = n % 2 == 1 ? c[n / 2] : (c[n / 2 - 1] + c[n / 2]) / 2.0;
        double p95 = c[Math.max(0, (int) Math.ceil(0.95 * n) - 1)];
        return new double[] {sum / n, median, p95, c[n - 1]};
    }

    private static long[] gc() {
        long count = 0;
        long time = 0;
        for (GarbageCollectorMXBean bean : ManagementFactory.getGarbageCollectorMXBeans()) {
            count += Math.max(0, bean.getCollectionCount());
            time += Math.max(0, bean.getCollectionTime());
        }
        return new long[] {count, time};
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Flight Recorder

    private static boolean jfrConfigured;

    private static Recording startRecording() {
        if (!jfrConfigured) {
            jfrConfigured = true;
            try {
                MBeanServer server = ManagementFactory.getPlatformMBeanServer();
                Object r = server.invoke(new ObjectName("com.sun.management:type=DiagnosticCommand"), "jfrConfigure",
                        new Object[] {new String[] {"stackdepth=1024"}}, new String[] {String[].class.getName()});
                log("JFR.configure stackdepth=1024: {}", String.valueOf(r).replace('\n', ' '));
            } catch (Exception e) {
                LocalTime.LOGGER.warn(TAG + "JFR.configure failed; default stack depth 64", e);
            }
        }
        Recording rec = new Recording();
        rec.setName("localtime_perf");
        rec.enable("jdk.ExecutionSample").withPeriod(Duration.ofMillis(2)).withStackTrace();
        rec.enable("jdk.ObjectAllocationSample").with("throttle", "1000/s").withStackTrace();
        rec.enable("jdk.GarbageCollection");
        rec.setToDisk(true);
        rec.start();
        return rec;
    }

    /** Mod frames (as {@link #name}) whose call into game code is vanilla's own round-one body. */
    private static final Set<String> ROUND_ONE_ENTRIES = Set.of("step.entity.EntityStepper.roundOne",
            "step.entity.EntityStepper.roundOnePlayerGroup");
    /** Mod frames whose call into game code is an extra step (rounds 2 and up). */
    private static final Set<String> EXTRA_ENTRIES = Set.of("step.entity.EntityStepper.extraStep",
            "step.entity.EntityStepper.extraStepInPlayerGroup", "step.entity.EntityStepper.mayStepPassenger",
            "step.block.TickerSlots.extraStep", "ServerLevel.localtime$tickBlock", "ServerLevel.localtime$tickFluid",
            "ServerLevel.localtime$doBlockEvent", "step.world.RandomTickStepper.extraDraws",
            "ServerPlayer.localtime$livingStep", "step.player.PlayerItems.levelItem",
            "step.player.PlayerItems.runConnection");

    private static boolean isMod(RecordedFrame f) {
        String type = f.getMethod().getType().getName();
        if (type.startsWith("localtime.gametest.")) {
            return false;
        }
        return type.startsWith("localtime.") || f.getMethod().getName().contains("localtime$");
    }

    private static boolean isLibrary(RecordedFrame f) {
        String t = f.getMethod().getType().getName();
        return t.startsWith("java.") || t.startsWith("jdk.") || t.startsWith("sun.") || t.startsWith("it.unimi.")
                || t.startsWith("com.google.") || t.startsWith("org.spongepowered.") || t.startsWith("com.llamalad7.")
                || t.startsWith("org.objectweb.") || t.startsWith("org.slf4j.") || t.startsWith("org.apache.");
    }

    private static String name(RecordedFrame f) {
        String t = f.getMethod().getType().getName();
        int dot = t.lastIndexOf('.');
        return (t.startsWith("localtime.") ? t.substring("localtime.".length()) : t.substring(dot + 1)) + "."
                + f.getMethod().getName();
    }

    private static String nameLine(RecordedFrame f) {
        return name(f) + ":" + f.getLineNumber();
    }

    private static void analyse(String label, Path file) throws IOException {
        List<RecordedEvent> events = RecordingFile.readAllEvents(file);
        int total = 0;
        int withMod = 0;
        int truncated = 0;
        int modSelf = 0;
        int modHelper = 0;
        int vanillaUnderMod = 0;
        Map<String, Integer> selfAll = new HashMap<>();
        Map<String, Integer> selfMod = new HashMap<>();
        Map<String, Integer> inclMod = new HashMap<>();
        Map<String, Integer> bookLines = new HashMap<>();
        Map<String, Integer> helperCalls = new HashMap<>();
        Map<String, Integer> vanillaEntry = new HashMap<>();
        int stepRoundOne = 0;
        int stepExtra = 0;
        Map<String, Integer> playerStep = new HashMap<>();
        Map<String, Integer> inclLines = new HashMap<>();
        Map<String, Integer> allocSiteCounts = new HashMap<>();
        int allocSamples = 0;
        int allocModSamples = 0;
        int mixinAllocSamples = 0;
        long mixinAlloc = 0;
        long allocTotal = 0;
        long allocMod = 0;
        Map<String, Long> allocSites = new HashMap<>();
        Map<String, Long> allocTop = new HashMap<>();
        for (RecordedEvent ev : events) {
            String type = ev.getEventType().getName();
            if (type.equals("jdk.ExecutionSample")) {
                RecordedThread t = ev.getThread("sampledThread");
                RecordedStackTrace st = ev.getStackTrace();
                if (t == null || st == null || !"Server thread".equals(t.getJavaName())) {
                    continue;
                }
                List<RecordedFrame> fr = st.getFrames();
                if (fr.isEmpty()) {
                    continue;
                }
                total++;
                if (st.isTruncated()) {
                    truncated++;
                }
                selfAll.merge(name(fr.get(0)), 1, Integer::sum);
                int idx = -1;
                Set<String> seen = new HashSet<>();
                for (int i = 0; i < fr.size(); i++) {
                    if (isMod(fr.get(i))) {
                        if (idx < 0) {
                            idx = i;
                        }
                        seen.add(name(fr.get(i)));
                    }
                }
                if (idx < 0) {
                    continue;
                }
                withMod++;
                for (String s : seen) {
                    inclMod.merge(s, 1, Integer::sum);
                }
                for (int i = fr.size() - 1; i >= 2; i--) {
                    if (name(fr.get(i)).equals("step.player.PlayerStepState.runLiving")) {
                        // What a covered player's extra living step spends its time in: two frames below the wrapper.
                        int j = i - 1;
                        while (j > 0 && isMod(fr.get(j))) {
                            j--;
                        }
                        String chain = name(fr.get(j)) + (j > 0 ? " > " + name(fr.get(j - 1)) : "")
                                + (j > 1 ? " > " + name(fr.get(j - 2)) : "");
                        playerStep.merge(chain, 1, Integer::sum);
                        break;
                    }
                }
                Set<String> seenLines = new HashSet<>();
                for (RecordedFrame f : fr) {
                    if (isMod(f)) {
                        seenLines.add(nameLine(f));
                    }
                    if (f.getMethod().getType().getName().startsWith("org.spongepowered.")) {
                        seenLines.add("(mixin runtime) " + name(f));
                    }
                }
                for (String s : seenLines) {
                    inclLines.merge(s, 1, Integer::sum);
                }
                if (idx == 0) {
                    modSelf++;
                    selfMod.merge(name(fr.get(0)), 1, Integer::sum);
                    bookLines.merge(nameLine(fr.get(0)), 1, Integer::sum);
                } else {
                    boolean game = false;
                    for (int j = 0; j < idx; j++) {
                        if (!isLibrary(fr.get(j))) {
                            game = true;
                            break;
                        }
                    }
                    if (game) {
                        vanillaUnderMod++;
                        vanillaEntry.merge(nameLine(fr.get(idx)), 1, Integer::sum);
                        String entry = name(fr.get(idx));
                        if (ROUND_ONE_ENTRIES.contains(entry) || entry.contains("stepLivingSimulation")) {
                            stepRoundOne++;
                        } else if (EXTRA_ENTRIES.contains(entry) || entry.contains("stepMiningClock")) {
                            stepExtra++;
                        }
                    } else {
                        modHelper++;
                        bookLines.merge(nameLine(fr.get(idx)), 1, Integer::sum);
                        helperCalls.merge(nameLine(fr.get(idx)) + " -> " + name(fr.get(idx - 1)) + " ... "
                                + name(fr.get(0)), 1, Integer::sum);
                    }
                }
            } else if (type.equals("jdk.ObjectAllocationSample")) {
                RecordedThread t = ev.getThread("eventThread");
                RecordedStackTrace st = ev.getStackTrace();
                if (t == null || st == null || !"Server thread".equals(t.getJavaName())) {
                    continue;
                }
                long w = ev.getLong("weight");
                allocTotal += w;
                String cls = ev.getClass("objectClass").getName();
                List<RecordedFrame> fr = st.getFrames();
                allocSamples++;
                if (!fr.isEmpty()) {
                    allocTop.merge(cls + " @ " + nameLine(fr.get(0)), w, Long::sum);
                }
                if (cls.startsWith("org.spongepowered.")) {
                    mixinAllocSamples++;
                    mixinAlloc += w;
                }
                for (int i = 0; i < fr.size(); i++) {
                    if (isMod(fr.get(i))) {
                        boolean own = true;
                        for (int j = 0; j < i; j++) {
                            if (!isLibrary(fr.get(j))) {
                                own = false;
                                break;
                            }
                        }
                        if (own) {
                            allocMod += w;
                            allocModSamples++;
                            allocSites.merge(cls + " @ " + nameLine(fr.get(i)), w, Long::sum);
                            allocSiteCounts.merge(cls + " @ " + nameLine(fr.get(i)), 1, Integer::sum);
                        }
                        break;
                    }
                }
            }
        }
        log("################ PROFILE {} ({}) ################", label, file);
        log("server-thread execution samples: {}; truncated stacks: {}", total, truncated);
        if (total == 0) {
            return;
        }
        log("samples with a localtime frame anywhere: {} ({})", withMod, pct(withMod / (double) total));
        log("  mod self (top frame is mod code): {} ({})", modSelf, pct(modSelf / (double) total));
        log("  mod helper (only JDK/fastutil/mixin-library frames above the nearest mod frame): {} ({})", modHelper,
                pct(modHelper / (double) total));
        log("  game code under a mod frame (vanilla/neoforge/other mods above the nearest mod frame): {} ({})",
                vanillaUnderMod, pct(vanillaUnderMod / (double) total));
        int bookkeeping = withMod - stepRoundOne - stepExtra;
        log("split of the samples with a localtime frame (by the nearest mod frame below the top):");
        log("  round one, vanilla's own body passed through a mod wrapper (EntityStepper.roundOne, the player's"
                + " living-simulation wrap): {} ({})", stepRoundOne, pct(stepRoundOne / (double) total));
        log("  extra steps, game code run as an extra step (EntityStepper.extraStep, TickerSlots.extraStep, "
                + "ServerLevel.localtime$tickBlock/tickFluid/doBlockEvent, RandomTickStepper.extraDraws, "
                + "ServerPlayer.localtime$livingStep, PlayerItems.levelItem/runConnection, ...): {} ({})", stepExtra,
                pct(stepExtra / (double) total));
        log("  mod bookkeeping (everything else under a mod frame: mod code itself, library calls it makes, and the "
                + "game checks it calls itself such as isInTickList or inEntityTickingRange): {} ({})", bookkeeping,
                pct(bookkeeping / (double) total));
        top("top 15 localtime methods by self time", selfMod, total, 15);
        top("top 15 localtime methods by inclusive time", inclMod, total, 15);
        top("top 15 mod bookkeeping lines (self + library helpers, by nearest mod frame)", bookLines, total, 15);
        top("top 15 mod -> library helper calls", helperCalls, total, 15);
        top("top 15 mod frames directly below game code (entry points of game work run through the mod)",
                vanillaEntry, total, 15);
        top("top 40 localtime frames (method:line) and mixin-runtime methods by inclusive time", inclLines, total, 40);
        top("top 10 call chains inside a covered player's extra living step (PlayerStepState.runLiving)",
                playerStep, total, 10);
        top("top 25 methods overall by self time (server thread)", selfAll, total, 25);
        log("allocation samples (server thread): {}, sampled weight {} MB; allocated by mod code itself (mod frame "
                        + "with only library frames above it): {} samples ({}), {} MB ({}); mixin runtime objects "
                        + "(CallbackInfo etc.): {} samples, {} MB", allocSamples, allocTotal / 1_000_000,
                allocModSamples, pct(allocSamples == 0 ? 0 : allocModSamples / (double) allocSamples),
                allocMod / 1_000_000, pct(allocTotal == 0 ? 0 : allocMod / (double) allocTotal), mixinAllocSamples,
                mixinAlloc / 1_000_000);
        topLong("top 15 mod-own allocation sites by weight", allocSites, allocTotal, 15);
        top("top 15 mod-own allocation sites by sample count", allocSiteCounts, Math.max(1, allocSamples), 15);
        topLong("top 10 allocation sites overall (top frame)", allocTop, allocTotal, 10);
        log("################ END PROFILE {} ################", label);
    }

    private static void top(String title, Map<String, Integer> map, int total, int n) {
        log("{}:", title);
        map.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue(Comparator.reverseOrder()))
                .limit(n).forEach(e -> log("  {} {}  {}", String.format(Locale.ROOT, "%6d", e.getValue()),
                        String.format(Locale.ROOT, "%6s", pct(e.getValue() / (double) total)), e.getKey()));
    }

    private static void topLong(String title, Map<String, Long> map, long total, int n) {
        log("{}:", title);
        map.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue(Comparator.reverseOrder()))
                .limit(n).forEach(e -> log("  {} MB {}  {}", e.getValue() / 1_000_000,
                        String.format(Locale.ROOT, "%6s", pct(total == 0 ? 0 : e.getValue() / (double) total)),
                        e.getKey()));
    }
}
