package localfieldtime.client;

import localfieldtime.LocalFieldTime;
import localfieldtime.net.Network;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Client entry point. FML constructs it only on the physical client, so nothing in this package is loaded on a
 * dedicated server; common and server code never refer to it.
 */
@Mod(value = LocalFieldTime.MODID, dist = Dist.CLIENT)
public final class LocalFieldTimeClient {
    public LocalFieldTimeClient(IEventBus modBus, ModContainer container) {
        Network.setClientHandler(ClientFields.HANDLER);
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingIn.class, ClientFields::onLoggingIn);
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingOut.class, ClientFields::onLoggingOut);
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.Clone.class, ClientFields::onClone);
        ClientPresentation.register(modBus);
        ConfigScreens.register(container);
    }
}
