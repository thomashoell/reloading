package de.tho.reloading.service;

import de.tho.reloading.entity.CaseCapacitySeries;
import de.tho.reloading.entity.Load;
import de.tho.reloading.entity.ProcessedCase;
import de.tho.reloading.entity.VelocitySeries;
import de.tho.reloading.repository.CaseCapacitySeriesRepository;
import de.tho.reloading.repository.ProcessedCaseRepository;
import de.tho.reloading.repository.StatisticsRepository;
import de.tho.reloading.repository.VelocitySeriesRepository;
import de.tho.reloading.utility.CaseStep;
import de.tho.reloading.web.Bench;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The services write several rows for one thing and promise "all or nothing". Here a write fails halfway, at a
 * constraint of the database, and nothing of it may be left. The tests are not transactional themselves: what
 * they see is what the services committed.
 */
@SpringBootTest
@Testcontainers
@Import(Bench.class)
class ServiceAtomicityTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

    @Autowired
    private Bench bench;

    @Autowired
    private VelocitySeriesService velocitySeriesService;

    @Autowired
    private VelocitySeriesRepository velocitySeriesRepository;

    @Autowired
    private ProcessedCaseService processedCaseService;

    @Autowired
    private ProcessedCaseRepository processedCaseRepository;

    @Autowired
    private CaseCapacitySeriesRepository capacitySeriesRepository;

    @Autowired
    private StatisticsRepository statistics;

    private static List<BigDecimal> values(String... values) {
        return List.of(values).stream().map(BigDecimal::new).toList();
    }

    private VelocitySeries series(Bench.Setup setup, Load load) {
        VelocitySeries series = new VelocitySeries();
        series.setOwner(setup.owner());
        series.setLoad(load.getId());
        series.setRifle(setup.rifle());
        series.setCartridgeBatch(bench.batch(setup, load, LocalDate.of(2026, 11, 1)).getId());
        series.setMeasuredOn(LocalDate.of(2026, 11, 20));
        return series;
    }

    @Test
    void shouldSaveNoSeriesIfOneOfItsShotsIsRefused() {
        Bench.Setup setup = bench.setup("atomic-series-user");
        Load load = bench.load(setup, "42.5");

        // the second shot violates ck_shot_velocity, after the series and the first shot were written
        assertThatThrownBy(() -> velocitySeriesService.save(series(setup, load), values("850", "0", "852")))
                .isInstanceOf(DataIntegrityViolationException.class);

        assertThat(velocitySeriesRepository.findByOwner(setup.owner())).isEmpty();
    }

    @Test
    void shouldKeepSeriesAndShotsAsTheyWereIfAChangeIsRefused() {
        Bench.Setup setup = bench.setup("atomic-change-user");
        Load load = bench.load(setup, "42.5");
        VelocitySeries saved = velocitySeriesService.save(series(setup, load), values("850", "852"));

        VelocitySeries changed = velocitySeriesRepository.findByIdAndOwner(saved.getId(), setup.owner()).orElseThrow();
        changed.setTemperature(new java.math.BigDecimal("300"));
        assertThatThrownBy(() -> velocitySeriesService.save(changed, values("900", "0")))
                .isInstanceOf(DataIntegrityViolationException.class);

        // not the new temperature, not the new figures, and the old shots are still there
        VelocitySeries after = velocitySeriesRepository.findByIdAndOwner(saved.getId(), setup.owner()).orElseThrow();
        assertThat(after.getTemperature()).isEqualTo(saved.getTemperature());
        assertThat(statistics.ofSeries(setup.owner(), saved.getId()).count()).isEqualTo(2);
        assertThat(statistics.ofSeries(setup.owner(), saved.getId()).mean()).isEqualByComparingTo("851");
        assertThat(velocitySeriesService.velocities(setup.owner(), saved.getId()))
                .extracting(velocity -> velocity.stripTrailingZeros().toPlainString())
                .containsExactly("850", "852");
    }

    @Test
    void shouldKeepCaseBatchStepsAndMeasurementsAsTheyWereIfAChangeIsRefused() {
        Bench.Setup setup = bench.setup("atomic-cases-user");
        ProcessedCase cases = processedCaseRepository.findByIdAndOwner(setup.caseBatch(), setup.owner()).orElseThrow();
        processedCaseService.save(cases, Map.of(CaseStep.CLEAN, LocalDate.of(2026, 10, 1)), List.of());
        processedCaseService.addCapacitySeries(setup.owner(), setup.caseBatch(), LocalDate.of(2026, 10, 1),
                values("0.0034", "0.0035", "0.0036"));
        ProcessedCaseService.Series series = processedCaseService.capacitySeries(setup.owner(), setup.caseBatch()).getFirst();

        // the second measurement violates ck_case_capacity_measurement_water_capacity,
        // after the series and the first measurement were written
        assertThatThrownBy(() -> processedCaseService.addCapacitySeries(setup.owner(), setup.caseBatch(),
                LocalDate.of(2026, 10, 2), values("0.004", "0")))
                .isInstanceOf(DataIntegrityViolationException.class);
        // the same when the old measurements of a series were already deleted
        CaseCapacitySeries stored = capacitySeriesRepository.findByIdAndOwner(series.id(), setup.owner()).orElseThrow();
        assertThatThrownBy(() -> processedCaseService.replaceCapacitySeries(stored, values("0.004", "0")))
                .isInstanceOf(DataIntegrityViolationException.class);

        ProcessedCase after = processedCaseRepository.findByIdAndOwner(setup.caseBatch(), setup.owner()).orElseThrow();
        assertThat(after.getQuantity()).isEqualTo(100);
        assertThat(statistics.caseCapacity(setup.owner(), setup.caseBatch())).isEqualByComparingTo("0.0035");
        assertThat(processedCaseService.steps(setup.owner(), setup.caseBatch())).containsOnlyKeys(CaseStep.CLEAN);
        assertThat(processedCaseService.capacitySeries(setup.owner(), setup.caseBatch())).hasSize(1);
        assertThat(processedCaseService.capacities(setup.owner(), setup.caseBatch())).hasSize(3);
    }
}
