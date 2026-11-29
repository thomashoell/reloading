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

    /** One page of the series of one load. */
    List<VelocitySeries> findByOwnerAndLoad(UUID owner, UUID load, Pageable pageable);

    long countByOwnerAndLoad(UUID owner, UUID load);

    /**
     * Sets number of shots, mean, standard deviation and extreme spread of a series from its shots.
     * A series without shots keeps what it has.
     */
    @Modifying
    @Query("""
            UPDATE velocity_series
               SET shot_count = figures.shots, velocity_mean = figures.mean, velocity_sd = figures.sd,
                   velocity_es = figures.es
              FROM (SELECT count(*) AS shots, round(avg(velocity), 2) AS mean, round(stddev_pop(velocity), 2) AS sd,
                           max(velocity) - min(velocity) AS es
                      FROM shot
                     WHERE owner = :owner AND velocity_series = :id) AS figures
             WHERE velocity_series.owner = :owner AND velocity_series.id = :id AND figures.shots > 0
            """)
    void recalculate(@Param("owner") UUID owner, @Param("id") UUID id);

    /** A cartridge batch with series can't be deleted. */
    long countByOwnerAndCartridgeBatch(UUID owner, UUID cartridgeBatch);

    /** All series of one load, for the chart over the whole load. */
    List<VelocitySeries> findByOwnerAndLoad(UUID owner, UUID load);
}
