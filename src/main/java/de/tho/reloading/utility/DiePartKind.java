package de.tho.reloading.utility;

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
}
