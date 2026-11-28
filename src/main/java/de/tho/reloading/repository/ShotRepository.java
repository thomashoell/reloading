package de.tho.reloading.repository;

import de.tho.reloading.entity.Shot;
import org.springframework.data.jdbc.repository.query.Modifying;
import org.springframework.data.jdbc.repository.query.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface ShotRepository extends OwnedRepository<Shot> {

    List<Shot> findByOwnerAndVelocitySeriesOrderByNumber(UUID owner, UUID velocitySeries);

    @Modifying
    @Query("DELETE FROM shot WHERE owner = :owner AND velocity_series = :velocitySeries")
    void deleteByOwnerAndVelocitySeries(@Param("owner") UUID owner, @Param("velocitySeries") UUID velocitySeries);
}
