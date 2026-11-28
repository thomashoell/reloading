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

    List<CaseCapacityMeasurement> findByOwnerAndProcessedCaseOrderByNumber(UUID owner, UUID processedCase);

    @Modifying
    @Query("DELETE FROM case_capacity_measurement WHERE owner = :owner AND processed_case = :processedCase")
    void deleteByOwnerAndProcessedCase(@Param("owner") UUID owner, @Param("processedCase") UUID processedCase);
}
