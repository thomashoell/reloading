package de.tho.reloading.utility;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

/**
 * How a user reads and types dates, instead of what the browser makes of its language. Stored by name. Forms
 * still send dates as ISO 8601 (yyyy-MM-dd), see static/js/date-field.js.
 */
public enum DateFormat {
    GERMAN("Deutsch", "dd.MM.yyyy", "TT.MM.JJJJ"),
    ISO("ISO 8601", "yyyy-MM-dd", "JJJJ-MM-TT"),
    BRITISH("Britisch", "dd/MM/yyyy", "TT/MM/JJJJ"),
    AMERICAN("Amerikanisch", "MM/dd/yyyy", "MM/TT/JJJJ");

    private static final LocalDate EXAMPLE = LocalDate.of(2026, 12, 31);

    private final String label;
    private final String pattern;
    private final String placeholder;
    private final DateTimeFormatter formatter;

    DateFormat(String label, String pattern, String placeholder) {
        this.label = label;
        this.pattern = pattern;
        this.placeholder = placeholder;
        this.formatter = DateTimeFormatter.ofPattern(pattern);
    }

    /** E.g. "Deutsch (31.12.2026)". */
    public String getLabel() {
        return label + " (" + formatter.format(EXAMPLE) + ")";
    }

    /** For DateTimeFormatter and for the page: "dd.MM.yyyy". */
    public String getPattern() {
        return pattern;
    }

    /** What an empty field shows: "TT.MM.JJJJ". */
    public String getPlaceholder() {
        return placeholder;
    }

    public DateTimeFormatter formatter() {
        return formatter;
    }
}
