package de.tho.reloading.repository;

import de.tho.reloading.entity.ProcessedCase;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;

import java.util.List;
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

    List<ProcessedCase> findByOwnerAndCasingLot(UUID owner, UUID casingLot);

    List<ProcessedCase> findByOwnerAndFiredFrom(UUID owner, UUID firedFrom);
}
