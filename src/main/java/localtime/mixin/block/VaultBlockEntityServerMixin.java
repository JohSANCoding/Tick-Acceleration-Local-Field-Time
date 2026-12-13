package localtime.mixin.block;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import localtime.time.BlockOwnTime;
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
 * Unit W4e, rule T3, in {@code VaultBlockEntity.Server}: all five {@code getGameTime()} reads (javap, all
 * {@code ServerLevel.getGameTime}) return the vault's own time ({@link BlockOwnTime}), from the context of the entry point
 * that is running:
 *
 * <ul>
 * <li>{@code tick} (two reads: the display-cycle phase at offset 13, the state-update pause at offset 38), inside the
 * ticker's context ({@code VaultBlockMixin}).</li>
 * <li>{@code tryInsertKey}, the entry point outside the ticker (the block's use, and any other caller): a MixinExtras
 * {@code @WrapMethod} around the whole method sets the context from the block entity at its position
 * ({@code level.getBlockEntity(pos)}, once per insertion) and restores the previous one in a {@code finally}, so the
 * context is restored also when the method throws. Below it: {@code unlock} (the 14-tick unlocking pause, offset 20)
 * and {@code playInsertFailSound} (two reads: the 15-tick sound buffer at offset 1 and its timestamp at offset 28).</li>
 * </ul>
 * Every injector is {@code require = 1} with {@code allow} equal to the reads (or methods) it covers.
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
    private static long localtime$tickInOwnTime(long gameTime) {
        return BlockOwnTime.contextual(gameTime);
    }

    @WrapMethod(method = TRY_INSERT_KEY, require = 1, allow = 1)
    private static void localtime$insertKeyInOwnTime(ServerLevel level, BlockPos pos, BlockState state,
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
    private static long localtime$unlockInOwnTime(long gameTime) {
        return BlockOwnTime.contextual(gameTime);
    }

    @ModifyExpressionValue(
            method = "playInsertFailSound(Lnet/minecraft/server/level/ServerLevel;"
                    + "Lnet/minecraft/world/level/block/entity/vault/VaultServerData;Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/sounds/SoundEvent;)V",
            at = @At(value = "INVOKE", target = GAME_TIME),
            require = 2,
            allow = 2)
    private static long localtime$failSoundInOwnTime(long gameTime) {
        return BlockOwnTime.contextual(gameTime);
    }
}
