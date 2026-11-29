package de.tho.reloading.web;

import de.tho.reloading.entity.Rifle;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class StabilityGaugeTest {

    @Test
    void shouldUseTheMeasuredVelocity() {
        // 168 gr .308" bullet of 1.215" from a 1:12" twist: 1.739 at 853.44 m/s
        StabilityGauge gauge = of("0.0308610", rifle("0.3048"), new BigDecimal("790.40"), 20);

        assertThat(gauge.missing()).isEmpty();
        assertThat(gauge.value()).isEqualTo("1.70");
        assertThat(gauge.level()).isEqualTo("stable");
        assertThat(gauge.basis()).isEqualTo("bei 790 m/s, dem Median aus 20 Schüssen");
        assertThat(gauge.marker()).isCloseTo(StabilityGauge.SCALE_LEFT + 169.5, within(0.5));
    }

    @Test
    void shouldFallBackToTheReferenceVelocityWithoutShots() {
        StabilityGauge gauge = of("0.0308610", rifle("0.3048"), null, 0);

        assertThat(gauge.value()).isEqualTo("1.74");
        assertThat(gauge.basis()).startsWith("bei 853 m/s").contains("noch keine Messreihe");
    }

    @Test
    void shouldGradeTheFactor() {
        // twist 1:14" -> 1.28, twist 1:16" -> 0.98
        assertThat(of("0.0308610", rifle("0.3556"), null, 0).level()).isEqualTo("marginal");
        assertThat(of("0.0308610", rifle("0.4064"), null, 0).level()).isEqualTo("unstable");
    }

    @Test
    void shouldKeepTheMarkerOnTheScale() {
        // twist 1:7" -> beyond 3
        StabilityGauge gauge = of("0.0308610", rifle("0.1778"), null, 0);

        assertThat(Double.parseDouble(gauge.value())).isGreaterThan(3);
        assertThat(gauge.marker()).isEqualTo(StabilityGauge.SCALE_LEFT + StabilityGauge.SCALE_WIDTH);
    }

    @Test
    void shouldSayWhatIsMissing() {
        assertThat(of(null, null, null, 0).missing()).hasSize(2);
        StabilityGauge gauge = of("0.0308610", rifle(null), null, 0);

        assertThat(gauge.value()).isNull();
        assertThat(gauge.missing()).containsExactly("die Dralllänge der Waffe");
        assertThat(gauge.bullet()).isEqualTo("Geschoss: 168.00 gr");
    }

    /** 168 gr, .308", this long. */
    private static StabilityGauge of(String length, Rifle rifle, BigDecimal velocity, int shots) {
        return StabilityGauge.of(new BigDecimal("0.01088621688"), new BigDecimal("0.0078232"),
                length == null ? null : new BigDecimal(length), "Geschoss: 168.00 gr", rifle, velocity, shots);
    }

    private static Rifle rifle(String twist) {
        Rifle rifle = new Rifle();
        rifle.setLengthOfTwist(twist == null ? null : new BigDecimal(twist));
        return rifle;
    }
}
