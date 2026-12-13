package localtime.client;

import localtime.client.control.ConfigPresetStore;
import localtime.client.control.ControlKeys;
import localtime.client.control.FieldControls;
import localtime.client.control.MovementTaps;
import localtime.client.entity.EntityPresentation;
import localtime.client.hud.FieldHudLayer;
import localtime.client.ring.FieldRing;
import localtime.clock.ClientRate;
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
 * Wires the client's input and presentation (keys, HUD line, radius ring) to the game. Client only; registered from
 * {@link LocalTimeClient}.
 *
 * <ul>
 *   <li>Mod bus: {@link RegisterKeyMappingsEvent} (the two keys), {@link RegisterGuiLayersEvent} (the HUD layer).</li>
 *   <li>Game bus: {@link InputEvent.Key} and {@link InputEvent.MouseButton.Post} (key presses, queued; jump and sneak
 *       taps latched, {@link MovementTaps}), {@link RenderFrameEvent.Pre} (queued presses and reply messages, once per
 *       frame, so they do not wait for a slow client tick; the ring's real-time clock), {@link ClientTickEvent.Post}
 *       (HUD line, ring changes),
 *       {@link MovementInputUpdateEvent} (latched taps applied to the local player's tick), {@link RenderLevelStageEvent}
 *       (the ring), {@link ClientPlayerNetworkEvent} login/logout (forgets per-session state) and clone (forgets the
 *       HUD line, ring, latches and entity clocks).</li>
 *   <li>{@link ClientTickEvent.Pre}: the local player's clock rate for the tick ({@link LocalPlayerClock}, unit W3b);
 *       login, logout and clone also reset it. At setup the per-entity interpolation rule
 *       ({@link EntityPresentation#callRate}) is registered in {@link ClientRate}.</li>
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
        NeoForge.EVENT_BUS.addListener(RenderLevelStageEvent.class, FieldRing::onRenderLevelStage);
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingIn.class, event -> reset());
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingOut.class, event -> reset());
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.Clone.class, event -> onClone());
    }

    /**
     * Once per rendered frame ({@code Minecraft.runTick} fires {@link RenderFrameEvent.Pre} on every frame, after that
     * frame's client ticks, whatever the client's tick length): the field controls (unit W3b, review point 2), so a
     * G or V press is acted on at the next frame even when the client ticks 5 times a second. Also the ring's real-time
     * clock, so the brief ring lasts 1.5 s at every rate.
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
     * Respawn or dimension change: what was shown belongs to the old player and place. Forgets the HUD line and the
     * ring; the connection's sequence and reply handling ({@link FieldControls}) are left alone.
     */
    private static void onClone() {
        FieldHudLayer.reset();
        FieldRing.onClone();
        EntityPresentation.reset();
        LocalPlayerClock.reset();
        MovementTaps.reset();
    }
}
