package localfieldtime.gametest.support;

import java.lang.reflect.Field;

/**
 * Test-only access to private fields of game classes that have no getter or setter (Mojang names at run time in this
 * development environment). A missing or inaccessible field is an {@link IllegalStateException} naming it.
 */
public final class Reflect {
    private Reflect() {
    }

    /** The declared field {@code owner.name}, made accessible. */
    public static Field field(Class<?> owner, String name) {
        try {
            Field f = owner.getDeclaredField(name);
            f.setAccessible(true);
            return f;
        } catch (ReflectiveOperationException e) {
            throw failure(owner, name, e);
        }
    }

    public static Object get(Object target, Class<?> owner, String name) {
        try {
            return field(owner, name).get(target);
        } catch (ReflectiveOperationException e) {
            throw failure(owner, name, e);
        }
    }

    public static long getLong(Object target, Class<?> owner, String name) {
        try {
            return field(owner, name).getLong(target);
        } catch (ReflectiveOperationException e) {
            throw failure(owner, name, e);
        }
    }

    public static int getInt(Object target, Class<?> owner, String name) {
        try {
            return field(owner, name).getInt(target);
        } catch (ReflectiveOperationException e) {
            throw failure(owner, name, e);
        }
    }

    public static void setInt(Object target, Class<?> owner, String name, int value) {
        try {
            field(owner, name).setInt(target, value);
        } catch (ReflectiveOperationException e) {
            throw failure(owner, name, e);
        }
    }

    public static float getFloat(Object target, Class<?> owner, String name) {
        try {
            return field(owner, name).getFloat(target);
        } catch (ReflectiveOperationException e) {
            throw failure(owner, name, e);
        }
    }

    public static void setFloat(Object target, Class<?> owner, String name, float value) {
        try {
            field(owner, name).setFloat(target, value);
        } catch (ReflectiveOperationException e) {
            throw failure(owner, name, e);
        }
    }

    private static IllegalStateException failure(Class<?> owner, String name, ReflectiveOperationException e) {
        return new IllegalStateException("cannot access " + owner.getSimpleName() + "." + name, e);
    }
}
