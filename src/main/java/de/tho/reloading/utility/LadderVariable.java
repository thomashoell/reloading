package de.tho.reloading.utility;

/** What the steps of a ladder differ in. The names are stored in the database, the labels are for the UI. */
public enum LadderVariable {
    POWDER_CHARGE("Pulverladung"),
    BASE_TO_OGIVE("Setztiefe (CBTO)");

    private final String label;

    LadderVariable(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
