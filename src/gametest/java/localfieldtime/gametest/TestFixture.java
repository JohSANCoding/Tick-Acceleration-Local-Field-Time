package localfieldtime.gametest;

import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import localfieldtime.LocalFieldTime;
import localfieldtime.config.ServerConfig;
import localfieldtime.field.ActivationResult;
import localfieldtime.field.Field;
import localfieldtime.field.FieldIndex;
import localfieldtime.field.FieldManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestListener;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.ServerTickRateManager;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.players.PlayerList;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.pig.Pig;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

/**
 * Shared set-up and guaranteed clean-up for GameTests. The constructor registers a listener before anything else is
 * created, so the idempotent {@link #cleanup()} runs on pass, failure and timeout: no test can leave a mock player on
 * the real ops list, a field on, an entity spawned, a chunk forced or the server frozen. {@code player(true)} puts the
 * mock player on the real operator list, so the production authority check runs unchanged.
 */
final class TestFixture {
    /** Ticks {@link #assertFootprintTicking} waits at full speed before it starts pausing; most waits end sooner. */
    private static final int NOT_READY_FREE_TICKS = 50;
    /** Real time the server thread pauses on each later tick the footprint is not ready. */
    private static final long NOT_READY_PAUSE_MS = 10;

    final GameTestHelper helper;
    final MinecraftServer server;
    final FieldManager manager;
    private final List<ServerPlayer> players = new ArrayList<>();
    private final List<Entity> entities = new ArrayList<>();
    private final List<ChunkPos> forcedChunks = new ArrayList<>();
    private final Set<ChunkPos> footprint = new LinkedHashSet<>();
    private int notReadyTicks;
    private final List<Runnable> cleanupActions = new ArrayList<>();
    /** Where the probes send the cancellation of each task registered during this test. */
    private final Consumer<Runnable> cancellations = this::onCleanup;
    private boolean restoreAllowAll;
    private boolean originalAllowAll;
    private boolean unfreeze;

    TestFixture(GameTestHelper helper) {
        this.helper = helper;
        this.server = helper.getLevel().getServer();
        helper.testInfo.addListener(new GameTestListener() {
            @Override
            public void testStructureLoaded(GameTestInfo testInfo) {
            }

            @Override
            public void testPassed(GameTestInfo test, GameTestRunner runner) {
                cleanup();
            }

            @Override
            public void testFailed(GameTestInfo test, GameTestRunner runner) {
                cleanup();
            }

            @Override
            public void testAddedForRerun(GameTestInfo oldTest, GameTestInfo newTest, GameTestRunner runner) {
            }
        });
        this.manager = FieldManager.get(server);
        if (manager == null) {
            helper.fail("no FieldManager for the running server");
        }
        // Errors left by an earlier test are not this test's.
        TickProbe.takeError();
        PlayerProbe.takeError();
        ConnectionDriver.takeError();
        // A sequence of its own, started before the test's: one event a tick, run first, through the last tick.
        // (GameTestHelper.onEachTick would schedule one callback per tick up to the timeout, all scanned every tick.)
        helper.startSequence().thenExecuteFor(helper.testInfo.getTimeoutTicks() + 1, this::failOnProbeError);
        // Probe tasks registered from now on are cancelled in clean-up, so one left by a timeout holds nothing.
        TickProbe.sendCancellationsTo(cancellations);
        PlayerProbe.sendCancellationsTo(cancellations);
        ConnectionDriver.sendCancellationsTo(cancellations);
    }

    /**
     * Fails the test as soon as a probe task has thrown. This check's sequence runs before the test's own, so a dead
     * sampler fails the test in the same tick, before any wait could retry, and never at the timeout.
     */
    private void failOnProbeError() {
        Throwable e = TickProbe.peekError();
        if (e == null) {
            e = PlayerProbe.peekError();
        }
        if (e == null) {
            e = ConnectionDriver.peekError();
        }
        if (e != null) {
            throw helper.assertionException(Component.literal("probe task failed: " + e));
        }
    }

    @SuppressWarnings("removal") // the only mock ServerPlayer factory in GameTestHelper
    ServerPlayer player(boolean operator) {
        return adopt(helper.makeMockServerPlayerInLevel(), operator);
    }

    /**
     * Takes over clean-up of a mock player the test created and placed itself, as for {@link #player(boolean)}, and
     * marks its client loaded, as a real client reports after joining; until then a player takes no damage at all.
     */
    <P extends ServerPlayer> P adopt(P player, boolean operator) {
        player.connection.markClientLoaded();
        players.add(player);
        if (operator) {
            server.getPlayerList().op(player.nameAndId());
        }
        return player;
    }

