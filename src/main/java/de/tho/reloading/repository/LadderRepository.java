package de.tho.reloading.repository;

import de.tho.reloading.entity.Ladder;
import org.springframework.data.jdbc.repository.query.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

/** Ladders of the users; their steps are loads and cartridge batches that point to them. */
@Repository
public interface LadderRepository extends OwnedRepository<Ladder> {

    /** The ladders of the owner made of this case batch or lot. */
    @Query("""
            SELECT * FROM ladder
             WHERE owner = :owner AND :made IN (processed_case, bullet_lot, powder_lot, primer_lot)
            """)
    List<Ladder> findMadeOf(@Param("owner") UUID owner, @Param("made") UUID made);
}
