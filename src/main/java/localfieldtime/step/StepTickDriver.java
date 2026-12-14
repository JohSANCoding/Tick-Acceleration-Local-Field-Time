package localfieldtime.step;

import localfieldtime.field.FieldIndex;
import localfieldtime.field.TickDriver;
import localfieldtime.step.player.PlayerStepper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;

/**
 * The {@link TickDriver} of the stepping code: what {@code FieldManager} starts at each level's snapshot, the level's
 * steppers ({@link LevelStepper}) and then the players' decisions ({@link PlayerStepper}), and the overload check of
 * the level's extra rounds ({@link OverloadGuard}). Created by {@link LevelStepper#tickDriver}.
 */
final class StepTickDriver implements TickDriver {
    @Override
    public boolean isActive(ServerLevel level) {
        return LevelStepper.isActive(level);
    }

    @Override
    public long checkOverload(ServerLevel level, long budgetNanos) {
        return LevelStepper.checkOverload(level, budgetNanos);
    }

    @Override
    public void beginLevel(ServerLevel level, FieldIndex index) {
        LevelStepper.beginTick(level, index);
    }

    @Override
    public void beginPlayers(ServerLevel level, FieldIndex index) {
        PlayerStepper.beginTick(level, index);
    }

    @Override
    public int overloadWindow() {
        return OverloadGuard.WINDOW;
    }

    @Override
    public String millisOneDecimal(long nanos) {
        return OverloadGuard.millisOneDecimal(nanos);
    }

    @Override
    public Component overloadMessage(String averageMs, String budgetMs) {
        return Component.translatableWithFallback(OverloadGuard.MESSAGE_KEY, OverloadGuard.MESSAGE_FALLBACK, averageMs,
                budgetMs);
    }

    @Override
    public Component overloadSlowedMessage(String averageMs, String budgetMs, String rate) {
        return Component.translatableWithFallback(OverloadGuard.SLOWED_MESSAGE_KEY,
                OverloadGuard.SLOWED_MESSAGE_FALLBACK, averageMs, budgetMs, rate);
    }
}
