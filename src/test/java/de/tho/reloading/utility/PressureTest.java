package de.tho.reloading.utility;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class PressureTest {

    @Test
    void shouldShowPascalAsBarAndPsi() {
        assertThat(Pressure.formatBarAndPsi(new BigDecimal("435000000"))).isEqualTo("4350 bar (63091 psi)");
        assertThat(Pressure.formatBar(new BigDecimal("435000000"))).isEqualTo("4350 bar");
        // SAAMI figures are no round numbers in bar
        assertThat(Pressure.formatBarAndPsi(new BigDecimal("427500000"))).isEqualTo("4275 bar (62004 psi)");
    }

    @Test
    void shouldShowNothingForAnUnknownPressure() {
        assertThat(Pressure.formatBarAndPsi(null)).isEmpty();
        assertThat(Pressure.formatBar(null)).isEmpty();
    }
}
