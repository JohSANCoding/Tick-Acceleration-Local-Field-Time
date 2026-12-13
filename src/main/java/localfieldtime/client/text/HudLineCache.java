package localfieldtime.client.text;

import java.util.Objects;
import java.util.function.Function;

/** Keeps the rendered form of the last {@link HudLine}, so it is rebuilt only when the line's value changes. Pure. */
public final class HudLineCache<T> {
    private final Function<HudLine, T> render;
    private HudLine line;
    private T rendered;

    public HudLineCache(Function<HudLine, T> render) {
        this.render = Objects.requireNonNull(render, "render");
    }

    /** The rendered form of {@code next}, reused if it equals the previous line; {@code null} clears the cache. */
    public T update(HudLine next) {
        if (next == null) {
            clear();
            return null;
        }
        if (!next.equals(line)) {
            rendered = render.apply(next);
            line = next;
        }
        return rendered;
    }

    public HudLine line() {
        return line;
    }

    public T rendered() {
        return rendered;
    }

    /** Forgets the line (HUD line turned off, login, logout, respawn, dimension change). */
    public void clear() {
        line = null;
        rendered = null;
    }
}
