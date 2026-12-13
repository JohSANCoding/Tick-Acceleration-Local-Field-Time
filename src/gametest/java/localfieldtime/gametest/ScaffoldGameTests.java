package localfieldtime.gametest;

import localfieldtime.LocalFieldTime;
import localfieldtime.gametest.support.GameTest;
import localfieldtime.gametest.support.GameTestHolder;
import localfieldtime.gametest.support.PrefixGameTestTemplate;
import net.minecraft.gametest.framework.GameTestHelper;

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
