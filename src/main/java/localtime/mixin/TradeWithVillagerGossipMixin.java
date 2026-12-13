package localtime.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.behavior.TradeWithVillager;
import net.minecraft.world.entity.npc.Villager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Unit W4d, rule E4 exception: the gossip time stamp is shared state. {@code TradeWithVillager.tick} receives its
 * owner's own time ({@link BehaviorOwnTimeMixin}) but hands it to {@code Villager.gossip}, which compares it with and
 * writes it to {@code lastGossipTime} on both villagers. Two villagers with different offsets would then pass each
 * other's 1200-tick throttle every tick (one via "time went backwards", the other via "elapsed"). The argument of that
 * one call is therefore the world game time; everything else in the behaviour keeps own time. With offset 0 the value
 * is unchanged, so a villager never in a field behaves as vanilla.
 *
 * <p>javap of NeoForge 21.1.250: {@code tick(ServerLevel, Villager, long)} holds one {@code Villager.gossip} call
 * (offset 45); the bridge {@code tick(ServerLevel, LivingEntity, long)} holds none.
 */
@Mixin(TradeWithVillager.class)
public abstract class TradeWithVillagerGossipMixin {
    @ModifyArg(
            method = "tick(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/npc/Villager;J)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/npc/Villager;gossip("
                            + "Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/npc/Villager;J)V"),
            index = 2,
            require = 1,
            allow = 1)
    private long localtime$gossipOnWorldTime(ServerLevel level, Villager target, long gameTime) {
        return level.getGameTime();
    }
}
