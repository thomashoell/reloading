package de.tho.reloading.repository;

import de.tho.reloading.entity.LandsMeasurement;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface LandsMeasurementRepository extends OwnedRepository<LandsMeasurement> {

    /** The measurements of a rifle and a bullet, latest first. */
    List<LandsMeasurement> findByOwnerAndRifleAndBulletOrderByMeasuredOnDescIdDesc(UUID owner, UUID rifle, UUID bullet);

    List<LandsMeasurement> findByOwnerAndRifle(UUID owner, UUID rifle);
}
