package localfieldtime.client.ring;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import localfieldtime.client.ClientFields;
import localfieldtime.config.ClientConfig;
import localfieldtime.rate.Rates;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/**
 * Draws the wireframe ring marking the own field's radius: a horizontal circle around the feet of the local player's
 * root vehicle. It is drawn after the opaque features (entities, block entities) into the shared buffer with
 * {@link RenderTypes#lines()}, like vanilla's block outline, because the main pass flushes that buffer after the
 * translucent features that follow.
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

    /** Once per frame: the ring's life runs on real time, whatever the client's tick rate, and stops while paused. */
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

    /** Respawn or dimension change: no ring carries over. */
    public static void onClone() {
        TIMER.onClone();
    }

    public static void onRenderLevelStage(RenderLevelStageEvent.AfterOpaqueFeatures event) {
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
        // The partial tick vanilla renders this entity with: under /tick freeze a player and its vehicle are not frozen
        // and keep moving smoothly.
        float partialTick = mc.getDeltaTracker()
                .getGameTimeDeltaPartialTick(!mc.level.tickRateManager().isEntityFrozen(root));
        Vec3 camera = event.getLevelRenderState().cameraRenderState.pos;
        double cx = Mth.lerp(partialTick, root.xo, root.getX()) - camera.x;
        double cy = Mth.lerp(partialTick, root.yo, root.getY()) + LIFT - camera.y;
        double cz = Mth.lerp(partialTick, root.zo, root.getZ()) - camera.z;
        float r = TIMER.radius();

        PoseStack.Pose pose = event.getPoseStack().last();
        VertexConsumer lines = mc.renderBuffers().bufferSource().getBuffer(RenderTypes.lines());
        float width = mc.getWindow().getAppropriateLineWidth();
        for (int i = 0; i < RingShape.SEGMENTS; i++) {
            float nx = RingShape.tangentX(i);
            float nz = RingShape.tangentZ(i);
            lines.addVertex(pose, (float) (cx + r * RingShape.x(i)), (float) cy, (float) (cz + r * RingShape.z(i)))
                    .setColor(red, green, blue, alpha)
                    .setNormal(pose, nx, 0.0F, nz)
                    .setLineWidth(width);
            lines.addVertex(pose, (float) (cx + r * RingShape.x(i + 1)), (float) cy, (float) (cz + r * RingShape.z(i + 1)))
                    .setColor(red, green, blue, alpha)
                    .setNormal(pose, nx, 0.0F, nz)
                    .setLineWidth(width);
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
