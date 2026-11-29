package de.tho.reloading.utility;

import java.math.BigDecimal;

/** Unit a user enters and reads weights in; the database always stores kilograms. */
public enum WeightUnit {
    GRAIN("Grain", "gr", "0.00006479891", 2),
    GRAM("Gramm", "g", "0.001", 3);

    private final String label;
    private final String symbol;
    private final BigDecimal factor;
    private final int displayScale;

    WeightUnit(String label, String symbol, String factor, int displayScale) {
        this.label = label;
        this.symbol = symbol;
        this.factor = new BigDecimal(factor);
        this.displayScale = displayScale;
    }

    public String getLabel() {
        return label;
    }

    public String getSymbol() {
        return symbol;
    }

    /** Value in this unit to the SI value for the database. */
    public BigDecimal toSi(BigDecimal value) {
        return Units.toSi(value, factor);
    }

    /** SI value to this unit with full precision, for input fields. */
    public BigDecimal fromSi(BigDecimal si) {
        return Units.fromSi(si, factor);
    }

    /** SI value to this unit, rounded for display; empty for null. */
    public String format(BigDecimal si) {
        return Units.format(si, factor, displayScale);
    }

    /**
     * The weight of a bullet with its unit. Bullets are named by their weight in grains, which says little to
     * whoever thinks in grams, so grains come with the grams in brackets: "140 gr (9.1 g)". In grams it is
     * just "9.072 g". Empty for null.
     */
    public String formatBullet(BigDecimal si) {
        if (si == null) {
            return "";
        }
        String text = format(si) + " " + symbol;
        return this == GRAIN ? text + " (" + grams(si) + ")" : text;
    }

    /** Kilograms as grams with one decimal place, e.g. "9.1 g"; empty for null. */
    public static String grams(BigDecimal si) {
        return si == null ? "" : si.movePointRight(3).setScale(1, java.math.RoundingMode.HALF_UP).toPlainString() + " g";
    }
}
