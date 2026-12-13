package localtime.gametest;

import localtime.LocalTime;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Proves the GameTest harness runs (localtime namespace, gameTestServer run). Real fixtures arrive in later units.
 * Template: data/localtime/structure/empty.nbt (1x1x1 air).
 */
@GameTestHolder(LocalTime.MODID)
@PrefixGameTestTemplate(false)
public final class ScaffoldGameTests {
    private ScaffoldGameTests() {
    }

    @GameTest(template = "empty")
    public static void harnessRuns(GameTestHelper helper) {
        helper.succeed();
    }
}
