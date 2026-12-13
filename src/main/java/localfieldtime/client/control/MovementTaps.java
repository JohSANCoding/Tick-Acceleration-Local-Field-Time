package localfieldtime.client.control;

import com.mojang.blaze3d.platform.InputConstants;
import localfieldtime.time.ClientRate;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.ClientInput;
import net.minecraft.world.entity.player.Input;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;

/**
 * Connects the {@link TapLatch} to the game, only while the client runs slower than normal. A GLFW PRESS of the jump
 * or sneak mapping's key, after which the mapping is down, is latched; the latch is applied in
 * {@link MovementInputUpdateEvent}, which fires right after vanilla samples the input once per local-player tick.
 */
public final class MovementTaps {
    private static final TapLatch LATCH = new TapLatch();

    private MovementTaps() {
    }

    public static void onKeyInput(InputEvent.Key event) {
        if (event.getAction() == PressQueue.PRESS) {
            pressed(InputConstants.getKey(event.getKeyEvent()));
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
        ClientInput input = event.getInput();
        Input keys = input.keyPresses;
        TapLatch.Result result = LATCH.apply(keys.jump(), keys.shift(), slowGameplayInput(mc));
        if (result.jumping() != keys.jump() || result.shiftKeyDown() != keys.shift()) {
            input.keyPresses = new Input(keys.forward(), keys.backward(), keys.left(), keys.right(),
                    result.jumping(), result.shiftKeyDown(), keys.sprint());
        }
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
