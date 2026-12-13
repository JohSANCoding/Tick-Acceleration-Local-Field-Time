package localfieldtime.gametest.support;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * States that a holder's templates are named as given, without a class-name prefix. {@link GameTestRegistrar} accepts
 * only {@code false}: every test uses a structure named in its {@link GameTest#template()} directly.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface PrefixGameTestTemplate {
    /** Whether the template name is prefixed with the class name. */
    boolean value() default true;
}
