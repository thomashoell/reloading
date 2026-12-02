package de.tho.reloading.repository;

import de.tho.reloading.entity.CartridgeBatch;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jdbc.repository.query.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface CartridgeBatchRepository extends OwnedRepository<CartridgeBatch> {

    /** One page of the batches of a user; batches keep growing, so lists do not fetch all of them. */
    List<CartridgeBatch> findByOwner(UUID owner, Pageable pageable);

    long countByOwner(UUID owner);

    /** One page of the entries of all users. */
    List<CartridgeBatch> findAllBy(Pageable pageable);

    long count();

    /** One page of the batches of a user that are no step of a ladder. */
    List<CartridgeBatch> findByOwnerAndLadderIsNull(UUID owner, Pageable pageable);

    long countByOwnerAndLadderIsNull(UUID owner);

    /** One page of the batches of all users that are no step of a ladder. */
    List<CartridgeBatch> findAllByLadderIsNull(Pageable pageable);

    long countByLadderIsNull();

    /** The batches of the steps of a ladder. */
    List<CartridgeBatch> findByOwnerAndLadder(UUID owner, UUID ladder);

    long countByOwnerAndLoad(UUID owner, UUID load);

    /** Cartridge batches loaded into cases of this casing lot. */
    @Query("""
            SELECT count(*) FROM cartridge_batch
              JOIN processed_case ON processed_case.id = cartridge_batch.processed_case
             WHERE cartridge_batch.owner = :owner AND processed_case.casing_lot = :casingLot
            """)
    long countByOwnerAndCasingLot(@Param("owner") UUID owner, @Param("casingLot") UUID casingLot);

    long countByOwnerAndBulletLot(UUID owner, UUID bulletLot);

    List<CartridgeBatch> findByOwnerAndBulletLot(UUID owner, UUID bulletLot);

    List<CartridgeBatch> findByOwnerAndPowderLot(UUID owner, UUID powderLot);

    List<CartridgeBatch> findByOwnerAndPrimerLot(UUID owner, UUID primerLot);

    long countByOwnerAndPowderLot(UUID owner, UUID powderLot);

    long countByOwnerAndPrimerLot(UUID owner, UUID primerLot);

    long countByOwnerAndRifle(UUID owner, UUID rifle);

    long countByOwnerAndSeatingDie(UUID owner, UUID seatingDie);

    long countByOwnerAndCrimpDie(UUID owner, UUID crimpDie);

    long countByOwnerAndSeatingStem(UUID owner, UUID seatingStem);

    /** The batch with this short code, see ShortCode. */
    Optional<CartridgeBatch> findByCode(String code);

    List<CartridgeBatch> findByOwnerAndLoad(UUID owner, UUID load);

    List<CartridgeBatch> findByOwnerAndProcessedCase(UUID owner, UUID processedCase);

    /** The batches with these ids, as far as they belong to the user. */
    List<CartridgeBatch> findByOwnerAndIdIn(UUID owner, Collection<UUID> ids);
}
