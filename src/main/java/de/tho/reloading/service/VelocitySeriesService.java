package de.tho.reloading.service;

import de.tho.reloading.entity.Shot;
import de.tho.reloading.entity.VelocitySeries;
import de.tho.reloading.repository.ShotRepository;
import de.tho.reloading.repository.VelocitySeriesRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * A velocity series together with its shots. Number of shots, mean velocity, standard deviation and extreme
 * spread are not stored; StatisticsRepository calculates them from the shots.
 * Every method expects a series whose owner is set from the login.
 */
@Service
public class VelocitySeriesService {

    private final VelocitySeriesRepository repository;
    private final ShotRepository shotRepository;

    public VelocitySeriesService(VelocitySeriesRepository repository, ShotRepository shotRepository) {
        this.repository = repository;
        this.shotRepository = shotRepository;
    }

    /** The velocities of the series in meters per second, in the order they were shot. */
    public List<BigDecimal> velocities(UUID owner, UUID series) {
        return shotRepository.findByOwnerAndVelocitySeriesOrderByNumber(owner, series).stream()
                .map(Shot::getVelocity)
                .toList();
    }

    /**
     * Saves the series and replaces its shots; all or nothing.
     *
     * @param velocities in meters per second, in the order they were shot
     */
    @Transactional
    public VelocitySeries save(VelocitySeries series, List<BigDecimal> velocities) {
        VelocitySeries saved = repository.save(series);
        shotRepository.deleteByOwnerAndVelocitySeries(saved.getOwner(), saved.getId());
        int number = 1;
        for (BigDecimal velocity : velocities) {
            Shot shot = new Shot();
            shot.setOwner(saved.getOwner());
            shot.setVelocitySeries(saved.getId());
            shot.setNumber(number++);
            shot.setVelocity(velocity);
            shotRepository.save(shot);
        }
        return saved;
    }
}
