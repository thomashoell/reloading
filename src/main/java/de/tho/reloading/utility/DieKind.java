package de.tho.reloading.utility;

/**
 * What a die is for, and so where it can be chosen: sizing and expander dies for a case batch, seating and crimp
 * dies for a cartridge batch. The names are stored in the database, the labels are for the UI.
 */
public enum DieKind {
    SIZING("Kalibriermatrize"),
    EXPANDER("Dornmatrize"),
    SEATING("Setzmatrize"),
    CRIMP("Crimpmatrize");

    private final String label;

    DieKind(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    /** Whether a die of this kind is made for one caliber; the body of an expander die takes mandrels for many. */
    public boolean isCaliberSpecific() {
        return this != EXPANDER;
    }
}
