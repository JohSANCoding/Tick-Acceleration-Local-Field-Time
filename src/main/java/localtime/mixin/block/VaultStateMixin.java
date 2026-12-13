package localtime.mixin.block;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import localtime.step.BlockOwnTime;
import net.minecraft.world.level.block.entity.vault.VaultState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Unit W4e, rule T3, in {@code VaultState}: all three {@code getGameTime()} reads (javap, all
 * {@code ServerLevel.getGameTime}) return the vault's own time ({@link BlockOwnTime}) from the context of the vault's
 * ticker ({@code VaultBlockMixin}), the only caller of {@code tickAndGetNext}: in {@code tickAndGetNext} the pause after
 * unlocking (offset 83) and after each ejection (offset 193), and in {@code updateStateForConnectedPlayers} the
 * 20-tick pause between player checks (offset 13). These methods have the level and the position but not the block
 * entity; the context was taken from that same block entity on entry, so no lookup is made per read (T7). Every
 * injector is {@code require = 1} with {@code allow} equal to the reads in its method.
 */
@Mixin(VaultState.class)
public abstract class VaultStateMixin {
    @Unique
    private static final String GAME_TIME = "Lnet/minecraft/server/level/ServerLevel;getGameTime()J";

    @ModifyExpressionValue(
            method = "tickAndGetNext(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/world/level/block/entity/vault/VaultConfig;"
                    + "Lnet/minecraft/world/level/block/entity/vault/VaultServerData;"
                    + "Lnet/minecraft/world/level/block/entity/vault/VaultSharedData;)"
                    + "Lnet/minecraft/world/level/block/entity/vault/VaultState;",
            at = @At(value = "INVOKE", target = GAME_TIME),
            require = 2,
            allow = 2)
    private long localtime$pauseInOwnTime(long gameTime) {
        return BlockOwnTime.contextual(gameTime);
    }

    @ModifyExpressionValue(
            method = "updateStateForConnectedPlayers(Lnet/minecraft/server/level/ServerLevel;"
                    + "Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/entity/vault/VaultConfig;"
                    + "Lnet/minecraft/world/level/block/entity/vault/VaultServerData;"
                    + "Lnet/minecraft/world/level/block/entity/vault/VaultSharedData;D)"
                    + "Lnet/minecraft/world/level/block/entity/vault/VaultState;",
            at = @At(value = "INVOKE", target = GAME_TIME),
            require = 1,
            allow = 1)
    private static long localtime$checkInOwnTime(long gameTime) {
        return BlockOwnTime.contextual(gameTime);
    }
}
