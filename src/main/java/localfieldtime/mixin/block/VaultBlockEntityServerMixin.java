package localfieldtime.mixin.block;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import localfieldtime.time.BlockOwnTime;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.vault.VaultBlockEntity;
import net.minecraft.world.level.block.entity.vault.VaultConfig;
import net.minecraft.world.level.block.entity.vault.VaultServerData;
import net.minecraft.world.level.block.entity.vault.VaultSharedData;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Hooks all five {@code ServerLevel.getGameTime()} reads in {@code VaultBlockEntity.Server} to return the vault's own
 * time ({@link BlockOwnTime}) from the running entry point's context: {@code tick} (two reads) inside the ticker's
 * context set by {@link VaultBlockMixin}; {@code unlock} (one) and {@code playInsertFailSound} (two) below
 * {@code tryInsertKey}, which this class wraps to set the context.
 */
@Mixin(VaultBlockEntity.Server.class)
public abstract class VaultBlockEntityServerMixin {
    @Unique
    private static final String GAME_TIME = "Lnet/minecraft/server/level/ServerLevel;getGameTime()J";
    @Unique
    private static final String TRY_INSERT_KEY = "tryInsertKey(Lnet/minecraft/server/level/ServerLevel;"
            + "Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;"
            + "Lnet/minecraft/world/level/block/entity/vault/VaultConfig;"
            + "Lnet/minecraft/world/level/block/entity/vault/VaultServerData;"
            + "Lnet/minecraft/world/level/block/entity/vault/VaultSharedData;"
            + "Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/item/ItemStack;)V";

    @ModifyExpressionValue(
            method = "tick(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/world/level/block/state/BlockState;"
                    + "Lnet/minecraft/world/level/block/entity/vault/VaultConfig;"
                    + "Lnet/minecraft/world/level/block/entity/vault/VaultServerData;"
                    + "Lnet/minecraft/world/level/block/entity/vault/VaultSharedData;)V",
            at = @At(value = "INVOKE", target = GAME_TIME),
            require = 2,
            allow = 2)
    private static long localfieldtime$tickInOwnTime(long gameTime) {
        return BlockOwnTime.contextual(gameTime);
    }

    /**
     * Wraps the whole of {@code tryInsertKey}, the entry point outside the ticker (the block's use, or any other
     * caller): sets the context from the block entity at {@code pos}, restored in a {@code finally}.
     */
    @WrapMethod(method = TRY_INSERT_KEY, require = 1, allow = 1)
    private static void localfieldtime$insertKeyInOwnTime(ServerLevel level, BlockPos pos, BlockState state,
            VaultConfig config, VaultServerData serverData, VaultSharedData sharedData, Player player, ItemStack stack,
            Operation<Void> original) {
        long previous = BlockOwnTime.enter(level.getBlockEntity(pos));
        try {
            original.call(level, pos, state, config, serverData, sharedData, player, stack);
        } finally {
            BlockOwnTime.exit(previous);
        }
    }

    @ModifyExpressionValue(
            method = "unlock(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/block/state/BlockState;"
                    + "Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/entity/vault/VaultConfig;"
                    + "Lnet/minecraft/world/level/block/entity/vault/VaultServerData;"
                    + "Lnet/minecraft/world/level/block/entity/vault/VaultSharedData;Ljava/util/List;)V",
            at = @At(value = "INVOKE", target = GAME_TIME),
            require = 1,
            allow = 1)
    private static long localfieldtime$unlockInOwnTime(long gameTime) {
        return BlockOwnTime.contextual(gameTime);
    }

    @ModifyExpressionValue(
            method = "playInsertFailSound(Lnet/minecraft/server/level/ServerLevel;"
                    + "Lnet/minecraft/world/level/block/entity/vault/VaultServerData;Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/sounds/SoundEvent;)V",
            at = @At(value = "INVOKE", target = GAME_TIME),
            require = 2,
            allow = 2)
    private static long localfieldtime$failSoundInOwnTime(long gameTime) {
        return BlockOwnTime.contextual(gameTime);
    }
}
