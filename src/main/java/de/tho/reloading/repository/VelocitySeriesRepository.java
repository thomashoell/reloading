package de.tho.reloading.repository;

import de.tho.reloading.entity.VelocitySeries;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jdbc.repository.query.Modifying;
import org.springframework.data.jdbc.repository.query.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface VelocitySeriesRepository extends OwnedRepository<VelocitySeries> {

    /** One page of the series of a user; series keep growing, so lists do not fetch all of them. */
    List<VelocitySeries> findByOwner(UUID owner, Pageable pageable);

    long countByOwner(UUID owner);

    /** One page of the entries of all users. */
    List<VelocitySeries> findAllBy(Pageable pageable);

    long count();

    /** One page of the series of one load. */
    List<VelocitySeries> findByOwnerAndLoad(UUID owner, UUID load, Pageable pageable);

    long countByOwnerAndLoad(UUID owner, UUID load);

    /** A cartridge batch with series can't be deleted. */
    long countByOwnerAndCartridgeBatch(UUID owner, UUID cartridgeBatch);

    /** The series shot with the cartridges of a batch, oldest first. */
    List<VelocitySeries> findByOwnerAndCartridgeBatchOrderByMeasuredOnAscIdAsc(UUID owner, UUID cartridgeBatch);

    long countByOwnerAndRifle(UUID owner, UUID rifle);

    /** All series of one load, for the chart over the whole load. */
    List<VelocitySeries> findByOwnerAndLoad(UUID owner, UUID load);
}
