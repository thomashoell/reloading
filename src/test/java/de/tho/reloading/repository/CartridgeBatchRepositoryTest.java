package de.tho.reloading.repository;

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
    private TestData data;

    @Autowired
    private CartridgeBatchRepository sut;

    @Autowired
    private VelocitySeriesRepository seriesRepository;

    @Autowired
    private ShotRepository shotRepository;

    @Autowired
    private ProcessedCaseRepository processedCaseRepository;

    @Test
    void shouldSaveAndFindByLoadAndCaseBatch() {
        Rifle rifle = data.rifle();
        CartridgeBatch batch = data.newCartridgeBatch();
        batch.setRifle(rifle.getId());
        batch.setNotes("ladder test, step 3");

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
        assertThat(actual.getNotes()).isEqualTo("ladder test, step 3");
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

    @Test
    void shouldKeepSeriesAndCollectedCasesWhenABatchIsDeleted() {
        CartridgeBatch batch = data.cartridgeBatch();
        Rifle rifle = data.rifle();
        VelocitySeries series = new VelocitySeries();
        series.setOwner(batch.getOwner());
        series.setLoad(batch.getLoad());
        series.setRifle(rifle.getId());
        series.setCartridgeBatch(batch.getId());
        series.setMeasuredOn(LocalDate.of(2026, 11, 10));
        series = seriesRepository.save(series);
        Shot shot = new Shot();
        shot.setOwner(batch.getOwner());
        shot.setVelocitySeries(series.getId());
        shot.setNumber(1);
        shot.setVelocity(new BigDecimal("850"));
        shotRepository.save(shot);
        ProcessedCase collected = processedCaseRepository.findByIdAndOwner(batch.getProcessedCase(), batch.getOwner())
                .orElseThrow();
        collected.setId(null);
        collected.setSourceBatch(batch.getId());
        collected = processedCaseRepository.save(collected);

        sut.delete(batch);

        VelocitySeries kept = seriesRepository.findByIdAndOwner(series.getId(), batch.getOwner()).orElseThrow();
        assertThat(kept.getCartridgeBatch()).isNull();
        assertThat(kept.getLoad()).isEqualTo(batch.getLoad());
        assertThat(shotRepository.findByOwnerAndVelocitySeriesOrderByNumber(batch.getOwner(), series.getId())).hasSize(1);
        assertThat(processedCaseRepository.findByIdAndOwner(collected.getId(), batch.getOwner()).orElseThrow()
                .getSourceBatch()).isNull();

        // a series goes with its shots; a load with series stays
        seriesRepository.delete(kept);
        assertThat(shotRepository.findByOwnerAndVelocitySeriesOrderByNumber(batch.getOwner(), series.getId())).isEmpty();
    }

    @Test
    void shouldPageSeriesOfOneLoadAndRejectRifleOfAnotherOwner() {
        Load load = data.load();
        Rifle rifle = data.rifle();
        for (int day = 1; day <= 3; day++) {
            VelocitySeries series = new VelocitySeries();
            series.setOwner(load.getOwner());
            series.setLoad(load.getId());
            series.setRifle(rifle.getId());
            series.setMeasuredOn(LocalDate.of(2026, 11, day));
            seriesRepository.save(series);
        }
        Sort newestFirst = Sort.by(Sort.Order.desc("measuredOn"), Sort.Order.desc("id"));

        assertThat(seriesRepository.countByOwnerAndLoad(load.getOwner(), load.getId())).isEqualTo(3);
        assertThat(seriesRepository.countByOwner(load.getOwner())).isEqualTo(3);
        assertThat(seriesRepository.findByOwnerAndLoad(load.getOwner(), load.getId(), PageRequest.of(0, 2, newestFirst)))
                .extracting(VelocitySeries::getMeasuredOn)
                .containsExactly(LocalDate.of(2026, 11, 3), LocalDate.of(2026, 11, 2));
        assertThat(seriesRepository.findByOwner(load.getOwner(), PageRequest.of(1, 2, newestFirst))).hasSize(1);

        VelocitySeries foreign = new VelocitySeries();
        foreign.setOwner(load.getOwner());
        foreign.setLoad(load.getId());
        foreign.setRifle(data.rifle(data.otherOwner()).getId());
        foreign.setMeasuredOn(LocalDate.of(2026, 11, 4));
        assertThatThrownBy(() -> seriesRepository.save(foreign))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("fk_velocity_series_rifle");
    }
}
