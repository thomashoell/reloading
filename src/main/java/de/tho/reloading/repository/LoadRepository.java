package de.tho.reloading.repository;

import de.tho.reloading.entity.Load;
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
}
