package localtime.client;

import java.util.List;
import localtime.clock.ClientRate;
import localtime.clock.RelativeClock;
import localtime.field.Field;
import localtime.field.FieldOverlap;
import localtime.step.entity.EntityRideGroups;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * The local player's clock on the client (unit W3b): decides {@link ClientRate} once at the start of every client tick
 * and keeps the client's world-time clock (rule C4). Client only, client main thread only.
 *
 * <p><b>The rate.</b> The server's rule and eligibility ({@code localtime.step.player.PlayerStepper}): a living player (not
 * removed, not dead or dying), not a spectator, in a player group (unit W3c, rule R9: carrying nothing and the only
 * player of its group, unmounted or riding; {@link EntityRideGroups}), in a level whose tick-rate manager runs
 * normally, covered by a field at the feet of its root vehicle (its own feet when unmounted;
 * {@link FieldOverlap#nearestCovering} over {@link ClientFields#locatedFields}) takes that field's rate; otherwise 4.
 * Everything in the tick reads that one value; the frame timer reads it between ticks (rule C1). A riding player's
 * root is never governed by the entity clocks ({@code EntityPresentation}), so at rate N it and its riders tick N times
 * per server tick with the rest of the client tick, and the client sends N vehicle packets.
 *
 * <p><b>World time (rule C4).</b> The client's per-tick advance of game and day time ({@code ClientLevel.tickTime}) runs
 * {@code 4 / clientRate} times per client tick on average, from a quarter-step clock of its own, so the sky and the
 * world clock keep the server's pace between its time packets. The ambient block animation ({@code animateTick}) runs
 * on the same rule from a second clock ({@link #ambientCalls}).
 */
public final class LocalPlayerClock {
    private static final RelativeClock WORLD_TIME = new RelativeClock();
    private static final RelativeClock AMBIENT = new RelativeClock();

    private LocalPlayerClock() {
    }

    /** {@code ClientTickEvent.Pre}: decides this client tick's rate. */
    static void onClientTickPre(ClientTickEvent.Pre event) {
        ClientRate.set(rateNow(Minecraft.getInstance()));
    }

    /** Forgets the rate and the world-time and ambient phases (login, logout, respawn, dimension change). */
    static void reset() {
        ClientRate.reset();
        WORLD_TIME.reset();
        AMBIENT.reset();
    }

    /** How many times vanilla's world-time advance runs in this client tick (rule C4): 0, 1 or more. */
    public static int worldTimeCalls() {
        return WORLD_TIME.advance(ClientRate.NORMAL, ClientRate.quarters());
    }

    /**
     * How many times vanilla's ambient block animation ({@code ClientLevel.animateTick}) runs in this client tick
     * (unit W3b round 2, review point 1): the same rule as world time (C4), {@code 4 / clientRate} per client tick on
     * average from a quarter-step clock of its own, so it stays at 20 a second.
     */
    public static int ambientCalls() {
        return AMBIENT.advance(ClientRate.NORMAL, ClientRate.quarters());
    }

    private static int rateNow(Minecraft mc) {
        LocalPlayer player = mc.player;
        ClientLevel level = mc.level;
        if (player == null || level == null) {
            return ClientRate.NORMAL;
        }
        boolean eligible = player.isAlive() && !player.isDeadOrDying() && !player.isSpectator()
                && EntityRideGroups.soloPlayer(player) && level.tickRateManager().runsNormally();
        if (!eligible) {
            return ClientRate.NORMAL;
        }
        List<Field> fields = ClientFields.locatedFields();
        Entity root = player.getRootVehicle();
        Field field = fields.isEmpty() ? null
                : FieldOverlap.nearestCovering(fields, root.getX(), root.getY(), root.getZ());
        return ClientRate.decide(true, field == null ? 0 : field.rateQuarters());
    }
}
