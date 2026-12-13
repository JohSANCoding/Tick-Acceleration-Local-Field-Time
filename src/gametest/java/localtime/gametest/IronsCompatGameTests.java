package localtime.gametest;

import localtime.compat.irons.IronsBridge;
import localtime.compat.irons.MagicTicker;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Unit W7a: compatibility check next to the real Iron's Spells 'n Spellbooks, in its own GameTest namespace
 * ({@code -PgameTestNamespaces=localtime_irons} with the mod jar in {@code -PpackMods}). Iron's Spells cannot take
 * GameTest mock players, so this class creates none. Everything of Iron's is reached by reflection: the build has no
 * dependency on it.
 *
 * <p>Template: NeoForge both filters tests by and resolves templates in the test's template namespace, so this
 * namespace has its own copy of the 1x1x1 air template, {@code data/localtime_irons/structure/empty.nbt}.
 */
@GameTestHolder(IronsCompatGameTests.NAMESPACE)
@PrefixGameTestTemplate(false)
public final class IronsCompatGameTests {
    static final String NAMESPACE = "localtime_irons";

    private IronsCompatGameTests() {
    }

    /**
     * {@code IronsSpellbooks.MAGIC_MANAGER} implements {@link MagicTicker} (the compat mixin applied, with its shadow of
     * {@code tick(Level)}); one {@code tick(level)} through that interface runs hooks H1 and H2 once each.
     * {@code PlayerRecasts} is loaded so that H3 is applied (checked with javap and the injection count of the run).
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
