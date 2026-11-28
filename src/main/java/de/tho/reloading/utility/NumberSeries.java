package de.tho.reloading.utility;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * A series of measurements typed into one text field: "52,4 52.6; 52,5" or one value per line.
 * Values are separated by blanks, line breaks or semicolons. Comma and point both work as the decimal separator,
 * which is why a comma can't separate values.
 */
public final class NumberSeries {

    /** More values than anybody measures by hand. */
    public static final int MAX_VALUES = 200;

    private NumberSeries() {
    }

    /**
     * @return the values in the order they were typed; empty for null or blank text
     * @throws IllegalArgumentException if a value is no plain number or there are more than {@link #MAX_VALUES};
     *                                  the message is the offending value, shortened, or empty for too many
     */
    public static List<BigDecimal> parse(String text) {
        List<BigDecimal> values = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return values;
        }
        for (String token : text.strip().split("[\\s;]+")) {
            if (token.isEmpty()) {
                continue;
            }
            if (!token.matches("\\d{1,6}([.,]\\d{1,6})?")) {
                throw new IllegalArgumentException(token.length() <= 20 ? token : token.substring(0, 20) + "…");
            }
            if (values.size() == MAX_VALUES) {
                throw new IllegalArgumentException("");
            }
            values.add(new BigDecimal(token.replace(',', '.')));
        }
        return values;
    }

    /** One value per line, for a text field. */
    public static String format(List<BigDecimal> values) {
        StringBuilder text = new StringBuilder();
        for (BigDecimal value : values) {
            if (!text.isEmpty()) {
                text.append('\n');
            }
            text.append(value.toPlainString());
        }
        return text.toString();
    }
}
