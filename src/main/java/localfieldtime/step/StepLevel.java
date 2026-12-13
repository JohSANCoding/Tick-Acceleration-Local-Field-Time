package localfieldtime.step;

import java.util.function.Consumer;
import net.minecraft.world.entity.Entity;

/**
 * Implemented by every {@code ServerLevel} through {@code ServerLevelMixin}: the level's {@link LevelStepper} slot and
 * read-only views of vanilla state that is not public.
 */
public interface StepLevel {
    /** This level's stepper, or {@code null} while no field is active in the level (vanilla runs untouched). */
    LevelStepper localfieldtime$stepper();

    void localfieldtime$setStepper(LevelStepper stepper);

    /** Vanilla's private {@code ServerLevel.shouldDiscardEntity}: animals while spawn-animals is off, NPCs likewise. */
    boolean localfieldtime$shouldDiscard(Entity entity);

    /** Whether {@code entity} is in this level's entity tick list (the list vanilla's entity loop visits). */
    boolean localfieldtime$isInTickList(Entity entity);

    /**
     * Calls {@code action} for every entity in this level's entity tick list, in vanilla's iteration order. Must not be
     * called while vanilla's entity loop is iterating the list (the list supports one iteration at a time).
     */
    void localfieldtime$forEachInTickList(Consumer<Entity> action);
}
