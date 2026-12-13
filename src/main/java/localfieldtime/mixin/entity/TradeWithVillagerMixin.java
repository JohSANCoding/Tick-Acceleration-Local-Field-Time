package localfieldtime.mixin.entity;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.behavior.TradeWithVillager;
import net.minecraft.world.entity.npc.villager.Villager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Hooks the only {@code Villager.gossip} call in {@code TradeWithVillager.tick(ServerLevel, Villager, long)} (the
 * bridge method with {@code LivingEntity} has none) to pass world time instead of the owner's own time. The gossip
 * time is stored on both villagers; with different offsets each would pass the other's 1200-tick throttle every tick.
 */
@Mixin(TradeWithVillager.class)
public abstract class TradeWithVillagerMixin {
    @ModifyArg(
            method = "tick(Lnet/minecraft/server/level/ServerLevel;"
                    + "Lnet/minecraft/world/entity/npc/villager/Villager;J)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/npc/villager/Villager;gossip("
                            + "Lnet/minecraft/server/level/ServerLevel;"
                            + "Lnet/minecraft/world/entity/npc/villager/Villager;J)V"),
            index = 2,
            require = 1,
            allow = 1)
    private long localfieldtime$gossipOnWorldTime(ServerLevel level, Villager target, long gameTime) {
        return level.getGameTime();
    }
}
