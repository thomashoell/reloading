package de.tho.reloading.utility;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Measured values as they are shown: always with two decimal places, also where they are zero ("52.50 gr",
 * "48.51 mm"), so the values of a series line up and read alike. Inches have three, the way they are measured
 * ("1.910 in"): two would throw away what the calipers tell.
 * <p>
 * For the display only; what is typed in and stored keeps all its digits.
 */
public final class Measures {

    private static final int DECIMALS = 2;
    private static final int INCH_DECIMALS = 3;

    private Measures() {
    }

    /** A value already in its unit: "52.50". */
    public static String fixed(BigDecimal value) {
        return value.setScale(DECIMALS, RoundingMode.HALF_UP).toPlainString();
    }

    /** A weight in this unit, without symbol: "140.12". */
    public static String weight(BigDecimal si, WeightUnit unit) {
        return fixed(unit.fromSi(si));
    }

    /** A length in this unit, without symbol: "35.02" in millimeters, "1.379" in inches. */
    public static String length(BigDecimal si, LengthUnit unit) {
        return unit.format(si, unit == LengthUnit.INCH ? INCH_DECIMALS : DECIMALS);
    }

    /** A length in both units: "48.51 mm (1.910 in)"; empty for null. */
    public static String length(BigDecimal si) {
        return si == null ? "" : length(si, LengthUnit.MILLIMETER) + " " + LengthUnit.MILLIMETER.getSymbol()
                + " (" + length(si, LengthUnit.INCH) + " " + LengthUnit.INCH.getSymbol() + ")";
    }
}
