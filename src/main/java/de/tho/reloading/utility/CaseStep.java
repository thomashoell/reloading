package de.tho.reloading.utility;

/**
 * A working step in preparing cases, in the order they are done. Some steps are optional: not every batch needs
 * them. The names are stored in the database, the labels are for the UI.
 */
public enum CaseStep {
    DEPRIME("Entzündern", false),
    CLEAN("Waschen", true),
    ANNEAL("Glühen", true),
    SIZE("Kalibrieren", false),
    /** Opening the neck with a mandrel after sizing. */
    EXPAND("Aufweiten", true),
    /**
     * Wiping the inside of the neck with wool mops: takes off what is left of the sizing lubricant, so that a
     * thin, even film stays and the bullet pull is the same from case to case.
     */
    NECK_MOP("Wollwischer", true),
    /** Chamfering and deburring the case mouth is part of it. */
    TRIM("Trimmen", true),
    PRIMER_POCKET("Zündglocke bearbeiten", true),
    PRIME("Zündern", false);

    private final String label;
    private final boolean optional;

    CaseStep(String label, boolean optional) {
        this.label = label;
        this.optional = optional;
    }

    public String getLabel() {
        return label;
    }

    /** Whether a batch can do without this step. A batch can only be completed once the others are done. */
    public boolean isOptional() {
        return optional;
    }
}
