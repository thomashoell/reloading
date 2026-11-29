package de.tho.reloading.repository;

import de.tho.reloading.entity.ProcessedCase;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jdbc.repository.query.Modifying;
import org.springframework.data.jdbc.repository.query.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ProcessedCaseRepository extends OwnedRepository<ProcessedCase> {

    /** One page of the batches of a user; batches keep growing, so the list does not fetch all of them. */
    List<ProcessedCase> findByOwner(UUID owner, Pageable pageable);

    long countByOwner(UUID owner);

    /** One page of the batches that are in progress. */
    List<ProcessedCase> findByOwnerAndCompletedOnIsNull(UUID owner, Pageable pageable);

    long countByOwnerAndCompletedOnIsNull(UUID owner);

    /** One page of the batches that are completed. */
    List<ProcessedCase> findByOwnerAndCompletedOnIsNotNull(UUID owner, Pageable pageable);

    long countByOwnerAndCompletedOnIsNotNull(UUID owner);

    /**
     * Sets the case capacity of a batch to the median of its measurements: half of them are below it, half
     * above, so one outlier does not move it. A batch without measurements has no case capacity.
     */
    @Modifying
    @Query("""
            UPDATE processed_case
               SET water_capacity = (SELECT CAST(percentile_cont(0.5) WITHIN GROUP (ORDER BY water_capacity) AS numeric)
                                       FROM case_capacity_measurement
                                      WHERE owner = :owner AND processed_case = :id)
             WHERE owner = :owner AND id = :id
            """)
    void recalculateWaterCapacity(@Param("owner") UUID owner, @Param("id") UUID id);

    /** The batch with this short code, see ShortCode. */
    Optional<ProcessedCase> findByOwnerAndCode(UUID owner, String code);

    List<ProcessedCase> findByOwnerAndCasingLot(UUID owner, UUID casingLot);

    List<ProcessedCase> findByOwnerAndFiredFrom(UUID owner, UUID firedFrom);
}
