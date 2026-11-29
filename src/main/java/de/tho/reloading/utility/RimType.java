package de.tho.reloading.utility;

/** Shape of the rim of a case. Stored by name. */
public enum RimType {
    RIMLESS("randlos"),
    RIMMED("mit Rand"),
    SEMI_RIMMED("Halbrand"),
    REBATED("eingezogener Rand"),
    BELTED("Gürtel");

    private final String label;

    RimType(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
