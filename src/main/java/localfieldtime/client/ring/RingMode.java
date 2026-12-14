package localfieldtime.client.ring;

/** How the radius ring shows while the own field is on. Every change of the field flashes it. Pure. */
public enum RingMode {
    /** Only the flash on a change. */
    FLASH,
    /** A faint ring while the field is on; a change flashes it at full strength. */
    FAINT,
    /** Full strength while the field is on. */
    FULL
}
