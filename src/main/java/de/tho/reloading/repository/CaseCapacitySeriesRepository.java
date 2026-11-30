package de.tho.reloading.repository;

import de.tho.reloading.entity.CaseCapacitySeries;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface CaseCapacitySeriesRepository extends OwnedRepository<CaseCapacitySeries> {

    /** Oldest first. */
    List<CaseCapacitySeries> findByOwnerAndProcessedCaseOrderByCreatedOnAscIdAsc(UUID owner, UUID processedCase);
}
