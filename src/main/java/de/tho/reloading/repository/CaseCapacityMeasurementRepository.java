package de.tho.reloading.repository;

import de.tho.reloading.entity.CaseCapacityMeasurement;
import org.springframework.data.jdbc.repository.query.Modifying;
import org.springframework.data.jdbc.repository.query.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface CaseCapacityMeasurementRepository extends OwnedRepository<CaseCapacityMeasurement> {

    /** All series of the batch, oldest series first. */
    List<CaseCapacityMeasurement> findByOwnerAndProcessedCaseOrderBySeriesAscNumberAsc(UUID owner, UUID processedCase);

    List<CaseCapacityMeasurement> findByOwnerAndSeriesOrderByNumber(UUID owner, UUID series);

    @Modifying
    @Query("DELETE FROM case_capacity_measurement WHERE owner = :owner AND series = :series")
    void deleteByOwnerAndSeries(@Param("owner") UUID owner, @Param("series") UUID series);
}
