package localtime.client.text;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import localtime.field.Field;
import localtime.field.FieldOverlap;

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
     * The line for the local player at ({@code x, y, z}), the feet of its root vehicle, resolving overlap against the
     * view the server will have once the own state reported here has reached the field list.
     *
     * <p>The own state (from the newer of the last reply and the last field list) can be newer than the list: a reply
     * that turned the field on, off or to another rate arrives before the list that shows it. So the list's own entry
     * is left out, and if the own field is on an own entry is put at ({@code x, y, z}) with the own rate and the
     * server's radius (or, while the settings are unknown, the radius the list's own entry has). The governing field is
     * then the nearest covering one under the shared rule ({@link FieldOverlap#nearestCovering}: nearest centre, then
     * lower UUID in {@link UUID#compareTo} order, so a coincident centre can still beat the own field).
     *
     * @param me           the local player's UUID
     * @param ownActive    whether the own field is on, per the newer of reply and list
     * @param ownRate      the own field's rate in quarter-steps (ignored when off)
     * @param serverRadius the server's field radius in blocks, or 0 if unknown
     * @param fields       the received fields, located at their owners; may contain a stale own entry
     * @return the line to show, or {@code null} for none
     */
    public static HudLine resolve(UUID me, boolean ownActive, int ownRate, int serverRadius, List<Field> fields,
            double x, double y, double z) {
        Objects.requireNonNull(me, "me");
        Objects.requireNonNull(fields, "fields");
        if (!ownActive && fields.isEmpty()) {
            return null;
        }
        List<Field> view = new ArrayList<>(fields.size() + 1);
        double listedOwnRadius = 0.0;
        for (int i = 0, n = fields.size(); i < n; i++) {
            Field f = fields.get(i);
            if (me.equals(f.owner())) {
                listedOwnRadius = f.radius();
            } else {
                view.add(f);
            }
        }
        double ownRadius = serverRadius > 0 ? serverRadius : listedOwnRadius;
        if (ownActive && ownRate > 0 && ownRadius > 0.0 && Double.isFinite(x) && Double.isFinite(y)
                && Double.isFinite(z)) {
            view.add(new Field(me, x, y, z, ownRadius, ownRate));
        }
        return of(me, ownActive, ownRate, serverRadius, FieldOverlap.nearestCovering(view, x, y, z));
    }

    /**
     * The line for an already resolved governing field.
     *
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
