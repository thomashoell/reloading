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

    List<BulletMeasurement> findByOwnerAndBulletLotOrderByNumber(UUID owner, UUID bulletLot);

    @Modifying
    @Query("DELETE FROM bullet_measurement WHERE owner = :owner AND bullet_lot = :bulletLot")
    void deleteByOwnerAndBulletLot(@Param("owner") UUID owner, @Param("bulletLot") UUID bulletLot);
}
