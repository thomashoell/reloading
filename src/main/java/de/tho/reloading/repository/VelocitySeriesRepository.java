package de.tho.reloading.repository;

import de.tho.reloading.entity.VelocitySeries;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface VelocitySeriesRepository extends OwnedRepository<VelocitySeries> {

    /** One page of the series of a user; series keep growing, so lists do not fetch all of them. */
    List<VelocitySeries> findByOwner(UUID owner, Pageable pageable);

    long countByOwner(UUID owner);

    /** One page of the series of one load. */
    List<VelocitySeries> findByOwnerAndLoad(UUID owner, UUID load, Pageable pageable);

    long countByOwnerAndLoad(UUID owner, UUID load);

    /** All series of one load, for figures over the whole load. */
    List<VelocitySeries> findByOwnerAndLoad(UUID owner, UUID load);
}
