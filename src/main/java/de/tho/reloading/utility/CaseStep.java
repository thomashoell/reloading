package de.tho.reloading.utility;

/**
 * A working step in preparing cases, in the order they are done. Some steps are optional: not every batch needs
 * them. The names are stored in the database, the labels are for the UI.
 */
public enum CaseStep {
    // new cases have no primer to take out and come sized from the factory
    DEPRIME("Entzündern", false, true),
    CLEAN("Waschen", true),
    ANNEAL("Glühen", true),
    SIZE("Kalibrieren", false, true),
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
    private final boolean onlyForFiredCases;

    CaseStep(String label, boolean optional) {
        this(label, optional, false);
    }

    CaseStep(String label, boolean optional, boolean onlyForFiredCases) {
        this.label = label;
        this.optional = optional;
        this.onlyForFiredCases = onlyForFiredCases;
    }

    public String getLabel() {
        return label;
    }

    /** Whether a batch can do without this step. A batch can only be completed once the others are done. */
    public boolean isOptional() {
        return optional;
    }

    /** Whether the step is needed only for cases that were fired, and optional for new ones. */
    public boolean isOnlyForFiredCases() {
        return onlyForFiredCases;
    }

    /**
     * Whether a batch of cases fired this often can do without this step: new cases (0) need neither
     * {@link #DEPRIME} nor {@link #SIZE}.
     */
    public boolean isOptionalFor(int timesFired) {
        return optional || (onlyForFiredCases && timesFired == 0);
    }
}
