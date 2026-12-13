package localfieldtime.step.entity;

import it.unimi.dsi.fastutil.objects.ObjectIterator;
import it.unimi.dsi.fastutil.objects.Reference2IntMap;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import localfieldtime.LocalFieldTime;
import localfieldtime.field.Field;
import localfieldtime.field.FieldIndex;
import localfieldtime.rate.StepClock;
import localfieldtime.step.LevelStepper;
import localfieldtime.step.RoundScheduler;
import localfieldtime.step.StepLevel;
import localfieldtime.step.player.PlayerDecisions;
import localfieldtime.step.player.PlayerItems;
import localfieldtime.step.player.PlayerRounds;
import localfieldtime.time.OwnTime;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.entity.PartEntity;

/**
 * Steps the entities of one level on their field's clock: makes each covered root group's plan at the snapshot, runs
 * or skips vanilla's per-entity body in round one, applies the dispatch rule at {@code tickNonPassenger} and
 * {@code tickPassenger}, and fills the entities' group of the level's {@link RoundScheduler}. A group carrying one
 * player follows that player's decision; any other group with a player is ordinary. Owned by {@link LevelStepper};
 * server thread only. See ARCHITECTURE.md, section 2.
 */
public final class EntityStepper {
    /** The round of vanilla's entity loop, and of any dispatch outside the extra rounds. */
    private static final int ROUND_ONE = 1;

    private static final byte UNRESOLVED = 0;
    private static final byte COMMITTED = 1;

    /** Normally null; set only by tests. */
    private static LevelStepper.DispatchObserver dispatchObserver;

    /** The plan of one snapshot group for one tick. Pooled. */
    private static final class Plan {
        Entity root;
        /** Previewed steps of this tick. */
        int steps;
        /** Previewed phase after this tick, stored when the plan is committed. */
        int nextPhase;
        byte state;
        /**
         * Non-null for a plan led by the only player of its group: its steps are that player's decision, known when the
         * plan is resolved ({@link #resolvePlayerPlan}); the root stores no phase.
         */
        ServerPlayer player;
        /** The player left the group (or the group changed) after the snapshot or the commit. */
        boolean broken;
    }

    /** Per-tick record of an entity that has a plan (the snapshot root or one of its passengers). Pooled. */
    private static final class Member {
        /** The entity; cleared when the tick ends. */
        Entity entity;
        Plan plan;
        /** The last round in which this entity stepped this tick; 0 if none. */
        int lastRound;
        /** Whether it has its slot in the scheduler's entity group this tick. */
        boolean queued;
        /** Whether this tick's own-time hold ({@code offset -= 1}) has been applied. */
        boolean held;
        /**
         * Non-null for a fast player's slot in the entity group, which runs its level-path work at its place in the
         * entity order. Such a record has no plan and is not in {@link #members}.
         */
        ServerPlayer player;
    }

    private final ServerLevel level;
    private final StepLevel access;
    private final RoundScheduler scheduler;
    private final RoundScheduler.Group<Member> entities;
    private final PlayerRounds players;

    /** Phase (1 to 3) of each root entity inside a field; absent means 0. Never saved. */
    private final Reference2IntOpenHashMap<Entity> phases = new Reference2IntOpenHashMap<>();
    /** This tick's member record of each entity with a plan. Sparse; cleared every tick. */
    private final Reference2ObjectOpenHashMap<Entity, Member> members = new Reference2ObjectOpenHashMap<>();
    private final ArrayList<Plan> planPool = new ArrayList<>();
    private int planCount;
    private final ArrayList<Member> memberPool = new ArrayList<>();
    private int memberCount;
    private final Consumer<Entity> roundOne = this::roundOne;
    private final Consumer<Entity> snapshotRoot = this::snapshotRoot;

    private FieldIndex index = FieldIndex.EMPTY;
    /** Vanilla's per-entity body of this tick's entity loop (captures this tick's profiler and tick-rate manager). */
    private Consumer<Entity> vanillaBody;

    /** Steps allowed in rounds 2 and up, this tick (reset when the next tick begins). */
    private int extraDispatches;

    /** Adds the entities' phase group to {@code scheduler}; {@link LevelStepper} calls it at the group's place. */
    public EntityStepper(ServerLevel level, RoundScheduler scheduler, PlayerRounds players) {
        this.level = level;
        this.access = (StepLevel) level;
        this.scheduler = scheduler;
        this.players = players;
        this.entities = scheduler.addGroup("entities", new RoundScheduler.Stepper<>() {
            @Override
            public boolean stillEligible(Member target) {
                return EntityStepper.this.stillEligible(target);
            }

            @Override
            public void step(Member target) {
                EntityStepper.this.extraStep(target);
            }
        });
    }

