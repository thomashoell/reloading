package de.tho.reloading.repository;

import de.tho.reloading.entity.Load;
import de.tho.reloading.entity.VelocitySeries;
import de.tho.reloading.repository.StatisticsRepository.LoadFigures;
import de.tho.reloading.repository.StatisticsRepository.Trend;
import de.tho.reloading.repository.StatisticsRepository.VelocityFigures;
import de.tho.reloading.service.VelocitySeriesService;
import de.tho.reloading.web.Bench;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * The figures are calculated by PostgreSQL, so they are tested against PostgreSQL: with the whole application,
 * because the figures of stored rows come from rows the services wrote.
 */
@SpringBootTest
@Testcontainers
@Import(Bench.class)
class StatisticsRepositoryTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

    @Autowired
    private StatisticsRepository sut;

    @Autowired
    private Bench bench;

    @Autowired
    private VelocitySeriesService velocitySeriesService;

    private static List<BigDecimal> values(String... values) {
        return Stream.of(values).map(BigDecimal::new).toList();
    }

    private VelocitySeries series(Bench.Setup setup, Load load, String celsius, String... velocities) {
        VelocitySeries series = new VelocitySeries();
        series.setOwner(setup.owner());
        series.setLoad(load.getId());
        series.setRifle(setup.rifle());
        series.setCartridgeBatch(bench.batch(setup, load, LocalDate.of(2026, 11, 1)).getId());
        series.setMeasuredOn(LocalDate.of(2026, 11, 20));
        series.setTemperature(celsius == null ? null : new BigDecimal(celsius).add(new BigDecimal("273.15")));
        return velocitySeriesService.save(series, values(velocities));
    }

    @Test
    void shouldMatchWhatAGarminXeroShows() {
        // a real session; the device showed mean 863.5, standard deviation 3.1, spread 11.4
        VelocityFigures figures = sut.velocities(values("864.8", "863.6", "862.7", "867.9", "860.8", "859.6",
                "859.6", "864.3", "861.2", "871.0", "861.3", "864.7", "862.2", "865.5"));

        assertThat(figures.count()).isEqualTo(14);
        assertThat(figures.mean()).isEqualByComparingTo("863.51");
        // of the population (divided by n); divided by n - 1 it would be 3.21
        assertThat(figures.standardDeviation()).isEqualByComparingTo("3.09");
        assertThat(figures.extremeSpread()).isEqualByComparingTo("11.4");
    }

    @Test
    void shouldHandleOneShotAndNone() {
        VelocityFigures one = sut.velocities(values("800"));
        assertThat(one.count()).isEqualTo(1);
        assertThat(one.mean()).isEqualByComparingTo("800");
        assertThat(one.standardDeviation()).isEqualByComparingTo("0");
        assertThat(one.extremeSpread()).isEqualByComparingTo("0");

        VelocityFigures none = sut.velocities(List.of());
        assertThat(none.count()).isZero();
        assertThat(none.mean()).isNull();
        assertThat(none.standardDeviation()).isNull();
        assertThat(none.extremeSpread()).isNull();
    }

    @Test
    void shouldTakeTheMedianWhateverTheOrder() {
        // the outlier 55.0 does not move the median
        assertThat(sut.median(values("52.4", "52.6", "52.5", "55.0", "52.3"))).isEqualByComparingTo("52.5");
        assertThat(sut.median(values("52.5"))).isEqualByComparingTo("52.5");
        // an even number: the mean of the two in the middle
        assertThat(sut.median(values("52.4", "52.6"))).isEqualByComparingTo("52.5");
        assertThat(sut.median(values("5", "5", "1", "9"))).isEqualByComparingTo("5");
        assertThat(sut.median(values("1", "2"))).isEqualByComparingTo("1.5");
        // small numbers keep their digits: kilograms of water
        assertThat(sut.median(values("0.003395462884", "0.003408422666"))).isEqualByComparingTo("0.003401942775");
        assertThat(sut.median(List.of())).isNull();
    }

    @Test
    void shouldCalculateTheFiguresOfStoredSeriesFromTheirShots() {
        Bench.Setup setup = bench.setup("figures-user");
        Load load = bench.load(setup, "42.5");

        VelocitySeries series = series(setup, load, null, "864.8", "863.6", "862.7", "867.9");

        VelocitySeries other = series(setup, load, null, "850", "852");
        VelocitySeries empty = series(setup, load, null);

        VelocityFigures figures = sut.ofSeries(setup.owner(), series.getId());
        assertThat(figures.count()).isEqualTo(4);
        assertThat(figures.mean()).isEqualByComparingTo("864.75");
        assertThat(figures.standardDeviation()).isEqualByComparingTo("1.97");
        assertThat(figures.extremeSpread()).isEqualByComparingTo("5.2");
        // several at once, each from its own shots; a series without shots has no figures
        assertThat(sut.ofSeries(setup.owner(), List.of(series.getId(), other.getId(), empty.getId())))
                .containsOnlyKeys(series.getId(), other.getId());
        assertThat(sut.ofSeries(setup.owner(), other.getId()).mean()).isEqualByComparingTo("851");
        assertThat(sut.ofSeries(setup.owner(), empty.getId())).isNull();
        assertThat(sut.ofSeries(setup.owner(), List.of())).isEmpty();
        // and nobody else gets them
        Bench.Setup stranger = bench.setup("figures-stranger");
        assertThat(sut.ofSeries(stranger.owner(), series.getId())).isNull();
    }

    @Test
    void shouldSumUpTheShotsOfOneLoadOfOneOwner() {
        Bench.Setup setup = bench.setup("load-figures-user");
        Load load = bench.load(setup, "42.5");
        Load other = bench.load(setup, "43");
        Bench.Setup stranger = bench.setup("load-figures-stranger");

        assertThat(sut.ofLoad(setup.owner(), load.getId())).isEqualTo(new LoadFigures(0, 0, null, null));

        series(setup, load, null, "860", "862", "861");
        series(setup, load, "5", "850", "852");
        series(setup, load, "25", "870", "872", "990");
        series(setup, other, "15", "700", "701");
        series(stranger, bench.load(stranger, "42.5"), "15", "100", "101");

        // all eight shots of the load: 850 852 860 861 862 870 872 990
        LoadFigures figures = sut.ofLoad(setup.owner(), load.getId());
        assertThat(figures.shots()).isEqualTo(8);
        assertThat(figures.series()).isEqualTo(3);
        assertThat(figures.median()).isEqualByComparingTo("861.5");
        assertThat(figures.standardDeviation()).isEqualByComparingTo("43.25");
        // nobody else gets them
        assertThat(sut.ofLoad(stranger.owner(), load.getId()).shots()).isZero();
    }

    @Test
    void shouldFindTheTrendOfVelocityOverTemperature() {
        Bench.Setup setup = bench.setup("trend-user");
        Load load = bench.load(setup, "42.5");

        // no series, one series, a series without temperature: no line
        assertThat(sut.trend(setup.owner(), load.getId())).isNull();
        series(setup, load, "5", "850", "852");
        series(setup, load, null, "860", "862");
        assertThat(sut.trend(setup.owner(), load.getId())).isNull();
        // two series at the same temperature: still no line
        series(setup, load, "5", "853", "855");
        assertThat(sut.trend(setup.owner(), load.getId())).isNull();

        // 851 and 854 m/s at 5 °C, 861 m/s at 25 °C
        series(setup, load, "25", "860", "862");
        Trend trend = sut.trend(setup.owner(), load.getId());
        assertThat(trend.slope()).isCloseTo(0.425, within(0.0001));
        assertThat(trend.meanTemperature()).isCloseTo(11.6667, within(0.0001));
        assertThat(trend.meanVelocity()).isCloseTo(855.3333, within(0.0001));
        // nobody else gets it
        assertThat(sut.trend(bench.register("trend-stranger"), load.getId())).isNull();
    }
}
