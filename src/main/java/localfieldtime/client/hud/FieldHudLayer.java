package localfieldtime.client.hud;

import localfieldtime.LocalFieldTime;
import localfieldtime.client.ClientFields;
import localfieldtime.client.text.HudLine;
import localfieldtime.client.text.HudLineCache;
import localfieldtime.client.text.Message;
import localfieldtime.config.ClientConfig;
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
 * The status line above the hotbar ("FAST 4× · 8 m"), chosen once per client tick from server state. It is drawn
 * centred above the action-bar message, which vanilla centres on {@code height - max(M + 9, 68)} with {@code M} the
 * taller status-bar stack, so it clears the action bar, the item name and the status bars however many rows they have.
 * Registered directly below the action-bar layer so it sees the same final {@code leftHeight}/{@code rightHeight}.
 */
public final class FieldHudLayer {
    public static final ResourceLocation ID =
            ResourceLocation.fromNamespaceAndPath(LocalFieldTime.MODID, "field_status");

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
     * Once per client tick: resolves the field governing the local player ({@link HudLine#resolve}) and rebuilds the
     * component only when the line changes. Nothing is computed while the HUD line is turned off.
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
