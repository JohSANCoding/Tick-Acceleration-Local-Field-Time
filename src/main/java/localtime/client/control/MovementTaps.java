package localtime.client.control;

import com.mojang.blaze3d.platform.InputConstants;
import localtime.clock.ClientRate;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.Input;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;

/**
 * Connects the {@link TapLatch} to the game (unit W3b, review point 2). Client only, client main thread only.
 *
 * <ul>
 *   <li>{@link InputEvent.Key} and {@link InputEvent.MouseButton.Post} (game bus): NeoForge fires them after vanilla
 *       handled the physical event ({@code KeyboardHandler.keyPress} and {@code MouseHandler.onPress} call
 *       {@code KeyMapping.set(key, true)} for a press only with no screen open and no debug chord). A GLFW PRESS whose
 *       key is the jump (sneak) mapping's key and after which that mapping is down is a press of it.</li>
 *   <li>{@link MovementInputUpdateEvent} (game bus): fired in {@code LocalPlayer.aiStep} right after
 *       {@code input.tick}, once per local-player tick; the latched keys are applied to the sampled input.</li>
 * </ul>
 *
 * <p>Only while the client runs slower than normal ({@link ClientRate#quarters()} below 4): at normal and fast rates,
 * and with no field at all, vanilla's sampling is left exactly as it is, and a tap pending when the client stops being
 * slow is dropped at the next tick.
 */
public final class MovementTaps {
    private static final TapLatch LATCH = new TapLatch();

    private MovementTaps() {
    }

    public static void onKeyInput(InputEvent.Key event) {
        if (event.getAction() == PressQueue.PRESS) {
            pressed(InputConstants.getKey(event.getKey(), event.getScanCode()));
        }
    }

    public static void onMouseButton(InputEvent.MouseButton.Post event) {
        if (event.getAction() == PressQueue.PRESS) {
            pressed(InputConstants.Type.MOUSE.getOrCreate(event.getButton()));
        }
    }

    public static void onMovementInputUpdate(MovementInputUpdateEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getEntity() != mc.player) {
            return;
        }
        Input input = event.getInput();
        TapLatch.Result result = LATCH.apply(input.jumping, input.shiftKeyDown, slowGameplayInput(mc));
        input.jumping = result.jumping();
        input.shiftKeyDown = result.shiftKeyDown();
    }

    /** Forgets both latches (login, logout, respawn). */
    public static void reset() {
        LATCH.clear();
    }

    private static void pressed(InputConstants.Key key) {
        Minecraft mc = Minecraft.getInstance();
        boolean gameplay = slowGameplayInput(mc);
        if (pressOf(mc.options.keyJump, key)) {
            LATCH.press(TapLatch.Key.JUMP, gameplay, false);
        }
        if (pressOf(mc.options.keyShift, key)) {
            LATCH.press(TapLatch.Key.SNEAK, gameplay, mc.options.toggleCrouch().get());
        }
    }

    private static boolean pressOf(KeyMapping mapping, InputConstants.Key key) {
        return key.equals(mapping.getKey()) && mapping.isDown();
    }

    private static boolean slowGameplayInput(Minecraft mc) {
        return TapLatch.applies(ClientRate.quarters(), mc.player != null && mc.level != null && mc.screen == null
                && mc.getOverlay() == null);
    }
}
