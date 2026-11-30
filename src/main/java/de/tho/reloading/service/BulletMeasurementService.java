package de.tho.reloading.service;

import de.tho.reloading.entity.BulletMeasurement;
import de.tho.reloading.entity.BulletMeasurementSeries;
import de.tho.reloading.repository.BulletMeasurementRepository;
import de.tho.reloading.repository.BulletMeasurementSeriesRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * The bullets of a bullet lot that were weighed and measured, in series: each time the lot is measured, a series
 * of its own with the day it was created. Within a series the weights and the lengths are two columns: the
 * first weight and the first length share a row, and so on; the longer column goes on alone. What the lot weighs
 * and how long its bullets are is the median over all series.
 * Every method expects a lot of this owner.
 */
@Service
public class BulletMeasurementService {

    /** A series: the day it was created, its weights in kilograms and its lengths in meters. */
    public record Series(UUID id, LocalDate createdOn, List<BigDecimal> weights, List<BigDecimal> lengths) {
    }

    private final BulletMeasurementRepository repository;
    private final BulletMeasurementSeriesRepository seriesRepository;

    public BulletMeasurementService(BulletMeasurementRepository repository,
                                    BulletMeasurementSeriesRepository seriesRepository) {
        this.repository = repository;
        this.seriesRepository = seriesRepository;
    }

    /** All weights measured in the lot in kilograms, series by series. */
    public List<BigDecimal> weights(UUID owner, UUID bulletLot) {
        return repository.findByOwnerAndBulletLotOrderBySeriesAscNumberAsc(owner, bulletLot).stream()
                .map(BulletMeasurement::getWeight).filter(Objects::nonNull).toList();
    }

    /** All lengths measured in the lot in meters, series by series. */
    public List<BigDecimal> lengths(UUID owner, UUID bulletLot) {
        return repository.findByOwnerAndBulletLotOrderBySeriesAscNumberAsc(owner, bulletLot).stream()
                .map(BulletMeasurement::getLength).filter(Objects::nonNull).toList();
    }

    /** The series of the lot, oldest first. */
    public List<Series> series(UUID owner, UUID bulletLot) {
        return seriesRepository.findByOwnerAndBulletLotOrderByCreatedOnAscIdAsc(owner, bulletLot).stream()
                .map(series -> {
                    List<BulletMeasurement> rows = repository.findByOwnerAndSeriesOrderByNumber(owner, series.getId());
                    return new Series(series.getId(), series.getCreatedOn(),
                            rows.stream().map(BulletMeasurement::getWeight).filter(Objects::nonNull).toList(),
                            rows.stream().map(BulletMeasurement::getLength).filter(Objects::nonNull).toList());
                })
                .toList();
    }

    /**
     * A new series; all or nothing.
     *
     * @param weights in kilograms; may be empty
     * @param lengths in meters; may be empty, but not both
     */
    @Transactional
    public BulletMeasurementSeries add(UUID owner, UUID bulletLot, LocalDate createdOn, List<BigDecimal> weights,
                                       List<BigDecimal> lengths) {
        BulletMeasurementSeries series = new BulletMeasurementSeries();
        series.setOwner(owner);
        series.setBulletLot(bulletLot);
        series.setCreatedOn(createdOn);
        BulletMeasurementSeries saved = seriesRepository.save(series);
        write(saved, weights, lengths);
        return saved;
    }

    /** Replaces the measurements of a series; all or nothing. */
    @Transactional
    public void replace(BulletMeasurementSeries series, List<BigDecimal> weights, List<BigDecimal> lengths) {
        repository.deleteByOwnerAndSeries(series.getOwner(), series.getId());
        write(series, weights, lengths);
    }

    /** Deletes a series with its measurements. */
    @Transactional
    public void delete(BulletMeasurementSeries series) {
        seriesRepository.delete(series);
    }

    private void write(BulletMeasurementSeries series, List<BigDecimal> weights, List<BigDecimal> lengths) {
        for (int index = 0; index < Math.max(weights.size(), lengths.size()); index++) {
            BulletMeasurement measurement = new BulletMeasurement();
            measurement.setOwner(series.getOwner());
            measurement.setBulletLot(series.getBulletLot());
            measurement.setSeries(series.getId());
            measurement.setNumber(index + 1);
            measurement.setWeight(index < weights.size() ? weights.get(index) : null);
            measurement.setLength(index < lengths.size() ? lengths.get(index) : null);
            repository.save(measurement);
        }
    }
}
