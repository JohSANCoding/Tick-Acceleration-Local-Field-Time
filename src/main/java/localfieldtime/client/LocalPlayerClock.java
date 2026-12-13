package localfieldtime.client;

import java.util.List;
import localfieldtime.field.Field;
import localfieldtime.field.FieldOverlap;
import localfieldtime.step.entity.EntityRideGroups;
import localfieldtime.time.ClientRate;
import localfieldtime.time.RelativeClock;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * The local player's clock: decides {@link ClientRate} once at the start of every client tick, by the server's
 * eligibility rule (alive, not a spectator, the only player of its ride group, tick rate normal) and the field at its
 * root vehicle's feet. Also runs world time and ambient block animation {@code 4 / clientRate} times per client tick
 * on average, so they keep 20 a second. A riding player's vehicle ticks with the player, N times per server tick.
 */
public final class LocalPlayerClock {
    private static final RelativeClock WORLD_TIME = new RelativeClock();
    private static final RelativeClock AMBIENT = new RelativeClock();

    private LocalPlayerClock() {
    }

    /** Decides this client tick's rate; the frame timer reads it until the next tick. */
    static void onClientTickPre(ClientTickEvent.Pre event) {
        ClientRate.set(rateNow(Minecraft.getInstance()));
    }

    /** Forgets the rate and the world-time and ambient phases (login, logout, respawn, dimension change). */
    static void reset() {
        ClientRate.reset();
        WORLD_TIME.reset();
        AMBIENT.reset();
    }

    /** How many times vanilla's world-time advance runs in this client tick: 0, 1 or more. */
    public static int worldTimeCalls() {
        return WORLD_TIME.advance(ClientRate.NORMAL, ClientRate.quarters());
    }

    /** How many times {@code ClientLevel.animateTick} runs in this client tick, on its own clock like world time. */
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
