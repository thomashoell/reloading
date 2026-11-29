package de.tho.reloading.utility;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NumberSeriesTest {

    @Test
    void shouldReadASeriesTypedIntoOneField() {
        assertThat(NumberSeries.parse(" 52,4 52.6;52.5\r\n55.0\n52,3 "))
                .containsExactly(new BigDecimal("52.4"), new BigDecimal("52.6"), new BigDecimal("52.5"),
                        new BigDecimal("55.0"), new BigDecimal("52.3"));
        assertThat(NumberSeries.parse(null)).isEmpty();
        assertThat(NumberSeries.parse("  ")).isEmpty();
        assertThat(NumberSeries.format(List.of(new BigDecimal("52.4"), new BigDecimal("52.6")))).isEqualTo("52.4\n52.6");
    }

    @Test
    void shouldRejectWhatIsNoPlainNumber() {
        assertThatThrownBy(() -> NumberSeries.parse("52.4 abc")).hasMessage("abc");
        assertThatThrownBy(() -> NumberSeries.parse("-1")).hasMessage("-1");
        assertThatThrownBy(() -> NumberSeries.parse("1e5")).hasMessage("1e5");
        // what is quoted back stays short
        assertThatThrownBy(() -> NumberSeries.parse("x".repeat(50)))
                .satisfies(e -> assertThat(e.getMessage()).hasSize(21));
        assertThatThrownBy(() -> NumberSeries.parse("50 ".repeat(NumberSeries.MAX_VALUES + 1))).hasMessage("");
    }
}
