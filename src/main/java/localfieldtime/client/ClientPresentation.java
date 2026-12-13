package localfieldtime.client;

import localfieldtime.client.control.ConfigPresetStore;
import localfieldtime.client.control.ControlKeys;
import localfieldtime.client.control.FieldControls;
import localfieldtime.client.control.MovementTaps;
import localfieldtime.client.entity.EntityPresentation;
import localfieldtime.client.hud.FieldHudLayer;
import localfieldtime.client.ring.FieldRing;
import localfieldtime.time.ClientRate;
import net.minecraft.client.Minecraft;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Wires the client's input and presentation (keys, movement taps, HUD line, radius ring, the local player's clock) to
 * the game's events, and clears their state on login, logout and clone. Key presses are handled once per frame so they
 * do not wait for a slow client tick. The entity clocks are driven by the client mixins; this class only clears them.
 */
public final class ClientPresentation {
    private static final FieldControls CONTROLS = new FieldControls(ClientFields.state(), ClientFields::sendRequest,
            new ConfigPresetStore(), message -> {
                Minecraft mc = Minecraft.getInstance();
                if (mc.player != null) {
                    mc.player.sendOverlayMessage(FieldHudLayer.toComponent(message));
                }
            });

    private ClientPresentation() {
    }

    static void register(IEventBus modBus) {
        ClientRate.setCallRateRule(EntityPresentation::callRate);
        modBus.addListener(RegisterKeyMappingsEvent.class, ControlKeys::onRegisterKeyMappings);
        modBus.addListener(RegisterGuiLayersEvent.class, FieldHudLayer::onRegisterGuiLayers);
        NeoForge.EVENT_BUS.addListener(InputEvent.Key.class, ControlKeys::onKeyInput);
        NeoForge.EVENT_BUS.addListener(InputEvent.MouseButton.Post.class, ControlKeys::onMouseButton);
        NeoForge.EVENT_BUS.addListener(InputEvent.Key.class, MovementTaps::onKeyInput);
        NeoForge.EVENT_BUS.addListener(InputEvent.MouseButton.Post.class, MovementTaps::onMouseButton);
        NeoForge.EVENT_BUS.addListener(MovementInputUpdateEvent.class, MovementTaps::onMovementInputUpdate);
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Pre.class, LocalPlayerClock::onClientTickPre);
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, ClientPresentation::onClientTick);
        NeoForge.EVENT_BUS.addListener(RenderFrameEvent.Pre.class, ClientPresentation::onFrame);
        NeoForge.EVENT_BUS.addListener(RenderLevelStageEvent.AfterOpaqueFeatures.class, FieldRing::onRenderLevelStage);
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingIn.class, event -> reset());
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingOut.class, event -> reset());
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.Clone.class, event -> onClone());
    }

    /**
     * Every frame, after that frame's client ticks: the field controls, so a key press is acted on at the next frame
     * even when the client ticks 5 times a second, and the ring's real-time clock, so the brief ring lasts 1.5 s.
     */
    private static void onFrame(RenderFrameEvent.Pre event) {
        CONTROLS.tick();
        ControlKeys.tick(Minecraft.getInstance(), CONTROLS);
        FieldRing.frame();
    }

    /** Once per client tick: the HUD line's timer, and the ring noticing changes of the own field. */
    private static void onClientTick(ClientTickEvent.Post event) {
        FieldHudLayer.tick(Minecraft.getInstance());
        FieldRing.tick();
    }

    private static void reset() {
        CONTROLS.reset();
        ControlKeys.reset();
        MovementTaps.reset();
        FieldHudLayer.reset();
        FieldRing.reset();
        EntityPresentation.reset();
        LocalPlayerClock.reset();
    }

    /**
     * Respawn or dimension change: forgets what belonged to the old player and place, but keeps the connection's
     * request and reply handling ({@link FieldControls}).
     */
    private static void onClone() {
        FieldHudLayer.reset();
        FieldRing.onClone();
        EntityPresentation.reset();
        LocalPlayerClock.reset();
        MovementTaps.reset();
    }
}
