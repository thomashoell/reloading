package de.tho.reloading.repository;

import de.tho.reloading.entity.BulletMeasurement;
import org.springframework.data.jdbc.repository.query.Modifying;
import org.springframework.data.jdbc.repository.query.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface BulletMeasurementRepository extends OwnedRepository<BulletMeasurement> {

    /** All series of the lot, oldest series first. */
    List<BulletMeasurement> findByOwnerAndBulletLotOrderBySeriesAscNumberAsc(UUID owner, UUID bulletLot);

    List<BulletMeasurement> findByOwnerAndSeriesOrderByNumber(UUID owner, UUID series);

    @Modifying
    @Query("DELETE FROM bullet_measurement WHERE owner = :owner AND series = :series")
    void deleteByOwnerAndSeries(@Param("owner") UUID owner, @Param("series") UUID series);
}