    /** Sets (or, with {@code null}, removes) the test observer of allowed steps. Server thread only. */
    public static void setDispatchObserver(LevelStepper.DispatchObserver observer) {
        dispatchObserver = observer;
    }

    /** The phase (0 to 3) currently stored for {@code entity}: 0 when it has none. */
    public int phaseOf(Entity entity) {
        return phases.getInt(entity);
    }

    /** Steps allowed in rounds 2 and up in the current (or, between ticks, last) tick. */
    public int extraDispatches() {
        return extraDispatches;
    }

    /** Releases the stored phase of {@code entity}, which has left the level (removal, unload, dimension change). */
    public void forgetPhase(Entity entity) {
        phases.removeInt(entity);
    }

    /**
     * The body of {@link LevelStepper#addPlayer}: {@code player}'s slot in the players' group and, unless it rides, its
     * slot in the entities' group.
     */
    public void addPlayer(ServerPlayer player, int steps) {
        if (player.isPassenger()) {
            // A riding player's level-path work runs at its place among its group's passengers, from its root's
            // dispatch (mayStepPassenger), not from a slot of its own.
            players.add(player, steps);
            return;
        }
        Member slot = newRecord();
        slot.entity = player;
        slot.plan = null;
        slot.lastRound = 0;
        slot.queued = true;
        slot.player = player;
        players.add(player, steps);
        entities.add(slot, steps);
    }

    /**
     * Starts the entities' part of the tick: forgets the last tick's plans, walks the tick list for this tick's plans
     * and drops stale phases. Called from {@link LevelStepper}'s begin, after the scheduler was cleared.
     */
    public void begin(FieldIndex index) {
        this.index = index;
        resetTick();
        vanillaBody = null;
        extraDispatches = 0;
        // While the game is not running normally (/tick freeze) no plan is made, so every entity is exactly vanilla
        // for this tick and nothing can commit a clock or take a slot.
        boolean planned = level.tickRateManager().runsNormally();
        if (planned) {
            try {
                access.localfieldtime$forEachInTickList(snapshotRoot);
            } catch (UnsupportedOperationException e) {
                // The tick list is being iterated: the snapshot was started from inside an entity loop, which the
                // LevelTickEvent.Pre hook rules out. Without a plan every entity is ordinary this tick.
                resetTick();
                planned = false;
                LocalFieldTime.LOGGER.error(
                        "Local Field Time: level tick began inside the entity loop; no field applies this tick", e);
            }
        }
        dropStalePhases(planned);
    }

    /** Called by {@link LevelStepper#runExtraRounds()} at the end of the tick: forgets this tick's plans. */
    public void endTick() {
        vanillaBody = null;
        resetTick();
    }

    /** Forgets this tick's plans and members; pooled records drop their entity references. */
    private void resetTick() {
        if (memberCount == 0 && planCount == 0) {
            return;
        }
        members.clear();
        for (int i = 0; i < planCount; i++) {
            Plan p = planPool.get(i);
            p.root = null;
            p.player = null;
        }
        planCount = 0;
        for (int i = 0; i < memberCount; i++) {
            Member m = memberPool.get(i);
            m.plan = null;
            m.entity = null;
            m.player = null;
        }
        memberCount = 0;
    }

    /**
     * The snapshot of one tick-list entity: a covered root makes a plan for its whole group, with steps previewed from
     * its stored phase. The preview changes nothing; the phase is committed only when vanilla really dispatches the
     * root.
     */
    private void snapshotRoot(Entity entity) {
        if (entity.isPassenger() || entity.isRemoved() || entity instanceof Player || entity instanceof PartEntity<?>) {
            return;
        }
        ServerPlayer leader = null;
        if (entity.isVehicle() && hasPlayerPassenger(entity)) {
            // A group with exactly one player follows its decision; any other group with a player is ordinary.
            leader = PlayerDecisions.soloRiderOf(entity);
            if (leader == null) {
                return;
            }
        }
        Field field = index.resolve(entity.getX(), entity.getY(), entity.getZ());
        if (field == null) {
            return; // ordinary: no plan
        }
        Plan plan = planCount < planPool.size() ? planPool.get(planCount) : addPlan();
        planCount++;
        plan.root = entity;
        plan.player = leader;
        plan.broken = false;
        plan.state = UNRESOLVED;
        if (leader == null) {
            int rate = field.rateQuarters();
            int phase = phases.getInt(entity);
            plan.steps = StepClock.steps(phase, rate);
            plan.nextPhase = StepClock.nextPhase(phase, rate);
        } else {
            // The player's decision (PlayerStepper.beginTick makes it right after this walk, from the same field at
            // this root's feet) replaces this when the plan is resolved. Until then one step.
            plan.steps = 1;
            plan.nextPhase = 0;
        }
        addMember(entity, plan);
        if (entity.isVehicle()) {
            addPassengers(entity, plan);
        }
    }

