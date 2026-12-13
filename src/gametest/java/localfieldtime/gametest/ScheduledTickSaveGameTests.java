package localfieldtime.gametest;

import java.util.ArrayList;
import java.util.List;
import localfieldtime.LocalFieldTime;
import localfieldtime.config.ServerConfig;
import localfieldtime.field.Field;
import localfieldtime.field.FieldIndex;
import localfieldtime.gametest.support.GameTest;
import localfieldtime.gametest.support.GameTestHolder;
import localfieldtime.gametest.support.PrefixGameTestTemplate;
import localfieldtime.step.world.RandomTickStepper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.animal.pig.Pig;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.storage.SerializableChunkData;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.ticks.LevelChunkTicks;
import net.minecraft.world.ticks.SavedTick;
import net.minecraft.world.ticks.ScheduledTick;

/**
 * Covers a pending scheduled block tick in a field through a save and reload. Rig: lit lamps placed without updates,
 * S in a 4x field, C (saved control) and V (never saved) outside, each scheduled to go off in 100. At tick
 * {@link #SAVE_AT} the chunks of S and C go through the real chunk serialiser and their entries leave the queue; at
 * {@link #RELOAD_AT} they are loaded and unpacked as vanilla does. A real unload cannot happen inside a field, whose
 * owner's ticket keeps the chunk loaded. A pig in the field, stepping after each round's scheduled ticks, dates S.
 */
@GameTestHolder(LocalFieldTime.MODID)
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
     * At the save S has taken 40 local steps and has 60 left (saved delay 60, C's 90). After the reload S fires in its
     * 60th local step (tick 12 + 15 = 27), C in tick 102 (nothing runs while unloaded), V in tick 100.
     */
    @GameTest(template = "empty", batch = "localfieldtime_sched_save_fast", timeoutTicks = TIMEOUT)
    public static void pendingTickInAFieldSurvivesSaveUnloadAndReentry(GameTestHelper helper) {
        run(helper, false);
    }

    /** With the field off after the save, S fires 60 game ticks after the reload (tick 72), C in 102, V in 100. */
    @GameTest(template = "empty", batch = "localfieldtime_sched_save_off", timeoutTicks = TIMEOUT)
    public static void pendingTickSavedInAFieldFiresAtNormalSpeedWhenTheFieldIsOffAtReload(GameTestHelper helper) {
        run(helper, true);
    }

    private static void run(GameTestHelper helper, boolean fieldOff) {
        TestFixture fx = new TestFixture(helper);
        ServerPlayer owner = fx.player(true);
        fx.activate(owner, FAST);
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
            Field f = fx.onlyField();
            Vec3 c = new Vec3(f.x(), f.y(), f.z());
            pos[0] = BlockPos.containing(c.x - 4, c.y + HEIGHT, c.z);
            pos[1] = pos[0].offset(2 * ServerConfig.radius() + 12, 0, 0);
            pos[2] = pos[1].offset(0, 0, 3);
            fx.forceChunksAround(c, ServerConfig.radius() + 10); // S and the pig above it
            fx.forceChunksAround(Vec3.atCenterOf(pos[1]), 12); // C and V
        }

        /** Every forced chunk ticks; the three lamps and the pig lie well inside that area. */
        void assertTicking() {
            fx.assertFootprintTicking();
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
            pig = fx.stillPig(Vec3.atBottomCenterOf(pos[0].above(2)));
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
                fieldSteps.add(index.isEmpty() ? 0 : localfieldtime.step.world.RandomTickStepper.fieldSteps(level(),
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
                CompoundTag tag = SerializableChunkData.copyOf(level(), chunk).write();
                ListTag ticks = tag.getListOrEmpty("block_ticks");
                saved[i] = ticks;
                for (int j = 0; j < ticks.size(); j++) {
                    CompoundTag t = ticks.getCompoundOrEmpty(j);
                    if (t.getIntOr("x", 0) == pos[i].getX() && t.getIntOr("y", 0) == pos[i].getY()
                            && t.getIntOr("z", 0) == pos[i].getZ() && LAMP_ID.equals(t.getStringOr("i", ""))) {
                        savedCount[i]++;
                        savedDelay[i] = t.getIntOr("t", 0);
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
                // As SerializableChunkData.parse reads the list and ServerLevel.startTickingChunk unpacks it.
                List<SavedTick<Block>> read = SavedTick.codec(BuiltInRegistries.BLOCK.byNameCodec()).listOf()
                        .parse(NbtOps.INSTANCE, saved[i]).getOrThrow();
                LevelChunkTicks<Block> container =
                        new LevelChunkTicks<>(SavedTick.filterTickListForChunk(read, ChunkPos.containing(pos[i])));
                container.unpack(g);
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
            TickProbe.assertNoError(helper);
            if (!done) {
                throw fx.helper.assertionException(Component.literal("recorded " + n + " of " + END + " ticks"));
            }
        }

        void check() {
            LocalFieldTime.LOGGER.info("Scheduled-tick save (field off at reload: {}): live before {} {}, saved {}x{} "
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
