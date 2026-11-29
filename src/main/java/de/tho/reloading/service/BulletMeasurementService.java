package de.tho.reloading.service;

import de.tho.reloading.entity.BulletMeasurement;
import de.tho.reloading.repository.BulletMeasurementRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * The bullets of a bullet lot that were weighed and measured. The weights and the lengths are two series:
 * the first weight and the first length share a row, and so on; the longer series goes on alone.
 * Every method expects a lot of this owner.
 */
@Service
public class BulletMeasurementService {

    private final BulletMeasurementRepository repository;

    public BulletMeasurementService(BulletMeasurementRepository repository) {
        this.repository = repository;
    }

    /** The weights measured in the lot in kilograms, in the order they were taken. */
    public List<BigDecimal> weights(UUID owner, UUID bulletLot) {
        return repository.findByOwnerAndBulletLotOrderByNumber(owner, bulletLot).stream()
                .map(BulletMeasurement::getWeight).filter(Objects::nonNull).toList();
    }

    /** The lengths measured in the lot in meters, in the order they were taken. */
    public List<BigDecimal> lengths(UUID owner, UUID bulletLot) {
        return repository.findByOwnerAndBulletLotOrderByNumber(owner, bulletLot).stream()
                .map(BulletMeasurement::getLength).filter(Objects::nonNull).toList();
    }

    /**
     * Replaces the measurements of the lot; all or nothing.
     *
     * @param weights in kilograms; may be empty
     * @param lengths in meters; may be empty
     */
    @Transactional
    public void replace(UUID owner, UUID bulletLot, List<BigDecimal> weights, List<BigDecimal> lengths) {
        repository.deleteByOwnerAndBulletLot(owner, bulletLot);
        for (int index = 0; index < Math.max(weights.size(), lengths.size()); index++) {
            BulletMeasurement measurement = new BulletMeasurement();
            measurement.setOwner(owner);
            measurement.setBulletLot(bulletLot);
            measurement.setNumber(index + 1);
            measurement.setWeight(index < weights.size() ? weights.get(index) : null);
            measurement.setLength(index < lengths.size() ? lengths.get(index) : null);
            repository.save(measurement);
        }
    }
}
