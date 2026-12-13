package localfieldtime.gametest.support;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a class whose {@link GameTest} methods {@link GameTestRegistrar} registers, in the namespace given here.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface GameTestHolder {
    /** The namespace of the tests, their batches and their structures. */
    String value();
}
