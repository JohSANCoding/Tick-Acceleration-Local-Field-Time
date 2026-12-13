package localtime.client;

import localtime.client.control.ConfigPresetStore;
import localtime.client.control.ControlKeys;
import localtime.client.control.FieldControls;
import localtime.client.entity.EntityPresentation;
import localtime.client.hud.FieldHudLayer;
import localtime.client.ring.FieldRing;
import net.minecraft.client.Minecraft;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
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
 *   <li>Game bus: {@link InputEvent.Key} and {@link InputEvent.MouseButton.Post} (key presses, queued),
 *       {@link ClientTickEvent.Post} (queued presses, reply messages, HUD line, ring timer; once per ordinary client
 *       tick on the client main thread), {@link RenderLevelStageEvent} (the ring), {@link ClientPlayerNetworkEvent}
 *       login/logout (forgets per-session state) and clone (forgets the HUD line, ring and entity clocks).</li>
 *   <li>{@link ClientTickEvent.Pre}: the local player's clock rate for the tick ({@link LocalPlayerClock}, unit W3b);
 *       login, logout and clone also reset it.</li>
 *   <li>The entity clocks of unit W6a ({@link EntityPresentation}) are driven by the client mixins in
 *       {@code localtime.mixin.client}; this class only clears them.</li>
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
        NeoForge.EVENT_BUS.addListener(InputEvent.Key.class, ControlKeys::onKeyInput);
        NeoForge.EVENT_BUS.addListener(InputEvent.MouseButton.Post.class, ControlKeys::onMouseButton);
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Pre.class, LocalPlayerClock::onClientTickPre);
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, ClientPresentation::onClientTick);
        NeoForge.EVENT_BUS.addListener(RenderLevelStageEvent.class, FieldRing::onRenderLevelStage);
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingIn.class, event -> reset());
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingOut.class, event -> reset());
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.Clone.class, event -> onClone());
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
        ControlKeys.reset();
        FieldHudLayer.reset();
        FieldRing.reset();
        EntityPresentation.reset();
        LocalPlayerClock.reset();
    }

    /**
     * Respawn or dimension change: what was shown belongs to the old player and place. Forgets the HUD line and the
     * ring; the connection's sequence and reply handling ({@link FieldControls}) are left alone.
     */
    private static void onClone() {
        FieldHudLayer.reset();
        FieldRing.onClone();
        EntityPresentation.reset();
        LocalPlayerClock.reset();
    }
}
