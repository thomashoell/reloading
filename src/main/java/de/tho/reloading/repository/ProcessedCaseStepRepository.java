package de.tho.reloading.repository;

import de.tho.reloading.entity.ProcessedCaseStep;
import org.springframework.data.jdbc.repository.query.Modifying;
import org.springframework.data.jdbc.repository.query.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

@Repository
public interface ProcessedCaseStepRepository extends OwnedRepository<ProcessedCaseStep> {

    List<ProcessedCaseStep> findByOwnerAndProcessedCase(UUID owner, UUID processedCase);

    /** The steps of these batches, as far as they belong to the user. */
    List<ProcessedCaseStep> findByOwnerAndProcessedCaseIn(UUID owner, Collection<UUID> processedCases);

    @Modifying
    @Query("DELETE FROM processed_case_step WHERE owner = :owner AND processed_case = :processedCase")
    void deleteByOwnerAndProcessedCase(@Param("owner") UUID owner, @Param("processedCase") UUID processedCase);
}
