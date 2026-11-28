package de.tho.reloading.utility;

/**
 * A working step in preparing cases, in the order they are usually done. Not every batch needs every step.
 * The names are stored in the database, the labels are for the UI.
 */
public enum CaseStep {
    DEPRIME("Zündhütchen ausstoßen"),
    CLEAN("Reinigen"),
    ANNEAL("Glühen"),
    SIZE("Kalibrieren"),
    TRIM("Trimmen"),
    CHAMFER("Entgraten"),
    PRIMER_POCKET("Zündglocke bearbeiten");

    private final String label;

    CaseStep(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
