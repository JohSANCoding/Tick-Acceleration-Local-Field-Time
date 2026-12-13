package localtime.client.ring;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import localtime.client.ClientFields;
import localtime.config.ClientConfig;
import localtime.rate.Rates;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/**
 * Draws the wireframe ring marking the own field's radius. Client only.
 *
 * <p>The ring is a horizontal circle of the field's radius around the field's centre, the feet of the local player's
 * root vehicle, interpolated with the frame's partial tick. It is drawn in {@link RenderLevelStageEvent} (game bus) at
 * {@link RenderLevelStageEvent.Stage#AFTER_BLOCK_ENTITIES} into the shared buffer source with
 * {@link RenderType#lines()}, exactly as vanilla draws the block hit outline: {@code LevelRenderer.renderLevel} fires
 * that stage and then, in both the Fabulous and the Fast/Fancy branch, flushes {@code RenderType.lines()} itself before
 * translucent geometry. Nothing is allocated per frame beyond the vertices.
 */
public final class FieldRing {
    private static final RingTimer TIMER = new RingTimer();
    /** Lift above the feet so the ring is not hidden in a flat floor. */
    private static final double LIFT = 0.05;

    private FieldRing() {
    }

    /** Once per client tick: notices changes of the own field. */
    public static void tick() {
        advance();
        TIMER.tick(ClientFields.isOwnFieldActive(), ClientFields.ownRateQuarters(), ClientFields.radius());
    }

    /**
     * Once per frame: the ring's life runs on real time, whatever the client's tick rate, and stops while the game is
     * paused ({@code Minecraft.isPaused()}, which {@code Minecraft.runTick} sets for a pause screen in single player).
     */
    public static void frame() {
        advance();
    }

    private static void advance() {
        TIMER.advance(Util.getMillis(), Minecraft.getInstance().isPaused());
    }

    /** Login, logout. */
    public static void reset() {
        TIMER.reset();
    }

    /** Respawn or dimension change: no ring carries over (see {@link RingTimer#onClone}). */
    public static void onClone() {
        TIMER.onClone();
    }

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            return;
        }
        boolean persistent = persistentOutline();
        if (!TIMER.visible(persistent)) {
            return;
        }
        float alpha = TIMER.alpha(persistent);
        if (alpha <= 0.0F) {
            return;
        }
        int rate = TIMER.shownRate(persistent);
        float red;
        float green;
        float blue;
        if (rate == 0) {
            red = 0.9F; green = 0.9F; blue = 0.9F; // turned off
        } else if (rate > Rates.NORMAL) {
            red = 1.0F; green = 0.67F; blue = 0.0F; // fast: gold
        } else {
            red = 0.33F; green = 1.0F; blue = 1.0F; // slow: aqua
        }

        Entity root = mc.player.getRootVehicle();
        // The partial tick vanilla renders this entity with (LevelRenderer.renderLevel:
        // getGameTimeDeltaPartialTick(!tickRateManager.isEntityFrozen(entity))): under /tick freeze the player and
        // anything carrying a player are not frozen and keep moving smoothly, where "false" would give 1.0.
        float partialTick = event.getPartialTick()
                .getGameTimeDeltaPartialTick(!mc.level.tickRateManager().isEntityFrozen(root));
        Vec3 camera = event.getCamera().getPosition();
        double cx = Mth.lerp(partialTick, root.xo, root.getX()) - camera.x;
        double cy = Mth.lerp(partialTick, root.yo, root.getY()) + LIFT - camera.y;
        double cz = Mth.lerp(partialTick, root.zo, root.getZ()) - camera.z;
        float r = TIMER.radius();

        PoseStack.Pose pose = event.getPoseStack().last();
        VertexConsumer lines = mc.renderBuffers().bufferSource().getBuffer(RenderType.lines());
        for (int i = 0; i < RingShape.SEGMENTS; i++) {
            float nx = RingShape.tangentX(i);
            float nz = RingShape.tangentZ(i);
            lines.addVertex(pose, (float) (cx + r * RingShape.x(i)), (float) cy, (float) (cz + r * RingShape.z(i)))
                    .setColor(red, green, blue, alpha)
                    .setNormal(pose, nx, 0.0F, nz);
            lines.addVertex(pose, (float) (cx + r * RingShape.x(i + 1)), (float) cy, (float) (cz + r * RingShape.z(i + 1)))
                    .setColor(red, green, blue, alpha)
                    .setNormal(pose, nx, 0.0F, nz);
        }
    }

    private static boolean persistentOutline() {
        try {
            return ClientConfig.PERSISTENT_OUTLINE.get();
        } catch (IllegalStateException e) {
            return false;
        }
    }
}
