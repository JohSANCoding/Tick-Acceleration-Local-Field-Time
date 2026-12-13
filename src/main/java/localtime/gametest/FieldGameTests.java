package localtime.gametest;

import java.util.ArrayList;
import java.util.List;
import localtime.LocalTime;
import localtime.config.ServerConfig;
import localtime.field.ActivationResult;
import localtime.field.FieldIndex;
import localtime.field.FieldManager;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestListener;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * GameTests for {@link FieldManager}: activation, the per-tick snapshot, the per-dimension limit and field lifetime.
 *
 * <p>Mock players are not operators. Tests that need an authorised player add the mock player to the server's real
 * operator list ({@link PlayerList#op}) and remove it again afterwards, so the production authority check runs
 * unchanged. On the GameTest server this writes {@code ops.json} in the run directory.
 *
 * <p>Every test has its own batch so that no two tests share the overworld at the same time: fields are
 * per-dimension, and a concurrent test's field would otherwise count against the limit or cover a probed position.
 */
@GameTestHolder(LocalTime.MODID)
@PrefixGameTestTemplate(false)
public final class FieldGameTests {
    private static final int FAST = 16; // 4x, a default preset
    private static final int NORMAL = 4;

    private FieldGameTests() {
    }

    @GameTest(template = "empty", batch = "localtime_usable_rates")
    public static void usableRatesComeFromTheLoadedConfig(GameTestHelper helper) {
        // The GameTest run uses the generated default config: presets [0.25, 0.5, 2.0, 4.0, 8.0], maxRate 8.0.
        helper.assertValueEqual(ServerConfig.usableRates(), List.of(1, 2, 8, 16, 32), "usable rates");
        helper.assertTrue(ServerConfig.isAllowed(FAST), "4x should be allowed");
        helper.assertFalse(ServerConfig.isAllowed(NORMAL), "1x is never allowed");
        helper.assertFalse(ServerConfig.isAllowed(12), "3x is not a preset");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "localtime_field_covers")
    public static void activeFieldCoversInsideAndNotOutside(GameTestHelper helper) {
        Fixture fx = new Fixture(helper);
        ServerPlayer owner = fx.player(true);
        helper.assertValueEqual(fx.manager.activate(owner, FAST), ActivationResult.ACTIVATED, "activation");
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> {
                    FieldIndex index = fx.index();
                    Vec3 c = owner.position();
                    int r = ServerConfig.radius();
                    helper.assertValueEqual(index.size(), 1, "fields in index");
                    helper.assertValueEqual(index.rateAt(c.x, c.y, c.z), FAST, "rate at the owner");
                    helper.assertValueEqual(index.rateAt(c.x + r - 0.5, c.y, c.z), FAST, "rate just inside");
                    helper.assertValueEqual(index.rateAt(c.x, c.y - r + 0.5, c.z), FAST, "rate just inside below");
                    helper.assertValueEqual(index.rateAt(c.x + r + 0.5, c.y, c.z), NORMAL, "rate just outside");
                    helper.assertValueEqual(index.rateAt(c.x, c.y + r + 0.5, c.z), NORMAL, "rate just outside above");
                    helper.assertValueEqual(index.rateAtBlock(owner.getBlockX(), owner.getBlockY(), owner.getBlockZ()),
                            FAST, "rate at the owner's block");
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "localtime_field_deactivate")
    public static void deactivationRestoresNormal(GameTestHelper helper) {
        Fixture fx = new Fixture(helper);
        ServerPlayer owner = fx.player(true);
        helper.assertValueEqual(fx.manager.activate(owner, FAST), ActivationResult.ACTIVATED, "activation");
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> {
                    Vec3 c = owner.position();
                    helper.assertValueEqual(fx.index().rateAt(c.x, c.y, c.z), FAST, "rate while active");
                    helper.assertTrue(fx.manager.deactivate(owner), "deactivate should report a field was on");
                    helper.assertFalse(fx.manager.deactivate(owner), "second deactivate is a no-op");
                }))
                .thenIdle(2)
                .thenExecute(fx.step(() -> {
                    Vec3 c = owner.position();
                    helper.assertTrue(fx.index().isEmpty(), "index should be empty after deactivation");
                    helper.assertValueEqual(fx.index().rateAt(c.x, c.y, c.z), NORMAL, "rate after deactivation");
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "localtime_field_limit")
    public static void perDimensionLimitRejectsTheExcessActivation(GameTestHelper helper) {
        Fixture fx = new Fixture(helper);
        int limit = ServerConfig.maxFieldsPerDimension();
        helper.assertTrue(limit >= 1 && limit <= 16, "test expects a small maxFieldsPerDimension, got " + limit);
        List<ServerPlayer> owners = new ArrayList<>();
        for (int i = 0; i < limit + 1; i++) {
            owners.add(fx.player(true));
        }
        fx.step(() -> {
            for (int i = 0; i < limit; i++) {
                helper.assertValueEqual(fx.manager.activate(owners.get(i), FAST), ActivationResult.ACTIVATED,
                        "activation " + i);
            }
            ServerPlayer excess = owners.get(limit);
            helper.assertValueEqual(fx.manager.activate(excess, FAST), ActivationResult.REJECTED_DIMENSION_FULL,
                    "activation beyond the limit");
            helper.assertValueEqual(fx.manager.activate(owners.get(0), 1), ActivationResult.RATE_CHANGED,
                    "rate change at the limit");
            helper.assertValueEqual(fx.manager.activate(owners.get(0), 1), ActivationResult.UNCHANGED,
                    "same rate again");
        }).run();
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> {
                    helper.assertValueEqual(fx.index().size(), limit, "fields in index");
                    // owners.get(0) holds a field for every limit >= 1; the excess player holds none.
                    helper.assertTrue(fx.manager.deactivate(owners.get(0)),
                            "deactivating a player who holds a field should report it was on");
                    helper.assertValueEqual(fx.manager.activate(owners.get(limit), FAST), ActivationResult.ACTIVATED,
                            "activation after a slot was freed");
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "localtime_field_authority")
    public static void nonOperatorAndUnusableRateAreRejected(GameTestHelper helper) {
        Fixture fx = new Fixture(helper);
        ServerPlayer stranger = fx.player(false);
        ServerPlayer operator = fx.player(true);
        fx.step(() -> {
            helper.assertTrue(ServerConfig.REQUIRE_OPERATOR.get(), "test expects requireOperator = true");
            helper.assertValueEqual(fx.manager.activate(stranger, FAST), ActivationResult.REJECTED_NOT_AUTHORISED,
                    "non-operator activation");
            helper.assertFalse(fx.manager.deactivate(stranger), "deactivating with no field is a harmless no-op");
            helper.assertValueEqual(fx.manager.activate(operator, NORMAL), ActivationResult.REJECTED_RATE_NOT_USABLE,
                    "1x activation");
            helper.assertValueEqual(fx.manager.activate(operator, 12), ActivationResult.REJECTED_RATE_NOT_USABLE,
                    "3x (not a preset) activation");
            helper.assertValueEqual(fx.manager.activate(operator, 64), ActivationResult.REJECTED_RATE_NOT_USABLE,
                    "16x (above maxRate) activation");
            helper.assertTrue(fx.manager.activeField(stranger.getUUID()) == null, "stranger has no field");
            helper.assertTrue(fx.manager.activeField(operator.getUUID()) == null, "operator has no field");
        }).run();
        fx.cleanup();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "localtime_field_revoked")
    public static void revokedAuthorityDropsTheFieldAtTheNextSnapshot(GameTestHelper helper) {
        Fixture fx = new Fixture(helper);
        ServerPlayer owner = fx.player(true);
        helper.assertValueEqual(fx.manager.activate(owner, FAST), ActivationResult.ACTIVATED, "activation");
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> {
                    Vec3 c = owner.position();
                    helper.assertValueEqual(fx.index().rateAt(c.x, c.y, c.z), FAST, "rate while authorised");
                    fx.server.getPlayerList().deop(owner.getGameProfile());
                }))
                .thenIdle(2)
                .thenExecute(fx.step(() -> {
                    Vec3 c = owner.position();
                    helper.assertTrue(fx.manager.activeField(owner.getUUID()) == null, "field should be dropped");
                    helper.assertValueEqual(fx.index().rateAt(c.x, c.y, c.z), NORMAL, "rate after revocation");
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    /**
     * "Operator" is vanilla's {@link PlayerList#isOp}: on a world opened to LAN with cheats enabled,
     * {@code IntegratedServer.publishServer} calls {@link PlayerList#setAllowCommandsForAllPlayers}, and every player
     * then counts. This pins that LocalTime follows it, in both directions.
     */
    @GameTest(template = "empty", batch = "localtime_field_lan_cheats")
    public static void allowCommandsForAllPlayersMakesEveryPlayerAnOperator(GameTestHelper helper) {
        Fixture fx = new Fixture(helper);
        PlayerList list = fx.server.getPlayerList();
        fx.restoreAllowCommandsForAllPlayersWhenDone(); // runs on pass, failure and timeout
        ServerPlayer player = fx.player(false);
        fx.step(() -> {
            helper.assertTrue(ServerConfig.REQUIRE_OPERATOR.get(), "test expects requireOperator = true");
            helper.assertFalse(list.isAllowCommandsForAllPlayers(), "test expects the flag to start false");
            helper.assertTrue(list.getOps().get(player.getGameProfile()) == null, "mock player is not in the ops list");
            helper.assertValueEqual(fx.manager.activate(player, FAST), ActivationResult.REJECTED_NOT_AUTHORISED,
                    "activation without operator rights");
            list.setAllowCommandsForAllPlayers(true);
            helper.assertTrue(list.getOps().get(player.getGameProfile()) == null, "still not in the ops list");
            helper.assertValueEqual(fx.manager.activate(player, FAST), ActivationResult.ACTIVATED,
                    "activation with commands allowed for all players");
        }).run();
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> {
                    Vec3 c = player.position();
                    helper.assertValueEqual(fx.index().rateAt(c.x, c.y, c.z), FAST, "rate while allowed");
                    list.setAllowCommandsForAllPlayers(false);
                }))
                .thenIdle(2)
                .thenExecute(fx.step(() -> {
                    Vec3 c = player.position();
                    helper.assertTrue(fx.manager.activeField(player.getUUID()) == null, "field should be dropped");
                    helper.assertValueEqual(fx.index().rateAt(c.x, c.y, c.z), NORMAL, "rate after the flag is cleared");
                }))
                .thenExecute(fx::cleanup)
                .thenExecute(() -> helper.assertTrue(list.getOps().get(player.getGameProfile()) == null,
                        "no mock player is left in the ops list"))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "localtime_field_disconnect")
    public static void disconnectClearsTheField(GameTestHelper helper) {
        Fixture fx = new Fixture(helper);
        ServerPlayer owner = fx.player(true);
        helper.assertValueEqual(fx.manager.activate(owner, FAST), ActivationResult.ACTIVATED, "activation");
        Vec3[] where = new Vec3[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> {
                    where[0] = owner.position();
                    helper.assertValueEqual(fx.index().rateAt(where[0].x, where[0].y, where[0].z), FAST, "rate before");
                    fx.server.getPlayerList().remove(owner); // the disconnect path: fires PlayerLoggedOutEvent
                    helper.assertTrue(fx.manager.activeField(owner.getUUID()) == null,
                            "field should be cleared on disconnect");
                }))
                .thenIdle(2)
                .thenExecute(fx.step(() -> helper.assertValueEqual(
                        fx.index().rateAt(where[0].x, where[0].y, where[0].z), NORMAL, "rate after disconnect")))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "localtime_field_death")
    public static void deathClearsTheField(GameTestHelper helper) {
        Fixture fx = new Fixture(helper);
        ServerPlayer owner = fx.player(true);
        helper.assertValueEqual(fx.manager.activate(owner, FAST), ActivationResult.ACTIVATED, "activation");
        Vec3[] where = new Vec3[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> {
                    where[0] = owner.position();
                    helper.assertValueEqual(fx.index().rateAt(where[0].x, where[0].y, where[0].z), FAST, "rate before");
                    owner.kill();
                    helper.assertFalse(owner.isAlive(), "owner should be dead");
                    helper.assertTrue(fx.manager.activeField(owner.getUUID()) == null,
                            "field should be cleared on death");
                }))
                .thenIdle(2)
                .thenExecute(fx.step(() -> helper.assertValueEqual(
                        fx.index().rateAt(where[0].x, where[0].y, where[0].z), NORMAL, "rate after death")))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "localtime_field_follows")
    public static void centreFollowsTheOwner(GameTestHelper helper) {
        Fixture fx = new Fixture(helper);
        ServerPlayer owner = fx.player(true);
        helper.assertValueEqual(fx.manager.activate(owner, FAST), ActivationResult.ACTIVATED, "activation");
        Vec3[] start = new Vec3[1];
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(fx.step(() -> {
                    start[0] = owner.position();
                    helper.assertValueEqual(fx.index().rateAt(start[0].x, start[0].y, start[0].z), FAST, "rate at start");
                    owner.moveTo(start[0].x + 40.0, start[0].y, start[0].z);
                }))
                .thenIdle(2)
                .thenExecute(fx.step(() -> {
                    FieldIndex index = fx.index();
                    helper.assertValueEqual(index.rateAt(start[0].x, start[0].y, start[0].z), NORMAL,
                            "rate at the old centre");
                    helper.assertValueEqual(index.rateAt(start[0].x + 40.0, start[0].y, start[0].z), FAST,
                            "rate at the new centre");
                }))
                .thenExecute(fx::cleanup)
                .thenSucceed();
    }

    /** Creates mock players and guarantees they are de-opped and removed even when an assertion fails. */
    private static final class Fixture {
        final GameTestHelper helper;
        final MinecraftServer server;
        final FieldManager manager;
        private final List<ServerPlayer> players = new ArrayList<>();
        private boolean restoreAllowAll;
        private boolean originalAllowAll;

        Fixture(GameTestHelper helper) {
            this.helper = helper;
            this.server = helper.getLevel().getServer();
            this.manager = FieldManager.get(server);
            if (manager == null) {
                helper.fail("no FieldManager for the running server");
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
         * Records {@link PlayerList#isAllowCommandsForAllPlayers()} now and restores it in {@link #cleanup()}. Also
         * registers a {@link GameTestListener} on the test so that {@link #cleanup()} runs when the test finishes in
         * any way, including an assertion failure outside {@link #step} and a timeout.
         */
        void restoreAllowCommandsForAllPlayersWhenDone() {
            originalAllowAll = server.getPlayerList().isAllowCommandsForAllPlayers();
            restoreAllowAll = true;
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
        }

        FieldIndex index() {
            return FieldManager.indexFor(helper.getLevel());
        }

        Runnable step(Runnable body) {
            return () -> {
                try {
                    body.run();
                } catch (RuntimeException | Error e) {
                    cleanup();
                    throw e;
                }
            };
        }

        void cleanup() {
            PlayerList list = server.getPlayerList();
            if (restoreAllowAll) {
                list.setAllowCommandsForAllPlayers(originalAllowAll);
            }
            for (ServerPlayer p : players) {
                manager.deactivate(p);
                list.deop(p.getGameProfile());
                if (list.getPlayer(p.getUUID()) == p) {
                    list.remove(p);
                }
            }
            players.clear();
        }
    }
}
