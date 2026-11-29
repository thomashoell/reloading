package de.tho.reloading.web;

import java.util.List;

/**
 * A slip to print: what is known is printed, what is not is a line to write on by hand.
 *
 * @param title what the slip belongs to, e.g. "Hülsencharge"
 * @param code  the short code that opens it, e.g. "H-7K3QF"
 * @param back  where "back" leads
 */
public record Slip(String title, String code, String back, List<Section> sections) {

    /** @param columns how many lines stand next to each other: 1 for lines with long values, up to 3 for short ones */
    public record Section(String title, int columns, List<Line> lines) {

        public Section(String title, List<Line> lines) {
            this(title, 1, lines);
        }
    }

    /**
     * @param value   what is known; null or empty leaves room to write
     * @param checked null for a plain line; otherwise the line starts with a box that is ticked or not
     */
    public record Line(String label, String value, Boolean checked) {

        public static Line of(String label, String value) {
            return new Line(label, value, null);
        }

        public static Line box(String label, boolean checked, String value) {
            return new Line(label, value, checked);
        }
    }
}
