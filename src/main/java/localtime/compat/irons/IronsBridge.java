package localtime.compat.irons;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import localtime.LocalTime;
import localtime.config.ServerConfig;
import localtime.field.FieldManager;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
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
 * ({@code PlayerTickEvent.Pre}, fired at the head of every {@code Player.tick()}), the player's magic step counter
 * {@code c} is incremented and the manager's {@code tick(level)} is run with H1 returning only that player and H2 and
 * H3 returning {@code c}: mana regenerates every 10th magic step and recast windows advance every 2nd, at every rate.
 *
 * <p>Server thread only; no synchronisation. Nothing here runs when Iron's Spells is absent: the hooks do not apply
 * and the listener is not registered (GameTests force both through the test-only methods).
 */
public final class IronsBridge {
    public static final String MOD_ID = "irons_spellbooks";

    /** Rule I6: per player, the tick it was last marked for and its magic step counter. */
    private static final class State {
        int markTick = Integer.MIN_VALUE;
        int steps;
    }

    private static final Map<ServerPlayer, State> STATES = new WeakHashMap<>();
    /** Whether Iron's Spells is loaded (or a test says so). */
    private static boolean present;
    private static boolean listenerRegistered;
    /** The manager of the last ordinary pass that marked a player. */
    private static MagicTicker ticker;
    /** The player of the driven step in progress, or null. */
    private static ServerPlayer stepping;
    private static int steppingCount;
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
                STATES.computeIfAbsent(player, p -> new State()).markTick = tick;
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

    /** H2: the server tick count Iron's mana pulse reads; during a driven step, the player's magic step counter. */
    public static int pulseClock(int original) {
        h2Calls++;
        return stepping != null ? steppingCount : original;
    }

    /** H3: the game time recast windows read; during a driven step, the player's magic step counter. */
    public static long recastClock(long original) {
        h3Calls++;
        return stepping != null ? steppingCount : original;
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
        state.steps++;
        drivenSteps++;
        announce(player.server);
        stepping = player;
        steppingCount = state.steps;
        try {
            ticker.localtime$tick(player.level());
        } finally {
            stepping = null;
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
