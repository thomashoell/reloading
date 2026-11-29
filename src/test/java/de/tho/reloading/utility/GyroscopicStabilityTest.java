package de.tho.reloading.utility;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class GyroscopicStabilityTest {

    private static final double GRAIN = 0.00006479891;
    private static final double INCH = 0.0254;

    @Test
    void shouldFollowMillersRule() {
        // 168 gr, .308", 1.215" long, twist 1:12": 30 * 168 / (38.961² * 0.308³ * 3.9448 * (1 + 3.9448²))
        double factor = GyroscopicStability.miller(168 * GRAIN, 0.308 * INCH, 1.215 * INCH, 12 * INCH);

        assertThat(factor).isCloseTo(1.739, within(0.001));
    }

    @Test
    void shouldGiveTheSameFactorAtTheReferenceVelocity() {
        double plain = GyroscopicStability.miller(168 * GRAIN, 0.308 * INCH, 1.215 * INCH, 12 * INCH);

        assertThat(GyroscopicStability.miller(168 * GRAIN, 0.308 * INCH, 1.215 * INCH, 12 * INCH,
                GyroscopicStability.REFERENCE_VELOCITY)).isCloseTo(plain, within(1e-9));
    }

    @Test
    void shouldRiseWithTheCubeRootOfTheVelocity() {
        double plain = GyroscopicStability.miller(168 * GRAIN, 0.308 * INCH, 1.215 * INCH, 12 * INCH);

        // eight times the velocity doubles the factor
        assertThat(GyroscopicStability.miller(168 * GRAIN, 0.308 * INCH, 1.215 * INCH, 12 * INCH,
                8 * GyroscopicStability.REFERENCE_VELOCITY)).isCloseTo(2 * plain, within(1e-9));
    }

    @Test
    void shouldFallWithASlowerTwist() {
        double fast = GyroscopicStability.miller(168 * GRAIN, 0.308 * INCH, 1.215 * INCH, 10 * INCH);
        double slow = GyroscopicStability.miller(168 * GRAIN, 0.308 * INCH, 1.215 * INCH, 14 * INCH);

        // the factor goes with 1 / twist²
        assertThat(fast / slow).isCloseTo(1.96, within(1e-9));
    }
}
