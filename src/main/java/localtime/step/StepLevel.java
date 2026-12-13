package localtime.step;

import java.util.function.Consumer;
import net.minecraft.world.entity.Entity;

/**
 * Implemented by every {@code ServerLevel} through {@code localtime.mixin.level.ServerLevelMixin}. Gives the bridge
 * ({@link LevelStepper}) its per-level slot and read-only views of vanilla state that are not public.
 *
 * <p>Method names carry the {@code localtime$} prefix so they cannot collide with vanilla or other mods.
 */
public interface StepLevel {
    /** This level's stepper, or {@code null} while no field is active in the level (the vanilla path runs untouched). */
    LevelStepper localtime$stepper();

    void localtime$setStepper(LevelStepper stepper);

    /** Vanilla's private {@code ServerLevel.shouldDiscardEntity}: animals while spawn-animals is off, NPCs likewise. */
    boolean localtime$shouldDiscard(Entity entity);

    /** Whether {@code entity} is in this level's entity tick list (the list vanilla's entity loop visits). */
    boolean localtime$isInTickList(Entity entity);

    /**
     * Calls {@code action} for every entity in this level's entity tick list, in vanilla's iteration order. Must not be
     * called while vanilla's entity loop is iterating the list (the list supports one iteration at a time).
     */
    void localtime$forEachInTickList(Consumer<Entity> action);
}
