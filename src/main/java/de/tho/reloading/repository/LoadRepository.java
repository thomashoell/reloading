package de.tho.reloading.repository;

import de.tho.reloading.entity.Load;
import org.springframework.data.jdbc.repository.query.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

@Repository
public interface LoadRepository extends OwnedRepository<Load> {

    List<Load> findByOwnerAndRifle(UUID owner, UUID rifle);

    /** The loads of the user that are no step of a ladder: what the user sees as their loads. */
    List<Load> findByOwnerAndLadderIsNull(UUID owner);

    /** The loads of all users that are no step of a ladder. */
    List<Load> findByLadderIsNull();

    /** The steps of a ladder, in their order. */
    List<Load> findByOwnerAndLadderOrderByLadderStep(UUID owner, UUID ladder);

    /** The loads with these ids, as far as they belong to the user. */
    List<Load> findByOwnerAndIdIn(UUID owner, Collection<UUID> ids);

    /** The loads of the owner that are no step of a ladder and are made of this case batch or lot. */
    @Query("""
            SELECT * FROM load
             WHERE owner = :owner AND ladder IS NULL
               AND :made IN (processed_case, bullet_lot, powder_lot, primer_lot)
            """)
    List<Load> findMadeOf(@Param("owner") UUID owner, @Param("made") UUID made);

    /** Loads and ladders of the owner made of this case batch or lot of bullet, powder or primer. */
    @Query("""
            SELECT (SELECT count(*) FROM load
                     WHERE owner = :owner AND :made IN (processed_case, bullet_lot, powder_lot, primer_lot))
                 + (SELECT count(*) FROM ladder
                     WHERE owner = :owner AND :made IN (processed_case, bullet_lot, powder_lot, primer_lot))
            """)
    long countRecipesMadeOf(@Param("owner") UUID owner, @Param("made") UUID made);

    /** Loads and ladders of the owner made of a case batch of this casing lot. */
    @Query("""
            SELECT (SELECT count(*) FROM load JOIN processed_case ON processed_case.id = load.processed_case
                     WHERE load.owner = :owner AND processed_case.casing_lot = :casingLot)
                 + (SELECT count(*) FROM ladder JOIN processed_case ON processed_case.id = ladder.processed_case
                     WHERE ladder.owner = :owner AND processed_case.casing_lot = :casingLot)
            """)
    long countRecipesMadeOfCasingLot(@Param("owner") UUID owner, @Param("casingLot") UUID casingLot);
}
