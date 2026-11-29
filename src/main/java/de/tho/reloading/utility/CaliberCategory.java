package de.tho.reloading.utility;

/** What kind of cartridge a caliber is. Stored by name. */
public enum CaliberCategory {
    RIFLE("Büchse"),
    HANDGUN("Kurzwaffe"),
    RIMFIRE("Randfeuer");

    private final String label;

    CaliberCategory(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
