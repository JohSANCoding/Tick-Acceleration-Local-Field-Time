package localtime.client.text;

import java.util.Objects;
import java.util.UUID;
import localtime.field.Field;

/**
 * Chooses the status line shown above the hotbar (Local-Time.md, page 2, "Feedback": "FAST 4× · 8 m" or
 * "SLOW ¼× · 8 m"; "Show the effective rate if another field wins"). Pure.
 *
 * <p>The line describes the field that governs the local player's position, which may be another player's:
 * <ul>
 *   <li>{@link Kind#OWN}: the local player's own field governs (or the own field is on and the field list has not
 *       caught up yet; then the own rate and the server's radius are shown).</li>
 *   <li>{@link Kind#OTHER}: another player's field governs and the own field is off.</li>
 *   <li>{@link Kind#OVERRIDDEN}: the own field is on but another player's field governs; the own rate is named too.</li>
 * </ul>
 * No line when no field governs and the own field is off.
 *
 * @param kind        which case applies
 * @param fast        whether the shown rate is above normal speed
 * @param message     the translation key and arguments: rate, radius and, for {@link Kind#OVERRIDDEN}, the own rate
 */
public record HudLine(Kind kind, boolean fast, Message message) {
    public enum Kind { OWN, OTHER, OVERRIDDEN }

    public HudLine {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(message, "message");
    }

    /**
     * @param me             the local player's UUID
     * @param ownActive      whether the server reports the local player's own field as on
     * @param ownRate        the own field's rate in quarter-steps (ignored when off)
     * @param serverRadius   the server's field radius in blocks, or 0 if unknown
     * @param governing      the field governing the local player's position, or {@code null}
     * @return the line to show, or {@code null} for none
     */
    public static HudLine of(UUID me, boolean ownActive, int ownRate, int serverRadius, Field governing) {
        Objects.requireNonNull(me, "me");
        if (governing != null && me.equals(governing.owner())) {
            if (!ownActive) {
                // The server's reply turning the field off is newer than the field list; the list follows within a
                // server tick. Show nothing rather than a field the server has already turned off.
                return null;
            }
            // A reply changing the rate can likewise be newer than the list: the own state wins.
            return own(ownRate, RateText.number(governing.radius()));
        }
        if (governing != null) {
            int rate = governing.rateQuarters();
            boolean fast = RateText.isFast(rate);
            String radius = RateText.number(governing.radius());
            if (ownActive) {
                return new HudLine(Kind.OVERRIDDEN, fast, Message.of(
                        fast ? "localtime.hud.overridden.fast" : "localtime.hud.overridden.slow",
                        RateText.multiplier(rate), radius, RateText.multiplier(ownRate)));
            }
            return new HudLine(Kind.OTHER, fast, Message.of(
                    fast ? "localtime.hud.other.fast" : "localtime.hud.other.slow", RateText.multiplier(rate), radius));
        }
        if (ownActive && serverRadius > 0) {
            return own(ownRate, Integer.toString(serverRadius));
        }
        return null;
    }

    private static HudLine own(int rate, String radius) {
        boolean fast = RateText.isFast(rate);
        return new HudLine(Kind.OWN, fast, Message.of(
                fast ? "localtime.hud.own.fast" : "localtime.hud.own.slow", RateText.multiplier(rate), radius));
    }
}
