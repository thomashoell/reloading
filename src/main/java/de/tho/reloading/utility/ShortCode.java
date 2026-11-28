package de.tho.reloading.utility;

import java.util.Locale;

/**
 * The code that is printed on a slip and typed in to open what the slip belongs to, e.g. "H-7K3QF".
 * It is a letter for the kind followed by five characters the database made; none of them is easily mixed up
 * with another (no 0, O, 1, I). The dash is only there for reading.
 *
 * @param kind  what the code belongs to; null if the text had no letter for it
 * @param value the five characters, as stored
 */
public record ShortCode(Kind kind, String value) {

    public enum Kind {
        /** A batch of cases: "H" for Hülsen. */
        CASES('H'),
        /** A batch of cartridges: "P" for Patronen. */
        CARTRIDGES('P');

        private final char letter;

        Kind(char letter) {
            this.letter = letter;
        }

        /** The code as it is printed, e.g. "H-7K3QF"; empty for no value. */
        public String format(String value) {
            return value == null || value.isEmpty() ? "" : letter + "-" + value;
        }
    }

    private static final String VALUE = "[2-9A-HJ-NP-Z]{5}";

    /**
     * Reads what a user typed: upper or lower case, with or without dash and blanks, with or without the letter
     * for the kind ("h-7k3qf", "H7K3QF", "7k3qf").
     *
     * @return null if the text is no code
     */
    public static ShortCode parse(String text) {
        if (text == null) {
            return null;
        }
        String compact = text.toUpperCase(Locale.ROOT).replaceAll("[\\s\\-–.]", "");
        if (compact.matches(VALUE)) {
            return new ShortCode(null, compact);
        }
        for (Kind kind : Kind.values()) {
            if (compact.length() == 6 && compact.charAt(0) == kind.letter && compact.substring(1).matches(VALUE)) {
                return new ShortCode(kind, compact.substring(1));
            }
        }
        return null;
    }
}
