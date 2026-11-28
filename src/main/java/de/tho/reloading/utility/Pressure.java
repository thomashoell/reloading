package de.tho.reloading.utility;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Pressures are stored in pascal and shown in bar, the unit of the C.I.P., with psi next to it. */
public final class Pressure {

    private static final BigDecimal PASCAL_PER_BAR = new BigDecimal("100000");
    private static final BigDecimal PASCAL_PER_PSI = new BigDecimal("6894.757293168");

    private Pressure() {
    }

    /** E.g. "4350 bar (63091 psi)", both rounded to whole numbers; empty for null. */
    public static String formatBarAndPsi(BigDecimal pascal) {
        if (pascal == null) {
            return "";
        }
        return pascal.divide(PASCAL_PER_BAR, 0, RoundingMode.HALF_UP).toPlainString() + " bar ("
                + pascal.divide(PASCAL_PER_PSI, 0, RoundingMode.HALF_UP).toPlainString() + " psi)";
    }

    /** E.g. "4350 bar"; empty for null. */
    public static String formatBar(BigDecimal pascal) {
        return pascal == null ? "" : pascal.divide(PASCAL_PER_BAR, 0, RoundingMode.HALF_UP).toPlainString() + " bar";
    }
}
