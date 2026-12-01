package de.tho.reloading.repository;

import de.tho.reloading.entity.AppUser;
import de.tho.reloading.entity.Load;
import de.tho.reloading.entity.Rifle;
import org.junit.jupiter.api.Test;
import de.tho.reloading.entity.Bullet;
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
public class LoadRepositoryTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

    @Autowired
    private TestData data;

    @Autowired
    private LoadRepository sut;

    @Autowired
    private BulletRepository bullets;

    @Test
    void shouldSaveAndFindRecipe() {
        Rifle rifle = data.rifle();
        Load load = data.newLoad();
        load.setBaseToOgive(new BigDecimal("0.0561"));
        load.setRifle(rifle.getId());

        sut.save(load);

        List<Load> found = sut.findByOwnerAndRifle(load.getOwner(), rifle.getId());
        assertThat(found).hasSize(1);
        Load actual = found.getFirst();
        assertThat(actual.getId()).isNotNull();
        assertThat(actual.getCasing()).isEqualTo(load.getCasing());
        assertThat(actual.getBullet()).isEqualTo(load.getBullet());
        assertThat(actual.getPowder()).isEqualTo(load.getPowder());
        assertThat(actual.getPrimer()).isEqualTo(load.getPrimer());
        assertThat(actual.getPowderCharge()).isEqualByComparingTo(TestData.POWDER_CHARGE);
        assertThat(actual.getOverallLength()).isEqualByComparingTo(TestData.OVERALL_LENGTH);
        assertThat(actual.getBaseToOgive()).isEqualByComparingTo("0.0561");
        assertThat(sut.findByOwnerAndIdIn(load.getOwner(), List.of(actual.getId()))).hasSize(1);
    }

    @Test
    void shouldHaveEveryRecipeOncePerUser() {
        data.load();

        // a little more powder is another recipe
        Load heavier = data.newLoad();
        heavier.setPowderCharge(TestData.POWDER_CHARGE.add(new BigDecimal("0.00001")));
        assertThat(sut.save(heavier).getId()).isNotNull();

        // the same recipe again, also without base to ogive and rifle, and with the charge written differently.
        // Last in this test: the violation aborts the transaction the test runs in.
        Load same = data.newLoad();
        same.setPowderCharge(TestData.POWDER_CHARGE.setScale(15));
        assertThatThrownBy(() -> sut.save(same))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("uk_load_recipe");
    }

    @Test
    void shouldRejectNonPositivePowderCharge() {
        Load load = data.newLoad();
        load.setPowderCharge(BigDecimal.ZERO);

        assertThatThrownBy(() -> sut.save(load))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_load_powder_charge");
    }

    @Test
    void shouldRejectLoadWithoutPrimer() {
        Load load = data.newLoad();
        load.setPrimer(null);

        assertThatThrownBy(() -> sut.save(load))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void shouldHideLoadsOfOtherUsers() {
        Load load = data.load();
        AppUser other = data.otherOwner();

        assertThat(sut.findByOwner(load.getOwner())).hasSize(1);
        assertThat(sut.findByOwner(other.getId())).isEmpty();
        assertThat(sut.findByIdAndOwner(load.getId(), other.getId())).isEmpty();
        assertThat(sut.findByOwnerAndIdIn(other.getId(), List.of(load.getId()))).isEmpty();
    }

    @Test
    void shouldRejectRifleOfAnotherOwner() {
        Load load = data.newLoad();
        load.setRifle(data.rifle(data.otherOwner()).getId());

        assertThatThrownBy(() -> sut.save(load))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("fk_load_rifle");
    }

    @Test
    void shouldBeMadeOfLotsOfItsProducts() {
        Load load = data.newLoad();
        load.setProcessedCase(data.processedCase().getId());
        load.setBulletLot(data.bulletLot().getId());
        load.setPowderLot(data.powderLot().getId());
        load.setPrimerLot(data.primerLot().getId());
        Load saved = sut.save(load);
        assertThat(sut.findById(saved.getId())).get().satisfies(actual -> {
            assertThat(actual.hasLots()).isTrue();
            assertThat(actual.getBulletLot()).isEqualTo(load.getBulletLot());
        });
        assertThat(sut.countRecipesMadeOf(load.getOwner(), load.getPowderLot())).isEqualTo(1);
        assertThat(sut.countRecipesMadeOf(load.getOwner(), load.getProcessedCase())).isEqualTo(1);

        // a lot of another bullet than the one of the load. Last in this test: the violation aborts the transaction
        Load other = data.newLoad();
        other.setPowderCharge(TestData.POWDER_CHARGE.add(new BigDecimal("0.00001")));
        other.setBullet(bullets.findAll().stream().map(Bullet::getId)
                .filter(id -> !id.equals(load.getBullet())).findFirst().orElseThrow());
        other.setProcessedCase(load.getProcessedCase());
        other.setBulletLot(load.getBulletLot());
        other.setPowderLot(load.getPowderLot());
        other.setPrimerLot(load.getPrimerLot());
        assertThatThrownBy(() -> sut.save(other))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("fk_load_bullet_lot");
    }

    @Test
    void shouldHaveAllLotsOrNone() {
        Load load = data.newLoad();
        load.setBulletLot(data.bulletLot().getId());

        assertThatThrownBy(() -> sut.save(load))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_load_lots");
    }
}
