package de.tho.reloading.utility;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.List;

/** The median of a series of measurements: half of them are below it, half above. One outlier does not move it. */
public final class Median {

    private static final BigDecimal TWO = BigDecimal.valueOf(2);

    private Median() {
    }

    /**
     * @return the value in the middle of the sorted series; for an even number of values the mean of the two
     * in the middle; null for an empty series
     */
    public static BigDecimal of(List<BigDecimal> values) {
        if (values.isEmpty()) {
            return null;
        }
        List<BigDecimal> sorted = values.stream().sorted().toList();
        int middle = sorted.size() / 2;
        BigDecimal median = sorted.size() % 2 == 1
                ? sorted.get(middle)
                : sorted.get(middle - 1).add(sorted.get(middle)).divide(TWO, MathContext.DECIMAL64);
        BigDecimal stripped = median.stripTrailingZeros();
        return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
    }
}
