package de.tho.reloading.repository;

import de.tho.reloading.entity.CartridgeBatch;
import org.springframework.data.domain.Pageable;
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

    long countByOwnerAndLoad(UUID owner, UUID load);

    /** The batch with this short code, see ShortCode. */
    Optional<CartridgeBatch> findByCode(String code);

    List<CartridgeBatch> findByOwnerAndLoad(UUID owner, UUID load);

    List<CartridgeBatch> findByOwnerAndProcessedCase(UUID owner, UUID processedCase);

    /** The batches with these ids, as far as they belong to the user. */
    List<CartridgeBatch> findByOwnerAndIdIn(UUID owner, Collection<UUID> ids);
}
