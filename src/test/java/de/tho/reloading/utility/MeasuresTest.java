package de.tho.reloading.utility;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class MeasuresTest {

    @Test
    void shouldAlwaysShowTwoDecimalPlaces() {
        assertThat(Measures.fixed(new BigDecimal("52.5"))).isEqualTo("52.50");
        assertThat(Measures.fixed(new BigDecimal("55"))).isEqualTo("55.00");
        assertThat(Measures.fixed(new BigDecimal("52.456"))).isEqualTo("52.46");
        // 140.3 gr in kilograms
        assertThat(Measures.weight(WeightUnit.GRAIN.toSi(new BigDecimal("140.3")), WeightUnit.GRAIN)).isEqualTo("140.30");
        assertThat(Measures.length(new BigDecimal("0.0485"), LengthUnit.MILLIMETER)).isEqualTo("48.50");
    }

    @Test
    void shouldShowInchesWithThreeDecimalPlaces() {
        assertThat(Measures.length(new BigDecimal("0.07112"), LengthUnit.INCH)).isEqualTo("2.800");
        assertThat(Measures.length(new BigDecimal("0.07112"))).isEqualTo("71.12 mm (2.800 in)");
        assertThat(Measures.length(null)).isEmpty();
    }
}
