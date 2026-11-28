package de.tho.reloading.utility;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class VelocityStatisticsTest {

    private static List<BigDecimal> velocities(String... values) {
        return Stream.of(values).map(BigDecimal::new).toList();
    }

    @Test
    void shouldMatchWhatAGarminXeroShows() {
        // a real session; the device showed mean 863.5, standard deviation 3.1, spread 11.4
        VelocityStatistics statistics = VelocityStatistics.of(velocities("864.8", "863.6", "862.7", "867.9", "860.8",
                "859.6", "859.6", "864.3", "861.2", "871.0", "861.3", "864.7", "862.2", "865.5"));

        assertThat(statistics.count()).isEqualTo(14);
        assertThat(statistics.mean()).isEqualByComparingTo("863.51");
        assertThat(statistics.standardDeviation()).isEqualByComparingTo("3.09");
        assertThat(statistics.extremeSpread()).isEqualByComparingTo("11.4");
    }

    @Test
    void shouldHandleASingleShot() {
        VelocityStatistics statistics = VelocityStatistics.of(velocities("800"));

        assertThat(statistics.count()).isEqualTo(1);
        assertThat(statistics.mean()).isEqualByComparingTo("800");
        assertThat(statistics.standardDeviation()).isEqualByComparingTo("0");
        assertThat(statistics.extremeSpread()).isEqualByComparingTo("0");
    }

    @Test
    void shouldRejectNoShots() {
        assertThatThrownBy(() -> VelocityStatistics.of(List.of())).isInstanceOf(IllegalArgumentException.class);
    }
}
