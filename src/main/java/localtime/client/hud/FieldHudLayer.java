package localtime.client.hud;

import localtime.LocalTime;
import localtime.client.ClientFields;
import localtime.client.text.HudLine;
import localtime.client.text.HudLineCache;
import localtime.client.text.Message;
import localtime.config.ClientConfig;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

/**
 * The status line above the hotbar ("FAST 4× · 8 m"). Client only.
 *
 * <p>The line is chosen once per client tick ({@link #tick}) from server state and kept as a component, rebuilt only
 * when the line changes; the layer only draws it. Position: centred, one line above the action-bar message. Vanilla (with NeoForge's {@code leftHeight}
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

    private static final HudLineCache<Component> CACHE = new HudLineCache<>(hud -> toComponent(hud.message()));

    private static Component line;
    private static int colour;

    private FieldHudLayer() {
    }

    public static void onRegisterGuiLayers(RegisterGuiLayersEvent event) {
        event.registerBelow(VanillaGuiLayers.OVERLAY_MESSAGE, ID, FieldHudLayer::render);
    }

    /**
     * Once per client tick: resolves which field governs the local player (it moves, and so do the others) from the
     * server's state, with the current own state substituted ({@link HudLine#resolve}). The component is rebuilt only
     * when the line changes. Nothing is computed while the HUD line is turned off.
     */
    public static void tick(Minecraft mc) {
        if (mc.player == null || mc.level == null || !showHud()) {
            reset();
            return;
        }
        Entity root = mc.player.getRootVehicle();
        HudLine hud = HudLine.resolve(mc.player.getUUID(), ClientFields.isOwnFieldActive(),
                ClientFields.ownRateQuarters(), ClientFields.radius(), ClientFields.locatedFields(),
                root.getX(), root.getY(), root.getZ());
        line = CACHE.update(hud);
        if (hud != null) {
            colour = hud.fast() ? FAST_COLOUR : SLOW_COLOUR;
        }
    }

    /** Forgets the line (login, logout, respawn, dimension change, HUD line turned off). */
    public static void reset() {
        CACHE.clear();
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