    private Plan addPlan() {
        Plan p = new Plan();
        planPool.add(p);
        return p;
    }

    /** A pooled per-tick record, cleared by {@link #resetTick}. */
    private Member newRecord() {
        Member m;
        if (memberCount < memberPool.size()) {
            m = memberPool.get(memberCount);
        } else {
            m = new Member();
            memberPool.add(m);
        }
        memberCount++;
        return m;
    }

    private void addMember(Entity entity, Plan plan) {
        Member m = newRecord();
        m.player = null;
        m.entity = entity;
        m.plan = plan;
        m.lastRound = 0;
        m.queued = false;
        m.held = false;
        members.put(entity, m);
    }

    private void addPassengers(Entity vehicle, Plan plan) {
        List<Entity> passengers = vehicle.getPassengers();
        for (int i = 0, n = passengers.size(); i < n; i++) {
            Entity p = passengers.get(i);
            addMember(p, plan);
            if (p.isVehicle()) {
                addPassengers(p, plan);
            }
        }
    }

    /**
     * Keeps a stored phase only for a covered root without a player in its group, not removed and in this level. A
     * parked root outside the tick list keeps its phase without accruing; without plans (a freeze) every entity is
     * checked directly, so phases survive a freeze unchanged.
     */
    private void dropStalePhases(boolean planned) {
        if (phases.isEmpty()) {
            return;
        }
        ObjectIterator<Reference2IntMap.Entry<Entity>> it = phases.reference2IntEntrySet().fastIterator();
        while (it.hasNext()) {
            Entity e = it.next().getKey();
            boolean keep;
            Member m = planned ? members.get(e) : null;
            if (m != null) {
                keep = m.plan.root == e && m.plan.player == null; // a player group's clock is its player's
            } else if (e.isRemoved() || e.level() != level || (planned && access.localfieldtime$isInTickList(e))) {
                keep = false; // a tick-list entity without its own plan is a passenger, uncovered or with a player
            } else {
                keep = !e.isPassenger()
                        && !(e.isVehicle() && hasPlayerPassenger(e))
                        && index.resolve(e.getX(), e.getY(), e.getZ()) != null;
            }
            if (!keep) {
                it.remove();
            }
        }
    }

    /**
     * Called by the mixin with the consumer vanilla is about to pass to {@code EntityTickList.forEach}; returns the
     * consumer to pass instead.
     */
    public Consumer<Entity> wrapEntityLoop(Consumer<Entity> vanilla) {
        if (scheduler.isRunning()) {
            return vanilla; // never re-enter the planner from inside a step
        }
        vanillaBody = vanilla;
        return roundOne;
    }

    /**
     * Round one: runs vanilla's own per-entity body for one entity vanilla visits, or skips it (only the discard rule),
     * and gives entities with two or more steps their slot. Records no step: the dispatch rule does that.
     */
    private void roundOne(Entity entity) {
        Consumer<Entity> vanilla = vanillaBody;
        if (scheduler.isRunning() || entity.isRemoved() || entity instanceof PartEntity<?>) {
            vanilla.accept(entity); // vanilla does nothing for these; part entities are never ticked by this loop
            return;
        }
        Member m = members.get(entity);
        if (m != null && m.plan.player != null && level.tickRateManager().runsNormally()) {
            roundOnePlayerGroup(entity, m, vanilla);
            return;
        }
        if (m == null || !level.tickRateManager().runsNormally() || ordinaryNow(entity, m)) {
            // No plan, frozen after the snapshot, or its own snapshot group now carries a player: vanilla's body,
            // which the dispatch rule limits; nothing is committed or queued here.
            vanilla.accept(entity);
            return;
        }
        Plan plan = m.plan;
        if (plan.steps == 0) {
            if (isRiding(entity) || plan.root != entity) {
                hold(m);
                skipStep(entity);
            } else if (eligible(entity)) {
                if (plan.state == UNRESOLVED) {
                    commit(plan); // vanilla would dispatch it now: its zero is consumed without any callback
                }
                hold(m);
                skipStep(entity);
            } else {
                vanilla.accept(entity); // vanilla's policy for a frozen or out-of-range entity; nothing committed
            }
            return;
        }
        queue(m);
        if (!isRiding(entity) && m.lastRound >= ROUND_ONE) {
            // Already stepped in round one (as a rider, before it was dismounted): no second despawn check.
            skipStep(entity);
            return;
        }
        vanilla.accept(entity);
    }

