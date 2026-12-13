package localtime.mixin.block;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import localtime.step.BlockOwnTime;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.VaultBlock;
import net.minecraft.world.level.block.entity.vault.VaultBlockEntity;
import net.minecraft.world.level.block.entity.vault.VaultConfig;
import net.minecraft.world.level.block.entity.vault.VaultServerData;
import net.minecraft.world.level.block.entity.vault.VaultSharedData;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Unit W4e, rule T3: the vault's server ticker is an entry point. Its lambda in {@code VaultBlock.getTicker}
 * ({@code lambda$getTicker$0(ServerLevel, Level, BlockPos, BlockState, VaultBlockEntity)}, NeoForge 21.1.250, javap)
 * makes the one call of {@code VaultBlockEntity.Server.tick} (offset 18); that call runs inside the vault's own-time
 * context ({@link BlockOwnTime#enter}, restored in a {@code finally}), taken from the block entity the lambda is given, so
 * the ticker costs no block-entity lookup. {@code require = 1, allow = 1}.
 */
@Mixin(VaultBlock.class)
public abstract class VaultBlockMixin {
    @WrapOperation(
            method = "lambda$getTicker$0",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/level/block/entity/vault/VaultBlockEntity$Server;tick("
                            + "Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;"
                            + "Lnet/minecraft/world/level/block/state/BlockState;"
                            + "Lnet/minecraft/world/level/block/entity/vault/VaultConfig;"
                            + "Lnet/minecraft/world/level/block/entity/vault/VaultServerData;"
                            + "Lnet/minecraft/world/level/block/entity/vault/VaultSharedData;)V"),
            require = 1,
            allow = 1)
    private static void localtime$tickInOwnTime(ServerLevel level, BlockPos pos, BlockState state, VaultConfig config,
            VaultServerData serverData, VaultSharedData sharedData, Operation<Void> original,
            @Local(argsOnly = true) VaultBlockEntity vault) {
        long previous = BlockOwnTime.enter(vault);
        try {
            original.call(level, pos, state, config, serverData, sharedData);
        } finally {
            BlockOwnTime.exit(previous);
        }
    }
}