    /** Places a test-made player on an embedded connection, as the helper's mock factory does, and adopts it. */
    <P extends ServerPlayer> P join(P player, CommonListenerCookie cookie, boolean operator) {
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection, player, cookie);
        return adopt(player, operator);
    }

    /** The login cookie of a new mock player called {@code name} with a random UUID. */
    static CommonListenerCookie cookie(String name) {
        return CommonListenerCookie.createInitial(new GameProfile(UUID.randomUUID(), name), false);
    }

    /** Switches on {@code owner}'s field at {@code rate}; fails unless it is activated. */
    void activate(ServerPlayer owner, int rate) {
        helper.assertValueEqual(manager.activate(owner, rate), ActivationResult.ACTIVATED, "activation");
    }

    /** The test's one field in this tick's index; fails unless there is exactly one. */
    Field onlyField() {
        FieldIndex index = index();
        helper.assertValueEqual(index.size(), 1, "fields in the index");
        return index.fields().get(0);
    }

    /** The centre of the test's one field; also force-loads chunks out to the radius plus {@code margin} blocks. */
    Vec3 fieldCentre(int margin) {
        Field f = onlyField();
        Vec3 c = new Vec3(f.x(), f.y(), f.z());
        forceChunksAround(c, ServerConfig.radius() + margin);
        return c;
    }

    /** A still, silent, invulnerable, persistent pig without AI or gravity at {@code at}, added as {@link #add}. */
    Pig stillPig(Vec3 at) {
        Pig pig = EntityType.PIG.create(level(), EntitySpawnReason.COMMAND);
        helper.assertTrue(pig != null, "could not create a pig");
        pig.snapTo(at.x, at.y, at.z, 0.0F, 0.0F);
        pig.setNoAi(true);
        pig.setNoGravity(true);
        pig.setInvulnerable(true);
        pig.setPersistenceRequired();
        pig.setSilent(true);
        pig.setDeltaMovement(Vec3.ZERO);
        return add(pig);
    }

    /** Runs {@code action} at the start of {@link #cleanup()}, once, on every outcome. */
    void onCleanup(Runnable action) {
        cleanupActions.add(action);
    }

    /** Adds {@code entity} to the test level and discards it in {@link #cleanup()}. */
    <E extends Entity> E add(E entity) {
        entities.add(entity);
        if (!level().addFreshEntity(entity)) {
            helper.fail("could not add " + entity);
        }
        return entity;
    }

    /** Discards {@code entity} in {@link #cleanup()} without adding it to the level (for an entity kept out of it). */
    <E extends Entity> E track(E entity) {
        entities.add(entity);
        return entity;
    }

    /** Records {@link PlayerList#isAllowCommandsForAllPlayers()} now and restores it in {@link #cleanup()}. */
    void restoreAllowCommandsForAllPlayersWhenDone() {
        originalAllowAll = server.getPlayerList().isAllowCommandsForAllPlayers();
        restoreAllowAll = true;
    }

    /** Freezes the server's tick-rate manager ({@code /tick freeze}); {@link #cleanup()} unfreezes it. */
    void freeze() {
        unfreeze = true;
        server.tickRateManager().setFrozen(true);
    }

    void unfreezeNow() {
        ServerTickRateManager rates = server.tickRateManager();
        if (rates.isFrozen()) {
            rates.setFrozen(false);
        }
    }

    /**
     * Force-loads every chunk within {@code blocks} of {@code centre} horizontally, so entities placed there tick
     * wherever the test runs. {@link #cleanup()} releases the ones it forced.
     */
    void forceChunksAround(Vec3 centre, int blocks) {
        int minX = SectionPos.blockToSectionCoord(Mth.floor(centre.x - blocks));
        int maxX = SectionPos.blockToSectionCoord(Mth.floor(centre.x + blocks));
        int minZ = SectionPos.blockToSectionCoord(Mth.floor(centre.z - blocks));
        int maxZ = SectionPos.blockToSectionCoord(Mth.floor(centre.z + blocks));
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                footprint.add(new ChunkPos(x, z));
                if (level().setChunkForced(x, z, true)) {
                    forcedChunks.add(new ChunkPos(x, z));
                }
            }
        }
    }

    /**
     * Fails (so a wait retries) until every chunk of the fixture's footprint ticks block entities and entities. A rig
     * calls it before placing anything a sampler counts, so every entity goes straight into the tick list and every
     * later destination already ticks.
     */
    void assertFootprintTicking() {
        if (footprint.isEmpty()) {
            helper.fail("the test has forced no chunks, so it has no footprint to wait for");
        }
        ServerLevel level = level();
        for (ChunkPos c : footprint) {
            // Vanilla ticks a block entity only once its chunk's entities are loaded (LevelChunk.isTicking).
            if (!level.shouldTickBlocksAt(c.pack()) || !level.areEntitiesLoaded(c.pack())
                    || !level.isPositionEntityTicking(c.getWorldPosition())) {
                if (++notReadyTicks > NOT_READY_FREE_TICKS) {
                    pauseForLoading();
                }
                helper.fail("waiting for chunk " + c + " of the test's footprint to tick");
            }
        }
    }

    /**
     * Gives the asynchronous chunk and entity loading some real time once a wait has become long: the GameTest server
     * runs ticks back to back, so a wait bounded in ticks alone can end before a loaded machine loads.
     */
    private static void pauseForLoading() {
        try {
            Thread.sleep(NOT_READY_PAUSE_MS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** A rig's first wait: {@link #assertFootprintTicking}, and every entity stands in an entity-ticking position. */
    void assertReady(Entity... entities) {
        assertFootprintTicking();
        assertEntityTicking(entities);
    }

    /** Fails (so a sequence wait retries) until every entity exists and stands in an entity-ticking position. */
    void assertEntityTicking(Entity... entities) {
        for (Entity e : entities) {
            helper.assertTrue(e != null && level().isPositionEntityTicking(e.blockPosition()),
                    "waiting for test entities to be entity-ticking");
        }
    }

    /** Fails (so a sequence wait retries) until every position is entity-ticking. */
    void assertPositionsTicking(Vec3... positions) {
        for (Vec3 p : positions) {
            helper.assertTrue(level().isPositionEntityTicking(BlockPos.containing(p)),
                    "waiting for test positions to be entity-ticking");
        }
    }

    /** Fails (so a sequence wait retries) until every position exists and ticks block entities. */
    void assertBlockTicking(BlockPos... positions) {
        for (BlockPos p : positions) {
            helper.assertTrue(p != null && level().shouldTickBlocksAt(p), "waiting for block-ticking positions");
        }
    }

    /** Fails (so a sequence wait retries) until every position ticks block entities and entities. */
    void assertChunksTicking(BlockPos... positions) {
        for (BlockPos p : positions) {
            helper.assertTrue(level().shouldTickBlocksAt(p) && level().isPositionEntityTicking(p),
                    "waiting for ticking chunks at " + p);
        }
    }

    ServerLevel level() {
        return helper.getLevel();
    }

    FieldIndex index() {
        return FieldManager.indexFor(helper.getLevel());
    }

    /**
     * Wraps a test step so a failure cleans up first. Other exceptions are rethrown as
     * {@link GameTestAssertException}, the only type a sequence catches; anything else would crash the test server.
     */
    Runnable step(Runnable body) {
        return () -> {
            try {
                body.run();
            } catch (GameTestAssertException e) {
                cleanup();
                throw e;
            } catch (RuntimeException e) {
                cleanup();
                LocalFieldTime.LOGGER.error("Unexpected exception in a GameTest step", e);
                throw helper.assertionException(Component.literal("unexpected exception: " + e));
            } catch (Error e) {
                cleanup();
                throw e;
            }
        };
    }

    void cleanup() {
        if (!cleanupActions.isEmpty()) {
            List<Runnable> actions = new ArrayList<>(cleanupActions);
            cleanupActions.clear();
            for (Runnable action : actions) {
                try {
                    action.run();
                } catch (RuntimeException e) {
                    LocalFieldTime.LOGGER.error("GameTest clean-up action failed", e);
                }
            }
        }
        TickProbe.stopSendingCancellationsTo(cancellations);
        PlayerProbe.stopSendingCancellationsTo(cancellations);
        ConnectionDriver.stopSendingCancellationsTo(cancellations);
        if (unfreeze) {
            unfreezeNow();
            unfreeze = false;
        }
        PlayerList list = server.getPlayerList();
        if (restoreAllowAll) {
            list.setAllowCommandsForAllPlayers(originalAllowAll);
            restoreAllowAll = false;
        }
        for (ServerPlayer p : players) {
            if (manager != null) {
                manager.deactivate(p);
            }
            p.stopRiding();
            list.deop(p.nameAndId());
            if (list.getPlayer(p.getUUID()) == p) {
                list.remove(p);
            }
        }
        players.clear();
        for (Entity e : entities) {
            if (!e.isRemoved()) {
                e.discard();
            }
        }
        entities.clear();
        for (ChunkPos c : forcedChunks) {
            level().setChunkForced(c.x(), c.z(), false);
        }
        forcedChunks.clear();
        footprint.clear();
    }
}