    /**
     * Round one for a member of a plan led by a player. The first visit of any member resolves the plan, before the
     * root's vanilla tick; on a 0-step tick every member is skipped. The player gets no slot: its level-path work runs
     * at its passenger place.
     */
    private void roundOnePlayerGroup(Entity entity, Member m, Consumer<Entity> vanilla) {
        Plan plan = m.plan;
        resolvePlayerPlan(plan);
        if (plan.steps == 0) {
            hold(m);
            skipStep(entity);
            return;
        }
        if (entity != plan.player) {
            queue(m);
        }
        if (!isRiding(entity) && m.lastRound >= ROUND_ONE) {
            skipStep(entity); // already stepped in round one (as a rider, before it was dismounted)
            return;
        }
        vanilla.accept(entity);
    }

    /**
     * Resolves a plan led by a player, once: if the player still rides the root, its decision is committed now and
     * becomes the plan's steps; otherwise the group is ordinary this tick (one step) and the decision is left alone.
     */
    private void resolvePlayerPlan(Plan plan) {
        if (plan.state != UNRESOLVED) {
            return;
        }
        plan.state = COMMITTED;
        ServerPlayer p = plan.player;
        if (!plan.root.isRemoved() && p.level() == level && p.getRootVehicle() == plan.root) {
            plan.steps = PlayerDecisions.useGroupDecision(p);
        } else {
            plan.steps = 1;
            plan.broken = true;
        }
    }

    /**
     * Whether {@code plan}'s player group is still as committed, for a step in rounds 2 and up. The first failure is
     * final for the tick and stops all the player's remaining items of the tick, living steps and level-path work
     * alike; vanilla's own {@code Player.tick()} call still runs if no living step has run yet.
     */
    private boolean groupIntact(Plan plan) {
        if (plan.broken || plan.state == UNRESOLVED) {
            return false;
        }
        Entity root = plan.root;
        boolean ok = !root.isRemoved()
                && root.level() == level
                && !(root instanceof LivingEntity living && living.isDeadOrDying())
                && PlayerDecisions.ridesAsCommitted(plan.player, root, level);
        if (!ok) {
            plan.broken = true;
            PlayerDecisions.stopItems(plan.player);
        }
        return ok;
    }

    /** Gives {@code m}'s entity its slot for rounds 2 and up, once per tick, if its allowance is 2 or more. */
    private void queue(Member m) {
        if (!m.queued && m.plan.steps >= 2) {
            m.queued = true;
            entities.add(m, m.plan.steps);
        }
    }

    /**
     * Round one for an entity that takes no step now: no despawn check and no tick, but vanilla's discard rule (server
     * policy, not simulation) still applies. Peaceful removal is in {@code checkDespawn}, so it waits for the next
     * step.
     */
    private void skipStep(Entity entity) {
        if (access.localfieldtime$shouldDiscard(entity)) {
            entity.discard();
        }
    }

    /**
     * A slow field holds {@code m}'s entity this tick: its own-time offset goes down by one, once per tick, so its own
     * time stands still. Players are not adjusted.
     */
    private static void hold(Member m) {
        if (!m.held) {
            m.held = true;
            OwnTime.shift(m.entity, -1L);
        }
    }

    /** Commits {@code plan}: stores the previewed next phase of its root. */
    private void commit(Plan plan) {
        plan.state = COMMITTED;
        if (plan.nextPhase == 0) {
            phases.removeInt(plan.root);
        } else {
            phases.put(plan.root, plan.nextPhase);
        }
    }

    /** Whether {@code entity} rides a vehicle that vanilla's loop treats as valid (its body returns for it). */
    private static boolean isRiding(Entity entity) {
        Entity vehicle = entity.getVehicle();
        return vehicle != null && !vehicle.isRemoved() && vehicle.hasPassenger(entity);
    }

