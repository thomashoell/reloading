package de.tho.reloading.utility;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Collections;
import java.util.List;

/**
 * What a string of shots says about a load: mean, standard deviation and extreme spread of the velocities.
 * All in the unit of the input, rounded to two decimal places.
 * <p>
 * The standard deviation is the one of the population (divided by n, not by n - 1). That is what a Garmin Xero
 * shows, so the numbers here match the ones on the device.
 */
public record VelocityStatistics(int count, BigDecimal mean, BigDecimal standardDeviation, BigDecimal extremeSpread) {

    private static final int SCALE = 2;

    /** @param velocities at least one */
    public static VelocityStatistics of(List<BigDecimal> velocities) {
        if (velocities.isEmpty()) {
            throw new IllegalArgumentException("no velocities");
        }
        BigDecimal count = BigDecimal.valueOf(velocities.size());
        BigDecimal sum = velocities.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal mean = sum.divide(count, MathContext.DECIMAL64);
        BigDecimal squares = velocities.stream()
                .map(velocity -> velocity.subtract(mean).pow(2))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal deviation = squares.divide(count, MathContext.DECIMAL64).sqrt(MathContext.DECIMAL64);
        BigDecimal spread = Collections.max(velocities).subtract(Collections.min(velocities));
        return new VelocityStatistics(velocities.size(), round(mean), round(deviation), round(spread));
    }

    private static BigDecimal round(BigDecimal value) {
        BigDecimal stripped = value.setScale(SCALE, RoundingMode.HALF_UP).stripTrailingZeros();
        return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
    }
}
