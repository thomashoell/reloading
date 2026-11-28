package de.tho.reloading.utility;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MedianTest {

    private static List<BigDecimal> values(String... values) {
        return Stream.of(values).map(BigDecimal::new).toList();
    }

    @Test
    void shouldTakeTheValueInTheMiddleWhateverTheOrder() {
        // the outlier 55.0 does not move the median
        assertThat(Median.of(values("52.4", "52.6", "52.5", "55.0", "52.3"))).isEqualByComparingTo("52.5");
        assertThat(Median.of(values("52.5"))).isEqualByComparingTo("52.5");
    }

    @Test
    void shouldTakeTheMeanOfTheTwoInTheMiddleForAnEvenNumber() {
        assertThat(Median.of(values("52.4", "52.6"))).isEqualByComparingTo("52.5");
        assertThat(Median.of(values("5", "5", "1", "9"))).isEqualByComparingTo("5");
        assertThat(Median.of(values("1", "2"))).isEqualByComparingTo("1.5");
    }

    @Test
    void shouldHaveNoMedianWithoutValues() {
        assertThat(Median.of(List.of())).isNull();
    }

    @Test
    void shouldReadASeriesTypedIntoOneField() {
        assertThat(NumberSeries.parse(" 52,4 52.6;52.5\r\n55.0\n52,3 "))
                .containsExactly(new BigDecimal("52.4"), new BigDecimal("52.6"), new BigDecimal("52.5"),
                        new BigDecimal("55.0"), new BigDecimal("52.3"));
        assertThat(NumberSeries.parse(null)).isEmpty();
        assertThat(NumberSeries.parse("  ")).isEmpty();
        assertThat(NumberSeries.format(values("52.4", "52.6"))).isEqualTo("52.4\n52.6");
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
