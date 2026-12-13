package localtime;

import com.mojang.logging.LogUtils;
import localtime.config.ClientConfig;
import localtime.config.ServerConfig;
import localtime.field.FieldManager;
import localtime.step.LevelStepper;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.config.ModConfigEvent;
import org.slf4j.Logger;

/** LocalTime: changes the speed of everything ticking within a radius of the player. */
@Mod(LocalTime.MODID)
public final class LocalTime {
    public static final String MODID = "localtime";
    public static final Logger LOGGER = LogUtils.getLogger();

    public LocalTime(IEventBus modBus, ModContainer container) {
        container.registerConfig(ModConfig.Type.SERVER, ServerConfig.SPEC);
        container.registerConfig(ModConfig.Type.CLIENT, ClientConfig.SPEC);
        modBus.addListener(ModConfigEvent.Loading.class, ServerConfig::onConfigEvent);
        modBus.addListener(ModConfigEvent.Reloading.class, ServerConfig::onConfigEvent);
        modBus.addListener(ModConfigEvent.Unloading.class, ServerConfig::onConfigEvent);
        FieldManager.registerEvents(LevelStepper.tickDriver());
        LevelStepper.registerEvents();
        localtime.compat.irons.IronsBridge.register(); // W7a: registers nothing unless Iron's Spells is loaded
        localtime.net.Network.register(modBus);
    }
}
