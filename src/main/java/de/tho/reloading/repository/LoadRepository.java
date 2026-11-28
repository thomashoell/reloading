package de.tho.reloading.repository;

import de.tho.reloading.entity.Load;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

@Repository
public interface LoadRepository extends OwnedRepository<Load> {

    List<Load> findByOwnerAndRifle(UUID owner, UUID rifle);

    /** The loads with these ids, as far as they belong to the user. */
    List<Load> findByOwnerAndIdIn(UUID owner, Collection<UUID> ids);
}
