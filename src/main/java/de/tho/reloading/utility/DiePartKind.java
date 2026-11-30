package de.tho.reloading.utility;

import java.math.BigDecimal;

/** What a part of a die is: a bushing of a sizing die or a mandrel of an expander die. Names are stored. */
public enum DiePartKind {
    BUSHING("Bushing", "Bushings"),
    MANDREL("Aufweitdorn", "Aufweitdorne");

    private final String label;
    private final String plural;

    DiePartKind(String label, String plural) {
        this.label = label;
        this.plural = plural;
    }

    public String getLabel() {
        return label;
    }

    public String getPlural() {
        return plural;
    }

    /** Whether a diameter is entered in inches by default, whatever the user prefers. */
    public boolean isInInches() {
        return this == BUSHING;
    }

    /**
     * The diameter the way parts of this kind are named: bushings in inches with three fixed decimal places
     * (".289 in (7.341 mm)"), mandrels in millimeters ("6.668 mm (0.2625 in)"). Empty for null.
     */
    public String format(BigDecimal si) {
        return isInInches() ? LengthUnit.formatInchesAndMillimeters(si, 3)
                : LengthUnit.formatMillimetersAndInches(si, 4);
    }
}
