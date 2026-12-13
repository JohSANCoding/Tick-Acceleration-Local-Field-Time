package localtime.gametest;

import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import localtime.LocalTime;
import localtime.config.ServerConfig;
import localtime.field.ActivationResult;
import localtime.field.Field;
import localtime.field.FieldIndex;
import localtime.field.FieldManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestListener;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.ServerTickRateManager;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.players.PlayerList;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

/**
 * Shared set-up and guaranteed clean-up for LocalTime GameTests.
 *
 * <p>The constructor registers a {@link GameTestListener} on the test <em>before</em> anything else is created, so
 * {@link #cleanup()} runs when the test passes, fails (including an assertion outside {@link #step}) or times out. A
 * failed test therefore cannot leave a mock player in the server's real ops list, a field active, a spawned entity in
 * the world, a chunk force-loaded or the server frozen. {@link #cleanup()} is idempotent.
 *
 * <p>Mock players are not operators. {@link #player(boolean) player(true)} adds the mock player to the server's real
 * operator list ({@link PlayerList#op}), so the production authority check runs unchanged.
 */
final class TestFixture {
    final GameTestHelper helper;
    final MinecraftServer server;
    final FieldManager manager;
    private final List<ServerPlayer> players = new ArrayList<>();
    private final List<Entity> entities = new ArrayList<>();
    private final List<ChunkPos> forcedChunks = new ArrayList<>();
    private final Set<ChunkPos> footprint = new LinkedHashSet<>();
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
        // Every probe task registered from now on is cancelled in clean-up, so one left running by a timeout does not
        // hold this test's players and entities for the rest of the run.
        TickProbe.sendCancellationsTo(cancellations);
        PlayerProbe.sendCancellationsTo(cancellations);
        ConnectionDriver.sendCancellationsTo(cancellations);
    }

    /**
     * Fails the test with the cause as soon as a probe task has thrown. Probe tasks run inside the server tick, and
     * this check's sequence runs before the test's own, so it sees the error before any wait could take it and retry.
     * A sampler that died therefore fails the test in the same tick, not at the timeout, and never lets a test pass
     * on the numbers of another sampler.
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
            throw new GameTestAssertException("probe task failed: " + e);
        }
    }

    @SuppressWarnings("removal") // the only mock ServerPlayer factory in 1.21.1's GameTestHelper
    ServerPlayer player(boolean operator) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        players.add(player);
        if (operator) {
            server.getPlayerList().op(player.getGameProfile());
        }
        return player;
    }

    /**
     * Takes over clean-up of a mock player the test created itself (already placed through the real
     * {@link PlayerList}), exactly as for {@link #player(boolean)}; {@code operator} adds it to the real ops list.
     */
    <P extends ServerPlayer> P adopt(P player, boolean operator) {
        players.add(player);
        if (operator) {
            server.getPlayerList().op(player.getGameProfile());
        }
        return player;
    }

    /**
     * Places {@code player} (made by the test from {@code cookie}) in the real {@link PlayerList} on an embedded
     * connection, as {@code GameTestHelper.makeMockServerPlayerInLevel} does, and takes over its clean-up as
     * {@link #adopt} does.
     */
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

    /**
     * The centre of the test's one field in this tick's index. Also force-loads the chunks around it, out to the
     * radius plus {@code margin} blocks.
     */
    Vec3 fieldCentre(int margin) {
        Field f = onlyField();
        Vec3 c = new Vec3(f.x(), f.y(), f.z());
        forceChunksAround(c, ServerConfig.radius() + margin);
        return c;
    }

    /** A still, silent, invulnerable, persistent pig without AI or gravity at {@code at}, added as {@link #add}. */
    Pig stillPig(Vec3 at) {
        Pig pig = EntityType.PIG.create(level());
        helper.assertTrue(pig != null, "could not create a pig");
        pig.moveTo(at.x, at.y, at.z, 0.0F, 0.0F);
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

    /**
     * Records {@link PlayerList#isAllowCommandsForAllPlayers()} now and restores it in {@link #cleanup()}. Only the LAN
     * test needs this.
     */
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
     * Force-loads every chunk within {@code blocks} of {@code centre} (horizontally) that is not already forced, so test
     * entities placed there are entity-ticking wherever the test happens to run. {@link #cleanup()} releases them.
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
     * Fails (so a sequence wait retries) until every chunk this fixture was asked to force (its footprint, including
     * chunks another test had already forced) ticks block entities and entities. A rig calls it in its first wait,
     * before it places anything a sampler will count, so every entity it adds goes straight into the tick list and
     * every destination it later moves something to already ticks.
     */
    void assertFootprintTicking() {
        if (footprint.isEmpty()) {
            helper.fail("the test has forced no chunks, so it has no footprint to wait for");
        }
        ServerLevel level = level();
        for (ChunkPos c : footprint) {
            if (!level.shouldTickBlocksAt(c.toLong()) || !level.isPositionEntityTicking(c.getWorldPosition())) {
                helper.fail("waiting for chunk " + c + " of the test's footprint to tick");
            }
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
     * Wraps a test step so that any failure inside it cleans up before propagating. An unexpected exception (not a
     * {@link GameTestAssertException}) is logged and rethrown as one, because {@code GameTestSequence} only catches
     * that type: anything else would escape the GameTest ticker and crash the whole test server.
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
                LocalTime.LOGGER.error("Unexpected exception in a LocalTime GameTest step", e);
                throw new GameTestAssertException("unexpected exception: " + e);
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
                    LocalTime.LOGGER.error("LocalTime GameTest clean-up action failed", e);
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
            list.deop(p.getGameProfile());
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
            level().setChunkForced(c.x, c.z, false);
        }
        forcedChunks.clear();
        footprint.clear();
    }
}
