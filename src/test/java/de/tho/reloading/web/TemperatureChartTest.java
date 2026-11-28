package de.tho.reloading.web;

import de.tho.reloading.repository.StatisticsRepository.Trend;
import de.tho.reloading.web.TemperatureChart.Sample;
import de.tho.reloading.web.TemperatureChart.Tick;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TemperatureChartTest {

    private static Sample sample(String temperature, String velocity) {
        return new Sample(new BigDecimal(temperature), new BigDecimal(velocity), temperature + " / " + velocity);
    }

    @Test
    void shouldPlaceThePointsBetweenRoundTicks() {
        TemperatureChart chart = TemperatureChart.of(List.of(sample("-3.5", "858.2"), sample("4", "860.1"),
                sample("12", "863.5"), sample("18.5", "865.9"), sample("25", "869.4"), sample("12", "862.1")), null);

        assertThat(chart.xTicks()).extracting(Tick::label).containsExactly("-10", "0", "10", "20", "30");
        assertThat(chart.yTicks()).extracting(Tick::label).containsExactly("855", "860", "865", "870");
        // the ticks span the plot from margin to margin; pixel rows grow downwards
        assertThat(chart.xTicks().getFirst().position()).isEqualTo(chart.left());
        assertThat(chart.xTicks().getLast().position()).isEqualTo(chart.width() - chart.right());
        assertThat(chart.yTicks().getFirst().position()).isEqualTo(chart.height() - chart.bottom());
        assertThat(chart.yTicks().getLast().position()).isEqualTo(chart.top());
        assertThat(chart.points()).hasSize(6).allSatisfy(point -> {
            assertThat(point.x()).isBetween((double) chart.left(), (double) chart.width() - chart.right());
            assertThat(point.y()).isBetween((double) chart.top(), (double) chart.height() - chart.bottom());
        });
        // warmer is further right, faster is further up
        assertThat(chart.points().get(4).x()).isGreaterThan(chart.points().get(0).x());
        assertThat(chart.points().get(4).y()).isLessThan(chart.points().get(0).y());
        assertThat(chart.points().get(0).label()).isEqualTo("-3.5 / 858.2");
    }

    @Test
    void shouldDrawTheTrendItIsGiven() {
        // half a meter per second per degree, through the means 15 °C and 856 m/s: the line through both points
        TemperatureChart chart = TemperatureChart.of(List.of(sample("5", "851"), sample("25", "861")),
                new Trend(0.5, 15, 856));

        assertThat(chart.slope()).isEqualTo("+0.50 m/s je °C");
        assertThat(chart.trend().x1()).isEqualTo(chart.points().get(0).x());
        assertThat(chart.trend().y1()).isEqualTo(chart.points().get(0).y());
        assertThat(chart.trend().x2()).isEqualTo(chart.points().get(1).x());
        assertThat(chart.trend().y2()).isEqualTo(chart.points().get(1).y());

        assertThat(TemperatureChart.of(List.of(sample("5", "861"), sample("25", "851")), new Trend(-0.5, 15, 856)).slope())
                .isEqualTo("-0.50 m/s je °C");
    }

    @Test
    void shouldHaveNoTrendWithoutOneAndStillMakeRoom() {
        TemperatureChart chart = TemperatureChart.of(List.of(sample("12", "863.5"), sample("12", "861")), null);

        assertThat(chart.trend()).isNull();
        assertThat(chart.slope()).isNull();
        assertThat(chart.xTicks()).extracting(Tick::label).contains("11.0", "12.0", "13.0");
        assertThat(chart.points()).hasSize(2);
    }

    @Test
    void shouldNotChartFewerThanTwoSeries() {
        assertThat(TemperatureChart.of(List.of(), null)).isNull();
        assertThat(TemperatureChart.of(List.of(sample("12", "863.5")), new Trend(1, 12, 863.5))).isNull();
    }
}
