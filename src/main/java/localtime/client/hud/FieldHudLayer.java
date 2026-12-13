package localtime.client.hud;

import localtime.LocalTime;
import localtime.client.ClientFields;
import localtime.client.text.HudLine;
import localtime.client.text.Message;
import localtime.config.ClientConfig;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

/**
 * The status line above the hotbar ("FAST 4× · 8 m"). Client only.
 *
 * <p>The line is chosen once per client tick ({@link #tick}) from server state and kept as a component; the layer only
 * draws it. Position: centred, one line above the action-bar message. Vanilla (with NeoForge's {@code leftHeight}
 * and {@code rightHeight}) puts the selected-item name with its top at {@code height - max(M, 59)} and centres the
 * action-bar message on {@code height - max(M + 9, 68)}, where {@code M} is the height of the hearts/armour and
 * food/air/mount-health stacks. This line's top is {@value #GAP_ABOVE_OVERLAY} pixels above that centre, so it clears
 * the action-bar text and its backdrop, the item name below it and the status bars however many rows they have. The
 * layer is registered directly below {@link VanillaGuiLayers#OVERLAY_MESSAGE}, so it sees the same final
 * {@code leftHeight}/{@code rightHeight} as the action bar.
 */
public final class FieldHudLayer {
    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(LocalTime.MODID, "field_status");

    /** Distance from the action-bar centre line up to this line's top: half its text, its backdrop, a gap, our text. */
    static final int GAP_ABOVE_OVERLAY = 4 + 2 + 3 + 9;

    private static final int FAST_COLOUR = 0xFFFFAA00; // ChatFormatting.GOLD
    private static final int SLOW_COLOUR = 0xFF55FFFF; // ChatFormatting.AQUA

    private static Component line;
    private static int colour;

    private FieldHudLayer() {
    }

    public static void onRegisterGuiLayers(RegisterGuiLayersEvent event) {
        event.registerBelow(VanillaGuiLayers.OVERLAY_MESSAGE, ID, FieldHudLayer::render);
    }

    /** Once per client tick: recomputes the line from the server's state. */
    public static void tick(Minecraft mc) {
        if (mc.player == null || mc.level == null) {
            line = null;
            return;
        }
        HudLine hud = HudLine.of(mc.player.getUUID(), ClientFields.isOwnFieldActive(), ClientFields.ownRateQuarters(),
                ClientFields.radius(), ClientFields.effectiveFieldHere());
        if (hud == null) {
            line = null;
            return;
        }
        line = toComponent(hud.message());
        colour = hud.fast() ? FAST_COLOUR : SLOW_COLOUR;
    }

    /** Forgets the line (login, logout). */
    public static void reset() {
        line = null;
    }

    /** A translatable component for a message. */
    public static Component toComponent(Message message) {
        return Component.translatable(message.key(), message.args().toArray());
    }

    private static void render(GuiGraphics graphics, DeltaTracker deltaTracker) {
        Component text = line;
        Minecraft mc = Minecraft.getInstance();
        if (text == null || mc.options.hideGui || mc.player == null || !showHud()) {
            return;
        }
        // Screens other than chat cover or blur the HUD; chat leaves it visible, as vanilla's action bar is.
        if (mc.screen != null && !(mc.screen instanceof ChatScreen)) {
            return;
        }
        Font font = mc.font;
        int stack = Math.max(mc.gui.leftHeight, mc.gui.rightHeight);
        int overlayCentre = graphics.guiHeight() - Math.max(stack + (68 - 59), 68);
        int y = overlayCentre - GAP_ABOVE_OVERLAY;
        int x = (graphics.guiWidth() - font.width(text)) / 2;
        graphics.drawString(font, text, x, y, colour, true);
    }

    private static boolean showHud() {
        try {
            return ClientConfig.SHOW_HUD.get();
        } catch (IllegalStateException e) {
            return true;
        }
    }
}
