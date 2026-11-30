package de.tho.reloading.repository;

import de.tho.reloading.entity.BulletMeasurementSeries;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface BulletMeasurementSeriesRepository extends OwnedRepository<BulletMeasurementSeries> {

    /** Oldest first. */
    List<BulletMeasurementSeries> findByOwnerAndBulletLotOrderByCreatedOnAscIdAsc(UUID owner, UUID bulletLot);
}
