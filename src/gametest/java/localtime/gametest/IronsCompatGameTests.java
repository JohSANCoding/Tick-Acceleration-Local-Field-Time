package localtime.gametest;

import localtime.compat.irons.IronsBridge;
import localtime.compat.irons.MagicTicker;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Checks the Iron's Spells bridge against the real mod, in its own namespace
 * ({@code -PgameTestNamespaces=localtime_irons} with the jar in {@code -PpackMods}). Iron's cannot take mock players,
 * so none is created, and it is reached only by reflection. NeoForge resolves templates in the test's namespace, so
 * this one has its own copy of {@code empty.nbt}.
 */
@GameTestHolder(IronsCompatGameTests.NAMESPACE)
@PrefixGameTestTemplate(false)
public final class IronsCompatGameTests {
    static final String NAMESPACE = "localtime_irons";

    private IronsCompatGameTests() {
    }

    /**
     * Iron's magic manager implements {@link MagicTicker}, so the compat mixin applied; one {@code tick(level)} runs
     * the players hook and the tick-count hook once each. {@code PlayerRecasts} is loaded so its hook is applied too.
     */
    @GameTest(template = "empty", batch = "localtime_irons_compat")
    public static void bridgeHooksApplyToIronsSpells(GameTestHelper helper) {
        Object manager;
        try {
            ClassLoader loader = IronsCompatGameTests.class.getClassLoader();
            Class<?> mod = Class.forName("io.redspace.ironsspellbooks.IronsSpellbooks", true, loader);
            manager = mod.getField("MAGIC_MANAGER").get(null);
            Class.forName("io.redspace.ironsspellbooks.capabilities.magic.PlayerRecasts", true, loader);
        } catch (ReflectiveOperationException e) {
            helper.fail("Iron's Spells not reachable: " + e);
            return;
        }
        helper.assertTrue(manager != null, "IronsSpellbooks.MAGIC_MANAGER is null");
        helper.assertTrue(manager instanceof MagicTicker,
                "MagicManager does not implement MagicTicker: " + manager.getClass().getName());
        helper.assertTrue(IronsBridge.presentForTests(), "the bridge did not see Iron's Spells as loaded");
        int h1 = IronsBridge.h1CallsForTests();
        int h2 = IronsBridge.h2CallsForTests();
        ((MagicTicker) manager).localtime$tick(helper.getLevel());
        helper.assertValueEqual(IronsBridge.h1CallsForTests() - h1, 1, "H1 (Level.players) runs in one tick(level)");
        helper.assertValueEqual(IronsBridge.h2CallsForTests() - h2, 1, "H2 (getTickCount) runs in one tick(level)");
        helper.succeed();
    }
}
