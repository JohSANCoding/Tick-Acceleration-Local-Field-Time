package localtime.compat.irons;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import localtime.LocalTime;
import localtime.config.ServerConfig;
import localtime.field.FieldManager;
import localtime.mixin.ServerGamePacketListenerImplAccessor;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * Unit W7a: Iron's Spells 'n Spellbooks bridge. When Iron's Spells is loaded, a player's magic (cast time, spell
 * cooldowns, recast windows, mana regeneration) advances once per living step of that player instead of once per
 * level tick, whenever the player's level has an active field.
 *
 * <p>Iron's Spells advances every player's magic in {@code MagicManager.tick(Level)}, once per level tick. Three
 * compat hooks ({@code localtime.mixin.compat}) delegate here:
 * <ul>
 * <li>H1, the value of {@code Level.players()} in that method: {@link #playersForPass};</li>
 * <li>H2, the value of {@code MinecraftServer.getTickCount()} there (mana regenerates when it is a multiple of 10):
 * {@link #pulseClock};</li>
 * <li>H3, the value of {@code Level.getGameTime()} in {@code PlayerRecasts.tick(int)} (recast windows advance when it
 * is a multiple of 2): {@link #recastClock}.</li>
 * </ul>
 *
 * <p><b>Ordinary pass</b> (rule I3: Iron's own call, no driven step in progress). If the switch is on and the level has
 * an active field, every {@link ServerPlayer} of the pass is marked as driven for the current server tick and left out
 * of it. The mark is the single source of truth for that tick: a marked player is advanced by the driven steps below,
 * an unmarked one by Iron's own pass, whatever order the two mods' level-tick listeners run in.
 *
 * <p><b>Driven step</b> (rule I4). At the start of each living step of a player marked for the current tick
 * ({@code PlayerTickEvent.Pre}, fired at the head of every {@code Player.tick()}), the player's two magic clocks are
 * incremented and the manager's {@code tick(level)} is run with H1 returning only that player, H2 returning its pulse
 * clock and H3 its recast clock: mana regenerates every 10th magic step and recast windows advance every 2nd, at every
 * rate.
 *
 * <p><b>Clocks</b> (review round 1, fix 2). When a player is marked for server tick T and was not marked for T - 1 (its
 * first mark, or after a gap), its pulse clock is set to T - 1 and its recast clock to the level's game time at that
 * ordinary pass minus 1; when it was marked for T - 1 both are left as they are. So a player taking one step per tick
 * reads exactly the server tick count and the game time Iron's own pass would read, and nothing changes for it except
 * where in the tick its magic runs (a field switched on or off elsewhere in the level does not shift its mana pulse or
 * recast phase). A player in a fast field runs ahead by its extra steps, one in a slow field falls behind; after a gap
 * the clocks start again from the server's.
 *
 * <p><b>Teleports</b> (review round 1, fix 1). A driven step runs inside the position wrapper of the living step
 * ({@code resetPosition()}, the step, {@code absMoveTo(firstGood)}). A teleport made by a spell inside it
 * ({@code ServerGamePacketListenerImpl.teleport} moves the player and increments {@code awaitingTeleport} but does not
 * update {@code firstGood}) would be put back by the wrapper. So when the connection's {@code awaitingTeleport} changed
 * during the call and the player is still in the same level, {@code resetPosition()} makes the destination the
 * wrapper's good position, as it is when Iron's own pass (outside any wrapper) teleports. Ordinary movement in the
 * step is still put back.
 *
 * <p>Server thread only; no synchronisation. Nothing here runs when Iron's Spells is absent: the hooks do not apply
 * and the listener is not registered (GameTests force both through the test-only methods).
 */
public final class IronsBridge {
    public static final String MOD_ID = "irons_spellbooks";

    /** Rule I6: per player, the tick it was last marked for and its two magic clocks. */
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
    private static int h1Calls;
    private static int h2Calls;
    private static int h3Calls;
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
     * H1: the players {@code manager}'s pass over {@code level} advances. During a driven step: only that player.
     * Otherwise (rule I3) {@code original} without the players marked as driven for this tick, or {@code original}
     * itself when nobody is left out.
     */
    public static List<?> playersForPass(Level level, List<?> original, MagicTicker manager) {
        h1Calls++;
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

    /** H2: the server tick count Iron's mana pulse reads; during a driven step, the player's pulse clock. */
    public static int pulseClock(int original) {
        h2Calls++;
        State s = steppingState;
        return s != null ? s.pulseClock : original;
    }

    /** H3: the game time recast windows read; during a driven step, the player's recast clock. */
    public static long recastClock(long original) {
        h3Calls++;
        State s = steppingState;
        return s != null ? s.recastClock : original;
    }

    private static void onPlayerTickPre(PlayerTickEvent.Pre event) {
        // The type test comes first: in single player this event also fires on the client thread for client players,
        // and STATES (a WeakHashMap, whose size check can remove stale entries) must be touched by the server thread only.
        if (!(event.getEntity() instanceof ServerPlayer player) || STATES.isEmpty()) {
            return;
        }
        State state = STATES.get(player);
        if (state == null || state.markTick != player.server.getTickCount() || stepping != null || ticker == null) {
            return;
        }
        state.pulseClock++;
        state.recastClock++;
        drivenSteps++;
        announce(player.server);
        Level before = player.level();
        ServerGamePacketListenerImpl connection = player.connection;
        int awaiting = connection != null
                ? ((ServerGamePacketListenerImplAccessor) connection).localtime$awaitingTeleport()
                : 0;
        stepping = player;
        steppingState = state;
        try {
            ticker.localtime$tick(before);
        } finally {
            stepping = null;
            steppingState = null;
        }
        // Fix 1: a teleport inside the step becomes the wrapper's good position (see the class comment).
        connection = player.connection;
        if (connection != null && player.level() == before
                && ((ServerGamePacketListenerImplAccessor) connection).localtime$awaitingTeleport() != awaiting) {
            connection.resetPosition();
        }
    }

    /** Rule I8: one line per server session, at the first driven step. */
    private static void announce(MinecraftServer server) {
        if (announcedFor.get() != server) {
            announcedFor = new WeakReference<>(server);
            LocalTime.LOGGER.info("LocalTime: Iron's Spells bridge active: a player's magic in a level with a time field"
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
        h1Calls = 0;
        h2Calls = 0;
        h3Calls = 0;
        drivenSteps = 0;
    }

    public static int h1CallsForTests() {
        return h1Calls;
    }

    public static int h2CallsForTests() {
        return h2Calls;
    }

    public static int h3CallsForTests() {
        return h3Calls;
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
