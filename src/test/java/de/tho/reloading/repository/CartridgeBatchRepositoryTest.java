package de.tho.reloading.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import de.tho.reloading.entity.AppUser;
import de.tho.reloading.entity.CartridgeBatch;
import de.tho.reloading.entity.Load;
import de.tho.reloading.entity.ProcessedCase;
import de.tho.reloading.entity.Shot;
import de.tho.reloading.entity.VelocitySeries;
import de.tho.reloading.entity.Rifle;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jdbc.test.autoconfigure.DataJdbcTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJdbcTest
@Testcontainers
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(TestData.class)
public class CartridgeBatchRepositoryTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TestData data;

    @Autowired
    private CartridgeBatchRepository sut;

    @Autowired
    private VelocitySeriesRepository seriesRepository;

    @Autowired
    private ShotRepository shotRepository;

    @Autowired
    private LoadRepository loadRepository;

    @Autowired
    private ProcessedCaseRepository processedCaseRepository;

    @Test
    void shouldSaveAndFindByLoadAndCaseBatch() {
        Rifle rifle = data.rifle();
        CartridgeBatch batch = data.newCartridgeBatch();
        batch.setRifle(rifle.getId());

        sut.save(batch);

        List<CartridgeBatch> found = sut.findByOwnerAndLoad(batch.getOwner(), batch.getLoad());
        assertThat(found).hasSize(1);
        CartridgeBatch actual = found.getFirst();
        assertThat(actual.getId()).isNotNull();
        assertThat(actual.getProcessedCase()).isEqualTo(batch.getProcessedCase());
        assertThat(actual.getBulletLot()).isEqualTo(batch.getBulletLot());
        assertThat(actual.getPowderLot()).isEqualTo(batch.getPowderLot());
        assertThat(actual.getPrimerLot()).isEqualTo(batch.getPrimerLot());
        assertThat(actual.getQuantity()).isEqualTo(20);
        assertThat(actual.getLoadedOn()).isEqualTo(LocalDate.of(2026, 11, 7));
        assertThat(actual.getRifle()).isEqualTo(rifle.getId());
        assertThat(sut.findByOwnerAndProcessedCase(batch.getOwner(), batch.getProcessedCase())).hasSize(1);
        assertThat(sut.countByOwnerAndLoad(batch.getOwner(), batch.getLoad())).isEqualTo(1);
        assertThat(sut.findByOwnerAndIdIn(batch.getOwner(), List.of(actual.getId()))).hasSize(1);
    }

    @Test
    void shouldPageNewestFirst() {
        CartridgeBatch first = data.cartridgeBatch();
        for (int day = 8; day <= 9; day++) {
            CartridgeBatch next = new CartridgeBatch();
            next.setOwner(first.getOwner());
            next.setLoad(first.getLoad());
            next.setProcessedCase(first.getProcessedCase());
            next.setBulletLot(first.getBulletLot());
            next.setPowderLot(first.getPowderLot());
            next.setPrimerLot(first.getPrimerLot());
            next.setQuantity(5);
            next.setLoadedOn(LocalDate.of(2026, 11, day));
            sut.save(next);
        }
        Sort newestFirst = Sort.by(Sort.Order.desc("loadedOn"), Sort.Order.desc("id"));

        List<CartridgeBatch> page = sut.findByOwner(first.getOwner(), PageRequest.of(0, 2, newestFirst));

        assertThat(sut.countByOwner(first.getOwner())).isEqualTo(3);
        assertThat(page).extracting(CartridgeBatch::getLoadedOn)
                .containsExactly(LocalDate.of(2026, 11, 9), LocalDate.of(2026, 11, 8));
        assertThat(sut.findByOwner(first.getOwner(), PageRequest.of(1, 2, newestFirst)))
                .extracting(CartridgeBatch::getId).containsExactly(first.getId());
    }

    @Test
    void shouldRejectNonPositiveQuantity() {
        CartridgeBatch batch = data.newCartridgeBatch();
        batch.setQuantity(0);

        assertThatThrownBy(() -> sut.save(batch))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_cartridge_batch_quantity");
    }

    @Test
    void shouldHideBatchesOfOtherUsers() {
        CartridgeBatch batch = data.cartridgeBatch();
        AppUser other = data.otherOwner();

        assertThat(sut.findByOwner(batch.getOwner())).hasSize(1);
        assertThat(sut.findByOwner(other.getId())).isEmpty();
        assertThat(sut.findByIdAndOwner(batch.getId(), other.getId())).isEmpty();
    }

    @Test
    void shouldRejectComponentsOfAnotherOwner() {
        CartridgeBatch batch = data.newCartridgeBatch();
        batch.setOwner(data.otherOwner().getId());

        assertThatThrownBy(() -> sut.save(batch))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("fk_cartridge_batch_");
    }

    private VelocitySeries series(CartridgeBatch batch, UUID load) {
        VelocitySeries series = new VelocitySeries();
        series.setOwner(batch.getOwner());
        series.setLoad(load);
        series.setRifle(data.rifle().getId());
        series.setCartridgeBatch(batch.getId());
        series.setMeasuredOn(LocalDate.of(2026, 11, 10));
        return series;
    }

    @Test
    void shouldKeepCollectedCasesWhenABatchIsDeletedAndDeleteASeriesWithItsShots() {
        CartridgeBatch batch = data.cartridgeBatch();
        VelocitySeries series = seriesRepository.save(series(batch, batch.getLoad()));
        Shot shot = new Shot();
        shot.setOwner(batch.getOwner());
        shot.setVelocitySeries(series.getId());
        shot.setNumber(1);
        shot.setVelocity(new BigDecimal("850"));
        shotRepository.save(shot);
        ProcessedCase collected = processedCaseRepository.findByIdAndOwner(batch.getProcessedCase(), batch.getOwner())
                .orElseThrow();
        collected.setId(null);
        collected = processedCaseRepository.save(collected);
        jdbc.update("INSERT INTO processed_case_source (processed_case, cartridge_batch, owner) VALUES (?, ?, ?)",
                collected.getId(), batch.getId(), batch.getOwner());
        assertThat(processedCaseRepository.countByOwnerAndSourceBatch(batch.getOwner(), batch.getId())).isEqualTo(1);
        assertThat(processedCaseRepository.findByOwnerAndSourceBatch(batch.getOwner(), batch.getId()))
                .extracting(ProcessedCase::getId).containsExactly(collected.getId());
        assertThat(seriesRepository.countByOwnerAndCartridgeBatch(batch.getOwner(), batch.getId())).isEqualTo(1);

        // a series goes with its shots
        seriesRepository.delete(series);
        assertThat(shotRepository.findByOwnerAndVelocitySeriesOrderByNumber(batch.getOwner(), series.getId())).isEmpty();
        assertThat(seriesRepository.countByOwnerAndCartridgeBatch(batch.getOwner(), batch.getId())).isZero();

        // without series the batch can go; collected cases stay and forget where they came from
        sut.delete(batch);
        assertThat(processedCaseRepository.findByIdAndOwner(collected.getId(), batch.getOwner())).isPresent();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM processed_case_source WHERE processed_case = ?",
                Long.class, collected.getId())).isZero();
    }

    @Test
    void shouldNotDeleteABatchThatHasSeries() {
        CartridgeBatch batch = data.cartridgeBatch();
        seriesRepository.save(series(batch, batch.getLoad()));

        assertThatThrownBy(() -> sut.delete(batch))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("fk_velocity_series_cartridge_batch");
    }

    @Test
    void shouldRejectASeriesWhoseLoadIsNotTheOneOfItsBatch() {
        CartridgeBatch batch = data.cartridgeBatch();
        // another recipe of the same user
        Load other = data.newLoad();
        other.setPowderCharge(new BigDecimal("0.0028"));
        other = loadRepository.save(other);
        VelocitySeries series = series(batch, other.getId());

        assertThatThrownBy(() -> seriesRepository.save(series))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("fk_velocity_series_cartridge_batch");
    }

    @Test
    void shouldPageSeriesOfOneLoadAndRejectRifleOfAnotherOwner() {
        CartridgeBatch batch = data.cartridgeBatch();
        UUID owner = batch.getOwner();
        UUID load = batch.getLoad();
        Rifle rifle = data.rifle();
        for (int day = 1; day <= 3; day++) {
            VelocitySeries series = new VelocitySeries();
            series.setOwner(owner);
            series.setLoad(load);
            series.setCartridgeBatch(batch.getId());
            series.setRifle(rifle.getId());
            series.setMeasuredOn(LocalDate.of(2026, 11, day));
            seriesRepository.save(series);
        }
        Sort newestFirst = Sort.by(Sort.Order.desc("measuredOn"), Sort.Order.desc("id"));

        assertThat(seriesRepository.countByOwnerAndLoad(owner, load)).isEqualTo(3);
        assertThat(seriesRepository.countByOwner(owner)).isEqualTo(3);
        assertThat(seriesRepository.findByOwnerAndLoad(owner, load, PageRequest.of(0, 2, newestFirst)))
                .extracting(VelocitySeries::getMeasuredOn)
                .containsExactly(LocalDate.of(2026, 11, 3), LocalDate.of(2026, 11, 2));
        assertThat(seriesRepository.findByOwner(owner, PageRequest.of(1, 2, newestFirst))).hasSize(1);

        VelocitySeries foreign = new VelocitySeries();
        foreign.setOwner(owner);
        foreign.setLoad(load);
        foreign.setCartridgeBatch(batch.getId());
        foreign.setRifle(data.rifle(data.otherOwner()).getId());
        foreign.setMeasuredOn(LocalDate.of(2026, 11, 4));
        assertThatThrownBy(() -> seriesRepository.save(foreign))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("fk_velocity_series_rifle");
    }

    @Test
    void shouldRejectASeriesWithoutABatch() {
        CartridgeBatch batch = data.cartridgeBatch();
        VelocitySeries series = series(batch, batch.getLoad());
        series.setCartridgeBatch(null);

        assertThatThrownBy(() -> seriesRepository.save(series))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("cartridge_batch");
    }
}
