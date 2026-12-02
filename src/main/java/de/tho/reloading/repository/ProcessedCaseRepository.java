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

    /** One page of the entries of all users. */
    List<ProcessedCase> findAllBy(Pageable pageable);

    long count();

    /** One page of the batches that are in progress. */
    List<ProcessedCase> findByOwnerAndCompletedOnIsNull(UUID owner, Pageable pageable);

    long countByOwnerAndCompletedOnIsNull(UUID owner);

    /** One page of the batches that are completed. */
    List<ProcessedCase> findByOwnerAndCompletedOnIsNotNull(UUID owner, Pageable pageable);

    long countByOwnerAndCompletedOnIsNotNull(UUID owner);

    /** The same for the batches of all users. */
    List<ProcessedCase> findByCompletedOnIsNull(Pageable pageable);

    long countByCompletedOnIsNull();

    List<ProcessedCase> findByCompletedOnIsNotNull(Pageable pageable);

    long countByCompletedOnIsNotNull();

    /** The batch with this short code, see ShortCode. */
    Optional<ProcessedCase> findByCode(String code);

    List<ProcessedCase> findByOwnerAndCasingLot(UUID owner, UUID casingLot);

    List<ProcessedCase> findByOwnerAndFiredFrom(UUID owner, UUID firedFrom);

    long countByOwnerAndCasingLot(UUID owner, UUID casingLot);

    /** Case batches made of the fired cases of this cartridge batch. */
    long countByOwnerAndSourceBatch(UUID owner, UUID sourceBatch);

    /** The batches of cases collected from the cartridges of a batch. */
    List<ProcessedCase> findByOwnerAndSourceBatch(UUID owner, UUID sourceBatch);

    long countByOwnerAndFiredFrom(UUID owner, UUID firedFrom);

    long countByOwnerAndSizingDie(UUID owner, UUID sizingDie);

    long countByOwnerAndExpanderDie(UUID owner, UUID expanderDie);

    long countByOwnerAndBushing(UUID owner, UUID bushing);

    long countByOwnerAndMandrel(UUID owner, UUID mandrel);
}
