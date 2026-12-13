package localtime.client.text;

import java.util.Objects;
import java.util.function.Function;

/**
 * Keeps the rendered form of the last {@link HudLine}, so it is rebuilt only when what the line shows changes: its
 * kind, the displayed rate, the radius or the overridden own rate (all part of the line's value). Pure; the game's
 * instance renders to a text component.
 *
 * @param <T> the rendered form
 */
public final class HudLineCache<T> {
    private final Function<HudLine, T> render;
    private HudLine line;
    private T rendered;

    public HudLineCache(Function<HudLine, T> render) {
        this.render = Objects.requireNonNull(render, "render");
    }

    /**
     * The rendered form of {@code next}, reusing the previous one if {@code next} equals the previous line;
     * {@code null} (and the cache cleared) when {@code next} is {@code null}.
     */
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

    /** The line last given to {@link #update}, or {@code null}. */
    public HudLine line() {
        return line;
    }

    /** The rendered form of {@link #line()}, or {@code null}. */
    public T rendered() {
        return rendered;
    }

    /** Forgets the line (showHud off, login, logout, respawn, dimension change). */
    public void clear() {
        line = null;
        rendered = null;
    }
}
