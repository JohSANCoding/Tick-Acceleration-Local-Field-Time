package localfieldtime.gametest.support;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a public static {@code void (GameTestHelper)} method of a {@link GameTestHolder} class as a GameTest.
 * {@link GameTestRegistrar} turns it into a registered test function, environment and test instance.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface GameTest {
    /** The structure path, in the holder's namespace. */
    String template();

    /** The batch the test runs in; empty means a batch of its own, named after the test. */
    String batch() default "";

    /** Ticks the test may take before it fails with a timeout. */
    int timeoutTicks() default 100;

    /** Ticks between placing the structure and running the test function. */
    int setupTicks() default 0;

    /** Whether a failure of this test fails the run. */
    boolean required() default true;
}
