package localfieldtime.client.text;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import localfieldtime.field.Field;
import localfieldtime.field.FieldOverlap;

/**
 * Chooses the status line above the hotbar ("FAST 4× · 8 m") for the field governing the local player, which may be
 * another player's: {@link Kind#OWN}, {@link Kind#OTHER} (own field off), or {@link Kind#OVERRIDDEN} (own field on but
 * another wins; the own rate is named too). No line when no field governs and the own field is off. Pure.
 */
public record HudLine(Kind kind, boolean fast, Message message) {
    public enum Kind { OWN, OTHER, OVERRIDDEN }

    public HudLine {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(message, "message");
    }

    /**
     * The line for the local player at the feet of its root vehicle, or {@code null}. A reply can arrive before the
     * field list that shows it, so the list's own entry is replaced by one built from the own state, and overlap is
     * then resolved by the server's rule ({@link FieldOverlap#nearestCovering}).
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

    /** The line for an already resolved governing field (or {@code null}); returns {@code null} for no line. */
    public static HudLine of(UUID me, boolean ownActive, int ownRate, int serverRadius, Field governing) {
        Objects.requireNonNull(me, "me");
        if (governing != null && me.equals(governing.owner())) {
            if (!ownActive) {
                // A reply turning the field off is newer than the list, which follows within a server tick.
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
                        fast ? "localfieldtime.hud.overridden.fast" : "localfieldtime.hud.overridden.slow",
                        RateText.multiplier(rate), radius, RateText.multiplier(ownRate)));
            }
            return new HudLine(Kind.OTHER, fast, Message.of(
                    fast ? "localfieldtime.hud.other.fast" : "localfieldtime.hud.other.slow",
                    RateText.multiplier(rate), radius));
        }
        if (ownActive && serverRadius > 0) {
            return own(ownRate, Integer.toString(serverRadius));
        }
        return null;
    }

    private static HudLine own(int rate, String radius) {
        boolean fast = RateText.isFast(rate);
        return new HudLine(Kind.OWN, fast, Message.of(
                fast ? "localfieldtime.hud.own.fast" : "localfieldtime.hud.own.slow",
                RateText.multiplier(rate), radius));
    }
}
