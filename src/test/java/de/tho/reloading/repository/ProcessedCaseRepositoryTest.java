package de.tho.reloading.repository;

import de.tho.reloading.entity.AppUser;
import de.tho.reloading.entity.Die;
import de.tho.reloading.entity.DiePart;
import de.tho.reloading.entity.ProcessedCase;
import de.tho.reloading.entity.Rifle;
import de.tho.reloading.utility.Calibration;
import de.tho.reloading.utility.DieKind;
import de.tho.reloading.utility.DiePartKind;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jdbc.test.autoconfigure.DataJdbcTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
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
public class ProcessedCaseRepositoryTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

    @Autowired
    private TestData data;

    @Autowired
    private ProcessedCaseRepository sut;

    @Autowired
    private DieRepository dies;

    @Autowired
    private DiePartRepository parts;

    @Test
    void shouldSaveAndFindByCasingLot() {
        Rifle rifle = data.rifle();
        ProcessedCase processedCase = data.newProcessedCase();
        processedCase.setTimesFired(2);
        processedCase.setFiredFrom(rifle.getId());
        processedCase.setCalibrationMethod(Calibration.SHOULDER_AND_NECK);
        processedCase.setSizingDie(die(processedCase.getOwner(), DieKind.SIZING));
        processedCase.setBushing(part(processedCase.getOwner(), DiePartKind.BUSHING));
        processedCase.setExpanderDie(die(processedCase.getOwner(), DieKind.EXPANDER));
        processedCase.setMandrel(part(processedCase.getOwner(), DiePartKind.MANDREL));

        sut.save(processedCase);

        List<ProcessedCase> found = sut.findByOwnerAndCasingLot(processedCase.getOwner(), processedCase.getCasingLot());

        assertThat(found).hasSize(1);
        ProcessedCase actual = found.getFirst();
        assertThat(actual.getId()).isNotNull();
        assertThat(actual.getQuantity()).isEqualTo(50);
        assertThat(actual.getProcessedOn()).isEqualTo(LocalDate.of(2026, 11, 1));
        assertThat(actual.getTimesFired()).isEqualTo(2);
        assertThat(actual.getFiredFrom()).isEqualTo(rifle.getId());
        assertThat(actual.getCaseLength()).isEqualByComparingTo(TestData.CASE_LENGTH);
        assertThat(actual.getCalibrationMethod()).isEqualTo(Calibration.SHOULDER_AND_NECK);
        assertThat(actual.getSizingDie()).isEqualTo(processedCase.getSizingDie());
        assertThat(actual.getExpanderDie()).isEqualTo(processedCase.getExpanderDie());
        assertThat(actual.getBushing()).isEqualTo(processedCase.getBushing());
        assertThat(actual.getMandrel()).isEqualTo(processedCase.getMandrel());
    }

    @Test
    void shouldSaveMinimalProcessedCase() {
        ProcessedCase saved = data.processedCase();

        ProcessedCase actual = sut.findByIdAndOwner(saved.getId(), saved.getOwner()).orElseThrow();
        assertThat(actual.getTimesFired()).isZero();
        assertThat(actual.getFiredFrom()).isNull();
        assertThat(actual.getCalibrationMethod()).isNull();
        assertThat(actual.getMandrel()).isNull();
    }

    @Test
    void shouldFindByFiredFrom() {
        Rifle rifle = data.rifle();
        ProcessedCase processedCase = data.newProcessedCase();
        processedCase.setTimesFired(1);
        processedCase.setFiredFrom(rifle.getId());
        sut.save(processedCase);

        assertThat(sut.findByOwnerAndFiredFrom(rifle.getOwner(), rifle.getId())).hasSize(1);
    }

    @Test
    void shouldRejectFiredCasesWithoutRifle() {
        ProcessedCase processedCase = data.newProcessedCase();
        processedCase.setTimesFired(1);

        assertThatThrownBy(() -> sut.save(processedCase))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_processed_case_fired_from");
    }

    @Test
    void shouldKeepABatchThatWasNotCounted() {
        ProcessedCase processedCase = data.newProcessedCase();
        processedCase.setQuantity(null);

        assertThat(sut.findById(sut.save(processedCase).getId())).get()
                .satisfies(stored -> assertThat(stored.getQuantity()).isNull());
    }

    @Test
    void shouldRejectEmptyBatch() {
        ProcessedCase processedCase = data.newProcessedCase();
        processedCase.setQuantity(0);

        assertThatThrownBy(() -> sut.save(processedCase))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_processed_case_quantity");
    }

    @Test
    void shouldRejectSizingDieWithoutCalibrationMethod() {
        ProcessedCase processedCase = data.newProcessedCase();
        processedCase.setSizingDie(die(processedCase.getOwner(), DieKind.SIZING));

        assertThatThrownBy(() -> sut.save(processedCase))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_processed_case_sizing_die");
    }

    @Test
    void shouldTakeOnlyADieOfItsKind() {
        ProcessedCase processedCase = data.newProcessedCase();
        processedCase.setCalibrationMethod(Calibration.FULL);
        processedCase.setSizingDie(die(processedCase.getOwner(), DieKind.SEATING));

        assertThatThrownBy(() -> sut.save(processedCase))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("fk_processed_case_sizing_die");
    }

    /** A die of this kind of the owner, in the caliber of the test data; an expander die for any caliber. */
    private java.util.UUID die(java.util.UUID owner, DieKind kind) {
        Die die = new Die();
        die.setOwner(owner);
        die.setKind(kind);
        die.setManufacturer(data.manufacturer("Hornady").getId());
        die.setModel(kind + " " + java.util.UUID.randomUUID());
        die.setCaliber(kind == DieKind.EXPANDER ? null : data.caliber().getId());
        die.setCalibration(kind == DieKind.SIZING ? Calibration.SHOULDER_AND_NECK : null);
        die.setBushing(kind == DieKind.SIZING);
        return dies.save(die).getId();
    }

    @Test
    void shouldRejectExpanderDieWithoutMandrel() {
        ProcessedCase processedCase = data.newProcessedCase();
        processedCase.setExpanderDie(die(processedCase.getOwner(), DieKind.EXPANDER));

        assertThatThrownBy(() -> sut.save(processedCase))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_processed_case_expander_die");
    }

    @Test
    void shouldTakeOnlyAPartOfItsKind() {
        ProcessedCase processedCase = data.newProcessedCase();
        processedCase.setBushing(part(processedCase.getOwner(), DiePartKind.MANDREL));

        assertThatThrownBy(() -> sut.save(processedCase))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("fk_processed_case_bushing");
    }

    /** A bushing or mandrel of the owner. */
    private java.util.UUID part(java.util.UUID owner, DiePartKind kind) {
        DiePart part = new DiePart();
        part.setOwner(owner);
        part.setKind(kind);
        part.setDiameter(new BigDecimal("0.00" + (kind == DiePartKind.BUSHING ? "734" : "667")));
        return parts.save(part).getId();
    }

    @Test
    void shouldHideProcessedCasesOfOtherUsers() {
        ProcessedCase processedCase = data.processedCase();
        AppUser other = data.otherOwner();

        assertThat(sut.findByOwner(processedCase.getOwner())).hasSize(1);
        assertThat(sut.findByOwner(other.getId())).isEmpty();
        assertThat(sut.findByIdAndOwner(processedCase.getId(), other.getId())).isEmpty();
    }

    @Test
    void shouldRejectCasingLotOfAnotherOwner() {
        ProcessedCase processedCase = data.newProcessedCase();
        processedCase.setOwner(data.otherOwner().getId());

        assertThatThrownBy(() -> sut.save(processedCase))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("fk_processed_case_casing_lot");
    }

    @Test
    void shouldRejectRifleOfAnotherOwner() {
        ProcessedCase processedCase = data.newProcessedCase();
        processedCase.setTimesFired(1);
        processedCase.setFiredFrom(data.rifle(data.otherOwner()).getId());

        assertThatThrownBy(() -> sut.save(processedCase))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("fk_processed_case_rifle");
    }
}
