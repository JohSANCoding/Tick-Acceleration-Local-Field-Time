package localfieldtime.mixin.block;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import localfieldtime.time.BlockOwnTime;
import net.minecraft.world.level.block.entity.vault.VaultState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Hooks the three {@code ServerLevel.getGameTime()} reads in {@code VaultState} (two in {@code tickAndGetNext}, one in
 * {@code updateStateForConnectedPlayers}) to return the vault's own time ({@link BlockOwnTime}). These methods lack the
 * block entity, so they use the context of the vault's ticker ({@link VaultBlockMixin}), their only caller.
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
    private long localfieldtime$pauseInOwnTime(long gameTime) {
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
    private static long localfieldtime$checkInOwnTime(long gameTime) {
        return BlockOwnTime.contextual(gameTime);
    }
}
