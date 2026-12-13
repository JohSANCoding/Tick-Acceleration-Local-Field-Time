package localtime.mixin.compat.irons;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import java.util.List;
import localtime.compat.irons.IronsBridge;
import localtime.compat.irons.MagicTicker;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Unit W7a, rule I2: hooks H1 and H2 in Iron's Spells' {@code MagicManager.tick(Level)}, which advances every player's
 * magic once per level tick. Applied only when Iron's Spells is loaded ({@code @Pseudo}, optional config). javap of
 * irons_spellbooks 3.16.3: the method has exactly one {@code Level.players()} and one
 * {@code MinecraftServer.getTickCount()}. The logic is in {@link IronsBridge}.
 */
@Pseudo
@Mixin(targets = "io.redspace.ironsspellbooks.capabilities.magic.MagicManager", remap = false)
public abstract class MagicManagerMixin implements MagicTicker {
    private static final String TICK = "tick(Lnet/minecraft/world/level/Level;)V";

    @Shadow(remap = false)
    public abstract void tick(Level level);

    @Override
    public void localtime$tick(Level level) {
        tick(level);
    }

    /** H1: the players this pass advances. */
    @ModifyExpressionValue(
            method = TICK,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;players()Ljava/util/List;",
                    remap = false),
            require = 0,
            expect = 1,
            allow = 1,
            remap = false)
    private List<?> localtime$playersForPass(List<?> original, @Local(argsOnly = true) Level level) {
        return IronsBridge.playersForPass(level, original, this);
    }

    /** H2: the clock of the mana pulse ({@code getTickCount() % 10 == 0}). */
    @ModifyExpressionValue(
            method = TICK,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/MinecraftServer;getTickCount()I",
                    remap = false),
            require = 0,
            expect = 1,
            allow = 1,
            remap = false)
    private int localtime$pulseClock(int original) {
        return IronsBridge.pulseClock(original);
    }
}
