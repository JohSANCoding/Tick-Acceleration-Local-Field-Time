package localtime.gametest;

import java.util.ArrayList;
import java.util.List;
import localtime.LocalTime;
import localtime.config.ServerConfig;
import localtime.field.ActivationResult;
import localtime.field.Field;
import localtime.field.FieldIndex;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.storage.ChunkSerializer;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.ticks.LevelChunkTicks;
import net.minecraft.world.ticks.ScheduledTick;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * GameTests for a pending scheduled block tick that goes through a save, an unload and a re-entry (leftover fixture 2;
 * DECISIONS.md, D38: entries keep an ordinary absolute trigger, {@code trigger - gameTime} is the remaining delay in
 * local steps).
 *
 * <p><b>Method.</b> Three lit redstone lamps are placed with no neighbour updates, so nothing but an explicit
 * {@code scheduleTick} turns them off: S inside a 4x field, C (the saved control) and V (a vanilla control that is never
 * saved) outside every field. At the end of tick 0 each gets {@code scheduleTick(pos, REDSTONE_LAMP, 100)}. At the end
 * of tick {@link #SAVE_AT} the chunks of S and C are serialised by the real chunk serialiser
 * ({@code ChunkSerializer.write}, which writes {@code block_ticks} with {@code LevelChunkTicks.save(gameTime, ...)}),
 * and the two entries are removed from the level's queue, as an unload removes the chunk's container. At the end of
 * tick {@link #RELOAD_AT} the saved {@code block_ticks} lists are read back as {@code ChunkSerializer.read} does
 * ({@code LevelChunkTicks.load}), unpacked with the current game time as {@code ServerLevel.startTickingChunk} does, and
 * the two entries are put back into the level's queue.
 *
 * <p><b>Why not a real unload.</b> A field is centred on its owner and moves with it; the owner's chunks are kept loaded
 * by its player ticket, so the chunk of a position inside a field cannot unload while the field is there. A real
 * unload therefore needs the owner to leave (the position is then outside the field) and a re-entry loads the chunk
 * again. The round trip here runs the real serialiser on a live chunk and the real parse and unpack, but not
 * {@code ChunkMap}'s unload and load.
 *
 * <p>The local step at which S fires is observed by a pig standing in the field: in round {@code r} of a tick the pig
 * steps after the scheduled ticks of that round, so the pig's step count at its first step that sees S unlit is the
 * local step in which S fired.
 */
@GameTestHolder(LocalTime.MODID)
@PrefixGameTestTemplate(false)
public final class ScheduledTickSaveGameTests {
    private static final int FAST = 16; // 4x
    private static final int TIMEOUT = 1200;
    private static final int HEIGHT = 3;
    private static final int DELAY = 100;
    private static final int SAVE_AT = 10;
    private static final int RELOAD_AT = 12;
    private static final int END = DELAY + (RELOAD_AT - SAVE_AT) + 10;
    private static final String LAMP_ID = "minecraft:redstone_lamp";

    private ScheduledTickSaveGameTests() {
    }

    /**
     * The field stays on. At the save S has taken 40 local steps (10 ticks) and has 60 left: the saved delay is 60, C's
     * is 90. After the reload S fires in its 60th local step after the reload (tick 12 + 15 = 27, round 4), C in tick
     * 102 (90 ticks after the reload; vanilla's queue does not run while unloaded) and V in tick 100. None fires twice.
     */
    @GameTest(template = "empty", batch = "localtime_sched_save_fast", timeoutTicks = TIMEOUT)
    public static void pendingTickInAFieldSurvivesSaveUnloadAndReentry(GameTestHelper helper) {
        run(helper, false);
    }

    /**
     * The same, with the field switched off right after the save: S, saved with 60 local steps left, fires 60 game
     * ticks after the reload (tick 72), C in tick 102, V in tick 100. None is lost or fires twice.
     */
    @GameTest(template = "empty", batch = "localtime_sched_save_off", timeoutTicks = TIMEOUT)
    public static void pendingTickSavedInAFieldFiresAtNormalSpeedWhenTheFieldIsOffAtReload(GameTestHelper helper) {
        run(helper, true);
    }

    private static void run(GameTestHelper helper, boolean fieldOff) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        helper.assertValueEqual(fx.manager.activate(owner, FAST), ActivationResult.ACTIVATED, "activation");
        Run r = new Run(fx, owner, fieldOff);
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(r::origins))
                .thenWaitUntil(r::assertTicking)
                .thenExecute(fx.step(r::build))
                .thenWaitUntil(() -> fx.assertEntityTicking(r.pig))
                .thenExecute(fx.step(r::start))
                .thenWaitUntil(r::assertDone)
                .thenExecute(fx.step(r::check))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    private static final class Run {
        final TestFixture fx;
        final GameTestHelper helper;
        final ServerPlayer owner;
        final boolean fieldOff;
        /** S (inside), C (saved control), V (vanilla control, never saved). */
        final BlockPos[] pos = new BlockPos[3];
        final List<BlockPos> placed = new ArrayList<>();
        Pig pig;
        boolean done;
        boolean scheduled;
        int n;
        int pigSteps;
        int pigAtSave = -1;
        int pigAtReload = -1;
        int pigAtFire = -1;
        int pigFireTick = -1;
        /** Remaining delay ({@code trigger - gameTime}) of S and C in the live queue just before the save. */
        final long[] liveBeforeSave = {Long.MIN_VALUE, Long.MIN_VALUE};
        /** Entries at S and C in the saved {@code block_ticks}, and their saved delay {@code t}. */
        final int[] savedCount = new int[2];
        final int[] savedDelay = {Integer.MIN_VALUE, Integer.MIN_VALUE};
        final ListTag[] saved = new ListTag[2];
        /** Entries at S and C after load and unpack, and their remaining delay. */
        final int[] reloadedCount = new int[2];
        final long[] reloadedRemaining = {Long.MIN_VALUE, Long.MIN_VALUE};
        /** First tick at whose end S, C, V is unlit; each is relit at that moment. */
        final int[] offTick = {-1, -1, -1};
        /** Ticks at whose end a lamp was found unlit (more than one means it fired again after being relit). */
        final int[] offCount = new int[3];
        /** Ticks at whose end a lamp still had a pending tick after it had fired. */
        final int[] pendingAfterFire = new int[3];
        /** Ticks during the unloaded gap at whose end S or C had a pending entry in the level. */
        int pendingInGap;
        final List<Integer> fieldSteps = new ArrayList<>();

        Run(TestFixture fx, ServerPlayer owner, boolean fieldOff) {
            this.fx = fx;
            this.helper = fx.helper;
            this.owner = owner;
            this.fieldOff = fieldOff;
            fx.onCleanup(this::cleanupOwn);
            TickProbe.takeError();
        }

        ServerLevel level() {
            return fx.level();
        }

        void origins() {
            FieldIndex index = fx.index();
            helper.assertValueEqual(index.size(), 1, "fields in the index");
            Field f = index.fields().get(0);
            Vec3 c = new Vec3(f.x(), f.y(), f.z());
            pos[0] = BlockPos.containing(c.x - 4, c.y + HEIGHT, c.z);
            pos[1] = pos[0].offset(2 * ServerConfig.radius() + 12, 0, 0);
            pos[2] = pos[1].offset(0, 0, 3);
            fx.forceChunksAround(c, 2 * ServerConfig.radius() + 30);
        }

        void assertTicking() {
            for (BlockPos p : pos) {
                helper.assertTrue(level().shouldTickBlocksAt(p) && level().isPositionEntityTicking(p),
                        "waiting for ticking chunks at " + p);
            }
        }

        void build() {
            FieldIndex index = fx.index();
            helper.assertTrue(index.resolveBlock(pos[0].getX(), pos[0].getY(), pos[0].getZ()) != null, "S in field");
            for (int i = 1; i < 3; i++) {
                helper.assertTrue(index.resolveBlock(pos[i].getX(), pos[i].getY(), pos[i].getZ()) == null,
                        "control " + i + " outside every field");
            }
            for (BlockPos p : pos) {
                helper.assertTrue(level().getBlockState(p).isAir(), "test position " + p + " is not air");
                placed.add(p.immutable());
                level().setBlock(p, litLamp(), Block.UPDATE_CLIENTS);
            }
            Pig p = EntityType.PIG.create(level());
            helper.assertTrue(p != null, "pig");
            Vec3 at = Vec3.atBottomCenterOf(pos[0].above(2));
            p.moveTo(at.x, at.y, at.z, 0.0F, 0.0F);
            p.setNoAi(true);
            p.setNoGravity(true);
            p.setInvulnerable(true);
            p.setPersistenceRequired();
            p.setSilent(true);
            pig = fx.add(p);
            helper.assertTrue(index.resolve(pig.getX(), pig.getY(), pig.getZ()) != null, "pig in the field");
        }

        void start() {
            TickProbe.everyEntityTick(pig, false, () -> {
                if (done) {
                    return true;
                }
                if (!scheduled) {
                    return false;
                }
                pigSteps++;
                if (pigAtFire < 0 && !lit(pos[0])) {
                    pigAtFire = pigSteps;
                    pigFireTick = n + 1; // n counts completed ticks
                }
                return false;
            });
            TickProbe.everyLevelTick(level(), true, () -> {
                if (done) {
                    return true;
                }
                if (!scheduled) {
                    for (BlockPos p : pos) {
                        level().scheduleTick(p, Blocks.REDSTONE_LAMP, DELAY);
                    }
                    scheduled = true;
                    return false;
                }
                n++;
                FieldIndex index = fx.index();
                fieldSteps.add(index.isEmpty() ? 0 : localtime.step.RandomTickStepper.fieldSteps(level(),
                        index.fields().get(0)));
                for (int i = 0; i < 3; i++) {
                    boolean pending = pending(pos[i]);
                    if (n > SAVE_AT && n <= RELOAD_AT && i < 2 && pending) {
                        pendingInGap++;
                    }
                    if (offTick[i] >= 0 && pending) {
                        pendingAfterFire[i]++;
                    }
                    if (!lit(pos[i])) {
                        offCount[i]++;
                        if (offTick[i] < 0) {
                            offTick[i] = n;
                        }
                        level().setBlock(pos[i], litLamp(), Block.UPDATE_CLIENTS); // a second firing would show
                    }
                }
                if (n == SAVE_AT) {
                    save();
                }
                if (n == RELOAD_AT) {
                    reload();
                }
                if (n >= END) {
                    done = true;
                    return true;
                }
                return false;
            });
        }

        private void save() {
            pigAtSave = pigSteps;
            long g = level().getGameTime();
            for (int i = 0; i < 2; i++) {
                ScheduledTick<Block> live = liveEntry(pos[i]);
                if (live != null) {
                    liveBeforeSave[i] = live.triggerTick() - g;
                }
                LevelChunk chunk = level().getChunkAt(pos[i]);
                CompoundTag tag = ChunkSerializer.write(level(), chunk);
                ListTag ticks = tag.getList("block_ticks", Tag.TAG_COMPOUND);
                saved[i] = ticks;
                for (int j = 0; j < ticks.size(); j++) {
                    CompoundTag t = ticks.getCompound(j);
                    if (t.getInt("x") == pos[i].getX() && t.getInt("y") == pos[i].getY()
                            && t.getInt("z") == pos[i].getZ() && LAMP_ID.equals(t.getString("i"))) {
                        savedCount[i]++;
                        savedDelay[i] = t.getInt("t");
                    }
                }
                // What an unload does to the queue: the chunk's container leaves the level.
                level().getBlockTicks().clearArea(new BoundingBox(pos[i]));
            }
            if (fieldOff && !fx.manager.deactivate(owner)) {
                throw new IllegalStateException("the field was not on at the save");
            }
        }

        private void reload() {
            pigAtReload = pigSteps;
            long g = level().getGameTime();
            for (int i = 0; i < 2; i++) {
                LevelChunkTicks<Block> container = LevelChunkTicks.load(saved[i],
                        id -> BuiltInRegistries.BLOCK.getOptional(ResourceLocation.tryParse(id)), new ChunkPos(pos[i]));
                container.unpack(g); // ServerLevel.startTickingChunk: chunk.unpackTicks(gameTime)
                BlockPos p = pos[i];
                List<ScheduledTick<Block>> mine = container.getAll()
                        .filter(t -> t.pos().equals(p) && t.type() == Blocks.REDSTONE_LAMP).toList();
                reloadedCount[i] = mine.size();
                for (ScheduledTick<Block> t : mine) {
                    reloadedRemaining[i] = t.triggerTick() - g;
                    level().getBlockTicks().schedule(t);
                }
            }
        }

        void assertDone() {
            Throwable e = TickProbe.takeError();
            if (e != null) {
                throw new GameTestAssertException("probe failed: " + e);
            }
            if (!done) {
                throw new GameTestAssertException("recorded " + n + " of " + END + " ticks");
            }
        }

        void check() {
            LocalTime.LOGGER.info("Scheduled-tick save (field off at reload: {}): live before save {} {}, saved {}x{} "
                    + "{}x{}, reloaded {}x{} {}x{}, pig at save {}, at reload {}, at fire {} (tick {}), off ticks {} {} "
                    + "{}, off counts {} {} {}, field steps {}", fieldOff, liveBeforeSave[0], liveBeforeSave[1],
                    savedCount[0], savedDelay[0], savedCount[1], savedDelay[1], reloadedCount[0], reloadedRemaining[0],
                    reloadedCount[1], reloadedRemaining[1], pigAtSave, pigAtReload, pigAtFire, pigFireTick, offTick[0],
                    offTick[1], offTick[2], offCount[0], offCount[1], offCount[2], fieldSteps);
            int localBeforeSave = 4 * SAVE_AT; // 40
            int left = DELAY - localBeforeSave; // 60
            int controlLeft = DELAY - SAVE_AT; // 90
            int gap = RELOAD_AT - SAVE_AT;
            helper.assertValueEqual(pigAtSave, localBeforeSave, "local steps in the field before the save");
            helper.assertValueEqual(liveBeforeSave[0], (long) left, "S: trigger - gameTime in the live queue");
            helper.assertValueEqual(liveBeforeSave[1], (long) controlLeft, "C: trigger - gameTime in the live queue");
            helper.assertValueEqual(savedCount[0], 1, "S: entries in the saved block_ticks");
            helper.assertValueEqual(savedCount[1], 1, "C: entries in the saved block_ticks");
            helper.assertValueEqual(savedDelay[0], left, "S: saved delay t");
            helper.assertValueEqual(savedDelay[1], controlLeft, "C: saved delay t");
            helper.assertValueEqual(reloadedCount[0], 1, "S: entries after load and unpack");
            helper.assertValueEqual(reloadedCount[1], 1, "C: entries after load and unpack");
            helper.assertValueEqual(reloadedRemaining[0], (long) left, "S: trigger - gameTime after the reload");
            helper.assertValueEqual(reloadedRemaining[1], (long) controlLeft, "C: trigger - gameTime after reload");
            helper.assertValueEqual(pendingInGap, 0, "entries of S or C in the level while unloaded");
            int expectedS = fieldOff ? RELOAD_AT + left : RELOAD_AT + left / 4; // 72 or 27
            helper.assertValueEqual(pigAtFire - pigAtReload, left, "S: local steps from the reload to its firing");
            helper.assertValueEqual(pigFireTick, expectedS, "S: tick in which the pig first saw it fired");
            helper.assertValueEqual(offTick[0], expectedS, "S: first tick at whose end it is off");
            helper.assertValueEqual(offTick[1], DELAY + gap, "C: first tick at whose end it is off");
            helper.assertValueEqual(offTick[2], DELAY, "V: first tick at whose end it is off");
            for (int i = 0; i < 3; i++) {
                helper.assertValueEqual(offCount[i], 1, "lamp " + "SCV".charAt(i) + " turned off more than once");
                helper.assertValueEqual(pendingAfterFire[i], 0, "lamp " + "SCV".charAt(i) + " pending after firing");
            }
            for (int t = 1; t <= SAVE_AT; t++) {
                helper.assertValueEqual(fieldSteps.get(t - 1), 4, "field steps in tick " + t);
            }
            if (!fieldOff) {
                for (int t = RELOAD_AT + 1; t <= expectedS; t++) {
                    helper.assertValueEqual(fieldSteps.get(t - 1), 4, "field steps in tick " + t);
                }
            }
        }

        private boolean pending(BlockPos p) {
            return level().getBlockTicks().hasScheduledTick(p, Blocks.REDSTONE_LAMP);
        }

        @SuppressWarnings("unchecked")
        private ScheduledTick<Block> liveEntry(BlockPos p) {
            LevelChunkTicks<Block> container = (LevelChunkTicks<Block>) level().getChunkAt(p).getBlockTicks();
            List<ScheduledTick<Block>> found = container.getAll()
                    .filter(t -> t.pos().equals(p) && t.type() == Blocks.REDSTONE_LAMP).toList();
            return found.size() == 1 ? found.get(0) : null;
        }

        private boolean lit(BlockPos p) {
            BlockState st = level().getBlockState(p);
            return st.is(Blocks.REDSTONE_LAMP) && st.getValue(RedstoneLampBlock.LIT);
        }

        private static BlockState litLamp() {
            return Blocks.REDSTONE_LAMP.defaultBlockState().setValue(RedstoneLampBlock.LIT, true);
        }

        private void cleanupOwn() {
            done = true;
            for (BlockPos p : placed) {
                level().getBlockTicks().clearArea(new BoundingBox(p));
                level().setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
            placed.clear();
        }
    }
}
