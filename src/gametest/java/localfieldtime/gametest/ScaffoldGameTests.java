package localfieldtime.gametest;

import localfieldtime.LocalFieldTime;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Proves the GameTest harness runs in the localfieldtime namespace with the 1x1x1 {@code empty} template. */
@GameTestHolder(LocalFieldTime.MODID)
@PrefixGameTestTemplate(false)
public final class ScaffoldGameTests {
    private ScaffoldGameTests() {
    }

    @GameTest(template = "empty")
    public static void harnessRuns(GameTestHelper helper) {
        helper.succeed();
    }
}