    /**
     * Whether {@code entity} is ordinary now: a player has boarded its own snapshot group, which then takes one step as
     * a whole.
     */
    private static boolean ordinaryNow(Entity entity, Member m) {
        Entity root = entity.getRootVehicle();
        return root == m.plan.root && root.isVehicle() && hasPlayerPassenger(root);
    }

    /** Whether the group whose root vehicle is {@code root} carries a player: the root is one, or one rides it. */
    private static boolean carriesPlayer(Entity root) {
        return root instanceof Player || (root.isVehicle() && hasPlayerPassenger(root));
    }

    /** Whether vanilla's loop would really tick the root group {@code root} now, and it carries no player. */
    private boolean eligible(Entity root) {
        return eligibleIgnoringPlayers(root)
                && !(root.isVehicle() && hasPlayerPassenger(root));
    }

    /** {@link #eligible} without the player check: for the root of a plan led by a player. */
    private boolean eligibleIgnoringPlayers(Entity root) {
        return !root.isRemoved()
                && root.level() == level
                && !root.isPassenger()
                && !(root instanceof Player)
                && access.localfieldtime$isInTickList(root)
                && !level.tickRateManager().isEntityFrozen(root)
                // The same chunk-ticket lookup vanilla's loop uses; it never loads a chunk.
                && level.getChunkSource().chunkMap.getDistanceManager()
                        .inEntityTickingRange(root.chunkPosition().toLong());
    }

    /** Whether a passenger at any depth below {@code vehicle} is a player. */
    private static boolean hasPlayerPassenger(Entity vehicle) {
        List<Entity> passengers = vehicle.getPassengers();
        for (int i = 0, n = passengers.size(); i < n; i++) {
            Entity p = passengers.get(i);
            if (p instanceof Player || (p.isVehicle() && hasPlayerPassenger(p))) {
                return true;
            }
        }
        return false;
    }

    /** The round of a dispatch happening now: the running extra round, otherwise round one. */
    private int currentRound() {
        int r = scheduler.currentRound();
        return r == RoundScheduler.NOT_RUNNING ? ROUND_ONE : r;
    }

    /**
     * Whether {@code entity} may take a step now as a root, from the head of {@code tickNonPassenger}; false cancels
     * the call and so also withholds its riders. True records the step in the current round.
     */
    public boolean mayTickNonPassenger(Entity entity) {
        return mayDispatch(entity);
    }

    /**
     * Whether {@code passenger} may take a step now as a rider of {@code vehicle}, from the head of
     * {@code tickPassenger}; false cancels the call and so also withholds its own riders.
     */
    public boolean mayStepPassenger(Entity vehicle, Entity passenger) {
        if (passenger.isRemoved() || passenger.getVehicle() != vehicle
                || !(passenger instanceof Player || access.localfieldtime$isInTickList(passenger))) {
            return true; // vanilla does not tick it (it stops riding, or does nothing): leave that to vanilla
        }
        int round = currentRound();
        if (round != ROUND_ONE && passenger instanceof ServerPlayer player) {
            Member m = members.get(player);
            if (m != null && m.plan.player == player) {
                // Never the player's rideTick again (ServerPlayer.tick runs once per server tick, as in vanilla); at
                // its place among the passengers: its level-path work, then vanilla's seating of it on its vehicle.
                if (mayDispatch(player)) {
                    PlayerItems.stepRidingPlayer(player, vehicle, level, round);
                }
                return false;
            }
        }
        return mayDispatch(passenger);
    }

