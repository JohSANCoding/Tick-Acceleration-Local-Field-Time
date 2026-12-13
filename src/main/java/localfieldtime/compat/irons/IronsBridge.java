package localfieldtime.compat.irons;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import localfieldtime.LocalFieldTime;
import localfieldtime.config.ServerConfig;
import localfieldtime.field.FieldManager;
import localfieldtime.mixin.player.ServerGamePacketListenerImplAccessor;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * The Iron's Spells bridge: in a level with a field, a player's magic advances once per living step instead of once
 * per level tick. Iron's own pass leaves out the players it marks for this tick; each marked player's living step
 * ({@code PlayerTickEvent.Pre}) then runs Iron's manager for that player alone, on per-player mana and recast clocks.
 * Server thread only; nothing runs when Iron's Spells is absent.
 */
public final class IronsBridge {
    public static final String MOD_ID = "irons_spellbooks";

    /**
     * Per player, the tick it was last marked for and its two magic clocks. At the first mark or after a gap each
     * clock starts one below its server value; each living step adds one. A player who leaves the sphere while marks
     * continue is back at one step per tick and keeps the lead or lag it has accumulated.
     */
    private static final class State {
        int markTick = Integer.MIN_VALUE;
        int pulseClock;
        long recastClock;
    }

    private static final Map<ServerPlayer, State> STATES = new WeakHashMap<>();
    /** Whether Iron's Spells is loaded (or a test says so). */
    private static boolean present;
    private static boolean listenerRegistered;
    /** The manager of the last ordinary pass that marked a player. */
    private static MagicTicker ticker;
    /** The player of the driven step in progress, or null. */
    private static ServerPlayer stepping;
    /** The state of {@link #stepping}, or null. */
    private static State steppingState;
    private static WeakReference<MinecraftServer> announcedFor = new WeakReference<>(null);

    /** Test hook: overrides {@link ServerConfig#IRONS_SPELLS_FOLLOW_FIELD} when not null. */
    private static Boolean followOverride;
    private static int playersPassCalls;
    private static int pulseClockCalls;
    private static int drivenSteps;

    private IronsBridge() {
    }

    /** Called once from the mod constructor: registers the driven-step listener only if Iron's Spells is loaded. */
    public static void register() {
        if (ModList.get().isLoaded(MOD_ID)) {
            present = true;
            registerListener();
        }
    }

    private static void registerListener() {
        if (!listenerRegistered) {
            listenerRegistered = true;
            NeoForge.EVENT_BUS.addListener(PlayerTickEvent.Pre.class, IronsBridge::onPlayerTickPre);
        }
    }

    private static boolean enabled() {
        if (!present) {
            return false;
        }
        Boolean o = followOverride;
        return o != null ? o : ServerConfig.IRONS_SPELLS_FOLLOW_FIELD.get();
    }

    /**
     * The players {@code manager}'s pass over {@code level} advances: during a driven step only that player, otherwise
     * {@code original} without the players it marks as driven for this tick. The mark alone decides who is advanced
     * where, whatever order the two mods' level-tick listeners run in.
     */
    public static List<?> playersForPass(Level level, List<?> original, MagicTicker manager) {
        playersPassCalls++;
        ServerPlayer s = stepping;
        if (s != null) {
            return List.of(s);
        }
        if (!(level instanceof ServerLevel serverLevel) || FieldManager.indexFor(serverLevel).isEmpty() || !enabled()) {
            return original;
        }
        int tick = serverLevel.getServer().getTickCount();
        List<Object> rest = null;
        for (int i = 0; i < original.size(); i++) {
            Object entry = original.get(i);
            if (entry instanceof ServerPlayer player) {
                State state = STATES.computeIfAbsent(player, p -> new State());
                if (state.markTick != tick - 1 && state.markTick != tick) {
                    // first mark or a gap: the clocks restart from the server's (one step brings them to T and G)
                    state.pulseClock = tick - 1;
                    state.recastClock = serverLevel.getGameTime() - 1;
                }
                state.markTick = tick;
                if (rest == null) {
                    rest = new ArrayList<>(original.subList(0, i));
                }
            } else if (rest != null) {
                rest.add(entry);
            }
        }
        if (rest == null) {
            return original;
        }
        ticker = manager;
        return rest;
    }

    /** The server tick count Iron's mana pulse reads; during a driven step, the player's pulse clock. */
    public static int pulseClock(int original) {
        pulseClockCalls++;
        State s = steppingState;
        return s != null ? s.pulseClock : original;
    }

    /** The game time recast windows read; during a driven step, the player's recast clock. */
    public static long recastClock(long original) {
        State s = steppingState;
        return s != null ? s.recastClock : original;
    }

    private static void onPlayerTickPre(PlayerTickEvent.Pre event) {
        // Type test first: in single player this also fires on the client thread, and STATES (a WeakHashMap, whose
        // size check can remove stale entries) must be touched by the server thread only.
        if (!(event.getEntity() instanceof ServerPlayer player) || STATES.isEmpty()) {
            return;
        }
        State state = STATES.get(player);
        if (state == null || state.markTick != player.level().getServer().getTickCount() || stepping != null
                || ticker == null) {
            return;
        }
        state.pulseClock++;
        state.recastClock++;
        drivenSteps++;
        announce(player.level().getServer());
        Level before = player.level();
        ServerGamePacketListenerImpl connection = player.connection;
        int awaiting = connection != null
                ? ((ServerGamePacketListenerImplAccessor) connection).localfieldtime$awaitingTeleport()
                : 0;
        stepping = player;
        steppingState = state;
        try {
            ticker.localfieldtime$tick(before);
        } finally {
            stepping = null;
            steppingState = null;
        }
        // The living step's position wrapper would put back a spell's teleport, which does not update firstGood:
        // when awaitingTeleport changed and the level did not, make the destination the good position.
        connection = player.connection;
        if (connection != null && player.level() == before
                && ((ServerGamePacketListenerImplAccessor) connection).localfieldtime$awaitingTeleport() != awaiting) {
            connection.resetPosition();
        }
    }

    /** Logs one line per server session, at the first driven step. */
    private static void announce(MinecraftServer server) {
        if (announcedFor.get() != server) {
            announcedFor = new WeakReference<>(server);
            LocalFieldTime.LOGGER.info("Local Field Time: Iron's Spells bridge active: a player's magic in a level with a time field"
                    + " advances once per living step of that player");
        }
    }

    // ---- test-only hooks ----

    /** Test only: treat Iron's Spells as loaded (true) or not (false) and register the driven-step listener. */
    public static void setPresentForTests(boolean loaded) {
        present = loaded;
        registerListener();
    }

    /** Test only: whether Iron's Spells is treated as loaded. */
    public static boolean presentForTests() {
        return present;
    }

    /** Test only: overrides the config switch; null restores the config value. */
    public static void setFollowFieldForTests(Boolean follow) {
        followOverride = follow;
    }

    /** Test only: clears marks, counters and the remembered manager. */
    public static void resetForTests() {
        STATES.clear();
        ticker = null;
        playersPassCalls = 0;
        pulseClockCalls = 0;
        drivenSteps = 0;
    }

    public static int playersPassCallsForTests() {
        return playersPassCalls;
    }

    public static int pulseClockCallsForTests() {
        return pulseClockCalls;
    }

    /** Test only: driven steps run since the last {@link #resetForTests}. */
    public static int drivenStepsForTests() {
        return drivenSteps;
    }

    /** Test only: whether a driven step is in progress, and for which player. */
    public static ServerPlayer steppingForTests() {
        return stepping;
    }
}
