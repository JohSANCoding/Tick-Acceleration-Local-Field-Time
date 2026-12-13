package localtime.client;

import localtime.client.control.ConfigPresetStore;
import localtime.client.control.ControlKeys;
import localtime.client.control.FieldControls;
import localtime.client.hud.FieldHudLayer;
import localtime.client.ring.FieldRing;
import net.minecraft.client.Minecraft;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Wires the client's input and presentation (keys, HUD line, radius ring) to the game. Client only; registered from
 * {@link LocalTimeClient}.
 *
 * <ul>
 *   <li>Mod bus: {@link RegisterKeyMappingsEvent} (the two keys), {@link RegisterGuiLayersEvent} (the HUD layer).</li>
 *   <li>Game bus: {@link ClientTickEvent.Post} (key polling, reply messages, HUD line, ring timer; once per ordinary
 *       client tick on the client main thread), {@link RenderLevelStageEvent} (the ring), and
 *       {@link ClientPlayerNetworkEvent} login/logout (forgets per-session state).</li>
 * </ul>
 */
public final class ClientPresentation {
    private static final FieldControls CONTROLS = new FieldControls(ClientFields.state(), ClientFields::sendRequest,
            new ConfigPresetStore(), message -> {
                Minecraft mc = Minecraft.getInstance();
                if (mc.player != null) {
                    mc.player.displayClientMessage(FieldHudLayer.toComponent(message), true);
                }
            });

    private ClientPresentation() {
    }

    static void register(IEventBus modBus) {
        modBus.addListener(RegisterKeyMappingsEvent.class, ControlKeys::onRegisterKeyMappings);
        modBus.addListener(RegisterGuiLayersEvent.class, FieldHudLayer::onRegisterGuiLayers);
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, ClientPresentation::onClientTick);
        NeoForge.EVENT_BUS.addListener(RenderLevelStageEvent.class, FieldRing::onRenderLevelStage);
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingIn.class, event -> reset());
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingOut.class, event -> reset());
    }

    private static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        CONTROLS.tick();
        ControlKeys.tick(mc, CONTROLS);
        FieldHudLayer.tick(mc);
        FieldRing.tick();
    }

    private static void reset() {
        CONTROLS.reset();
        FieldHudLayer.reset();
        FieldRing.reset();
    }
}
