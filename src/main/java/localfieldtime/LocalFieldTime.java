package localfieldtime;

import com.mojang.logging.LogUtils;
import localfieldtime.config.ClientConfig;
import localfieldtime.config.ServerConfig;
import localfieldtime.field.FieldManager;
import localfieldtime.step.LevelStepper;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.config.ModConfigEvent;
import org.slf4j.Logger;

/** Local Field Time: changes the speed of everything ticking within a radius of the player. */
@Mod(LocalFieldTime.MODID)
public final class LocalFieldTime {
    public static final String MODID = "localfieldtime";
    public static final Logger LOGGER = LogUtils.getLogger();

    public LocalFieldTime(IEventBus modBus, ModContainer container) {
        container.registerConfig(ModConfig.Type.SERVER, ServerConfig.SPEC);
        container.registerConfig(ModConfig.Type.CLIENT, ClientConfig.SPEC);
        modBus.addListener(ModConfigEvent.Loading.class, ServerConfig::onConfigEvent);
        modBus.addListener(ModConfigEvent.Reloading.class, ServerConfig::onConfigEvent);
        modBus.addListener(ModConfigEvent.Unloading.class, ServerConfig::onConfigEvent);
        FieldManager.registerEvents(LevelStepper.tickDriver());
        LevelStepper.registerEvents();
        localfieldtime.compat.irons.IronsBridge.register(); // registers nothing unless Iron's Spells is loaded
        localfieldtime.net.Network.register(modBus);
    }
}