    /**
     * The dispatch rule, shared by the root and the passenger dispatch: an entity steps at most once per round and
     * never beyond its snapshot allowance. It applies to every caller while this tick's plans exist.
     */
    private boolean mayDispatch(Entity e) {
        int round = currentRound();
        Member m = members.get(e);
        if (m == null) {
            if (round != ROUND_ONE) {
                return false; // no plan: vanilla in round one, never in rounds 2 and up
            }
            observe(e, ROUND_ONE);
            return true;
        }
        Plan plan = m.plan;
        int cap; // the highest round in which e may step now
        if (!level.tickRateManager().runsNormally()) {
            cap = ROUND_ONE; // frozen after the snapshot: ordinary, nothing committed
        } else if (plan.player != null) {
            // A plan led by a player. Round one: resolved now at the latest (another caller may dispatch before
            // vanilla's loop visits a member), then at most one step, none on a 0-step tick. Rounds 2 and up: only
            // while the group is intact, and not for a member now in another group that carries a player.
            if (round == ROUND_ONE) {
                resolvePlayerPlan(plan);
                cap = Math.min(plan.steps, ROUND_ONE);
            } else {
                if (!groupIntact(plan)) {
                    return false;
                }
                Entity root = e.getRootVehicle();
                if (root != plan.root && carriesPlayer(root)) {
                    return false;
                }
                cap = plan.steps;
            }
        } else {
            Entity root = e.getRootVehicle();
            if (carriesPlayer(root)) {
                // Its current group carries a player: nothing committed, never a step in rounds 2 and up.
                if (round != ROUND_ONE) {
                    return false;
                }
                // Round one: its own snapshot group is ordinary; anywhere else it keeps its snapshot cap (0 or 1).
                cap = root == plan.root ? ROUND_ONE : Math.min(plan.steps, ROUND_ONE);
            } else {
                if (plan.root == e && plan.state == UNRESOLVED) {
                    commit(plan); // the clock advances only when vanilla really dispatches the plan's root
                }
                cap = plan.steps;
            }
        }
        if (cap == 0 && round == ROUND_ONE) {
            hold(m); // a slow field holds it this tick (its allowance is 0)
        }
        if (cap < round || m.lastRound >= round) {
            return false;
        }
        if (m.lastRound != 0) {
            OwnTime.shift(e, 1L); // own time +1 before each step after the first of this tick
        }
        m.lastRound = round;
        if (round != ROUND_ONE) {
            extraDispatches++;
        }
        observe(e, round);
        return true;
    }

    private static void observe(Entity e, int round) {
        LevelStepper.DispatchObserver o = dispatchObserver;
        if (o != null) {
            o.dispatched(e, round);
        }
    }

    /**
     * The recheck before each extra round of a slot: false drops the slot for the rest of the tick, so only permanent
     * reasons answer false. Whether it steps this round is left to {@link #extraStep} and the dispatch rule.
     */
    private boolean stillEligible(Member m) {
        if (m.player != null) {
            // A fast player's level-path work of this round, checked against its committed decision.
            return PlayerItems.itemDue(m.player, level, currentRound(), false);
        }
        Entity entity = m.entity;
        return entity != null
                && m.plan.steps >= currentRound()
                && !entity.isRemoved()
                && entity.level() == level;
    }

    /** One entity's slot in an extra round. Records nothing; may do nothing; the slot is kept either way. */
    private void extraStep(Member m) {
        if (m.player != null) {
            PlayerItems.runItem(m.player, level, currentRound(), false); // level-path work at the player's place
            return;
        }
        Entity entity = m.entity;
        if (m.plan.player != null) {
            extraStepInPlayerGroup(m);
            return;
        }
        if (!level.tickRateManager().runsNormally() || carriesPlayer(entity.getRootVehicle())) {
            return; // frozen after the snapshot, or its group carries a player: no step in rounds 2 and up
        }
        if (isRiding(entity)) {
            // As vanilla's loop does for a passenger: its despawn check; vanilla's body returns at the vehicle check.
            // Its step, if any, comes from its vehicle through tickPassenger. If a callback makes it a root, vanilla's
            // root dispatch reaches the dispatch rule.
            if (access.localfieldtime$isInTickList(entity)) {
                vanillaBody.accept(entity);
            }
            return;
        }
        if (m.lastRound >= currentRound()) {
            return; // already stepped in this round, as a rider
        }
        if (eligible(entity)) {
            vanillaBody.accept(entity); // the step is claimed, or refused, at vanilla's dispatch
        }
    }

    /**
     * The extra-round slot of a member of a plan led by a player: as {@link #extraStep}, but nothing once the group is
     * broken, and the root's player check is skipped.
     */
    private void extraStepInPlayerGroup(Member m) {
        Entity entity = m.entity;
        if (!level.tickRateManager().runsNormally() || !groupIntact(m.plan)) {
            return;
        }
        Entity root = entity.getRootVehicle();
        if (root != m.plan.root && carriesPlayer(root)) {
            return;
        }
        if (isRiding(entity)) {
            if (access.localfieldtime$isInTickList(entity)) {
                vanillaBody.accept(entity);
            }
            return;
        }
        if (m.lastRound >= currentRound()) {
            return;
        }
        if (eligibleIgnoringPlayers(entity)) {
            vanillaBody.accept(entity);
        }
    }
}
