package localtime.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalLongRef;
import localtime.step.BlockOwnTime;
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
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Unit W4e, rule T3, in {@code VaultBlockEntity.Server}: all five {@code getGameTime()} reads (javap, all
 * {@code ServerLevel.getGameTime}) return the vault's own time ({@link BlockOwnTime}), from the context of the entry point
 * that is running:
 *
 * <ul>
 * <li>{@code tick} (two reads: the display-cycle phase at offset 13, the state-update pause at offset 38), inside the
 * ticker's context ({@code VaultBlockMixin}).</li>
 * <li>{@code tryInsertKey}, the entry point outside the ticker (the block's use, and any other caller): at its head the
 * context is set from the block entity at its position ({@code level.getBlockEntity(pos)}, once per insertion) and at
 * every return it is restored ({@link Share}d local). Below it: {@code unlock} (the 14-tick unlocking pause, offset 20)
 * and {@code playInsertFailSound} (two reads: the 15-tick sound buffer at offset 1 and its timestamp at offset 28). If
 * {@code tryInsertKey} throws, the context is not restored; every entry point sets its own context before any read, so
 * a stale value is only seen by a read made with no entry point running (another mod calling these methods
 * directly).</li>
 * </ul>
 * Every injector is {@code require = 1} with {@code allow} equal to the reads (or returns) it covers.
 */
@Mixin(VaultBlockEntity.Server.class)
public abstract class VaultServerMixin {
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
            require = 1,
            allow = 2)
    private static long localtime$tickInOwnTime(long gameTime) {
        return BlockOwnTime.contextual(gameTime);
    }

    @Inject(method = TRY_INSERT_KEY, at = @At("HEAD"), require = 1, allow = 1)
    private static void localtime$enterInsertKey(ServerLevel level, BlockPos pos, BlockState state, VaultConfig config,
            VaultServerData serverData, VaultSharedData sharedData, Player player, ItemStack stack, CallbackInfo ci,
            @Share("previous") LocalLongRef previous) {
        previous.set(BlockOwnTime.enter(level.getBlockEntity(pos)));
    }

    @Inject(method = TRY_INSERT_KEY, at = @At("RETURN"), require = 1)
    private static void localtime$exitInsertKey(ServerLevel level, BlockPos pos, BlockState state, VaultConfig config,
            VaultServerData serverData, VaultSharedData sharedData, Player player, ItemStack stack, CallbackInfo ci,
            @Share("previous") LocalLongRef previous) {
        BlockOwnTime.exit(previous.get());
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
            require = 1,
            allow = 2)
    private static long localtime$failSoundInOwnTime(long gameTime) {
        return BlockOwnTime.contextual(gameTime);
    }
}
