package de.tho.reloading.service;

import de.tho.reloading.entity.CaseCapacityMeasurement;
import de.tho.reloading.entity.CaseCapacitySeries;
import de.tho.reloading.entity.ProcessedCase;
import de.tho.reloading.entity.ProcessedCaseStep;
import de.tho.reloading.repository.CaseCapacityMeasurementRepository;
import de.tho.reloading.repository.CaseCapacitySeriesRepository;
import de.tho.reloading.repository.ProcessedCaseRepository;
import de.tho.reloading.repository.ProcessedCaseStepRepository;
import de.tho.reloading.utility.CaseStep;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * A case batch together with the working steps done on it and the measurements of its case capacity.
 * Every method expects a batch whose owner is set from the login.
 */
@Service
public class ProcessedCaseService {

    private final ProcessedCaseRepository repository;
    private final ProcessedCaseStepRepository stepRepository;
    private final CaseCapacityMeasurementRepository capacityRepository;
    private final CaseCapacitySeriesRepository seriesRepository;

    /** A series of measurements of the case capacity: the day it was created and its values in kilograms of water. */
    public record Series(UUID id, LocalDate createdOn, List<BigDecimal> values) {
    }

    public ProcessedCaseService(ProcessedCaseRepository repository, ProcessedCaseStepRepository stepRepository,
                                CaseCapacityMeasurementRepository capacityRepository,
                                CaseCapacitySeriesRepository seriesRepository) {
        this.repository = repository;
        this.stepRepository = stepRepository;
        this.capacityRepository = capacityRepository;
        this.seriesRepository = seriesRepository;
    }

    /** All measurements of the case capacity of the batch in kilograms of water, series by series. */
    public List<BigDecimal> capacities(UUID owner, UUID processedCase) {
        return capacityRepository.findByOwnerAndProcessedCaseOrderBySeriesAscNumberAsc(owner, processedCase).stream()
                .map(CaseCapacityMeasurement::getWaterCapacity)
                .toList();
    }

    /** The series of measurements of the case capacity of the batch, oldest first. */
    public List<Series> capacitySeries(UUID owner, UUID processedCase) {
        return seriesRepository.findByOwnerAndProcessedCaseOrderByCreatedOnAscIdAsc(owner, processedCase).stream()
                .map(series -> new Series(series.getId(), series.getCreatedOn(),
                        capacityRepository.findByOwnerAndSeriesOrderByNumber(owner, series.getId()).stream()
                                .map(CaseCapacityMeasurement::getWaterCapacity).toList()))
                .toList();
    }

    /**
     * A new series of measurements of the case capacity of a batch of this owner; all or nothing.
     *
     * @param values in kilograms of water; at least one
     */
    @Transactional
    public CaseCapacitySeries addCapacitySeries(UUID owner, UUID processedCase, LocalDate createdOn, List<BigDecimal> values) {
        CaseCapacitySeries series = new CaseCapacitySeries();
        series.setOwner(owner);
        series.setProcessedCase(processedCase);
        series.setCreatedOn(createdOn);
        CaseCapacitySeries saved = seriesRepository.save(series);
        writeCapacities(saved, values);
        return saved;
    }

    /** Replaces the measurements of a series of this owner; all or nothing. */
    @Transactional
    public void replaceCapacitySeries(CaseCapacitySeries series, List<BigDecimal> values) {
        capacityRepository.deleteByOwnerAndSeries(series.getOwner(), series.getId());
        writeCapacities(series, values);
    }

    /** Deletes a series of this owner with its measurements. */
    @Transactional
    public void deleteCapacitySeries(CaseCapacitySeries series) {
        seriesRepository.delete(series);
    }

    private void writeCapacities(CaseCapacitySeries series, List<BigDecimal> values) {
        int number = 1;
        for (BigDecimal value : values) {
            CaseCapacityMeasurement measurement = new CaseCapacityMeasurement();
            measurement.setOwner(series.getOwner());
            measurement.setProcessedCase(series.getProcessedCase());
            measurement.setSeries(series.getId());
            measurement.setNumber(number++);
            measurement.setWaterCapacity(value);
            capacityRepository.save(measurement);
        }
    }

    /** The steps done on the batch with their dates, in working order. */
    public Map<CaseStep, LocalDate> steps(UUID owner, UUID processedCase) {
        Map<CaseStep, LocalDate> steps = new EnumMap<>(CaseStep.class);
        stepRepository.findByOwnerAndProcessedCase(owner, processedCase)
                .forEach(step -> steps.put(step.getStep(), step.getDoneOn()));
        return steps;
    }

    /** The steps of these batches of a user: batch id to its steps. Batches without steps are left out. */
    public Map<UUID, Map<CaseStep, LocalDate>> steps(UUID owner, Collection<UUID> processedCases) {
        Map<UUID, Map<CaseStep, LocalDate>> steps = new HashMap<>();
        if (processedCases.isEmpty()) {
            return steps;
        }
        List<ProcessedCaseStep> all = stepRepository.findByOwnerAndProcessedCaseIn(owner, processedCases);
        all.forEach(step -> steps.computeIfAbsent(step.getProcessedCase(), id -> new EnumMap<>(CaseStep.class))
                .put(step.getStep(), step.getDoneOn()));
        return steps;
    }

    /**
     * Saves the batch and replaces its steps; all or nothing. A new batch can come with a first series of
     * measurements of its case capacity, created on the day the work on the batch began; the series of an
     * existing batch are changed one by one (see {@link #addCapacitySeries}).
     * Whether the cases are trimmed and the case capacity of the batch are not stored; they follow from the
     * steps and the measurements.
     *
     * @param steps       the steps that are done, with the day they were done
     * @param firstSeries a new batch only: measurements of the case capacity in kilograms of water; may be empty
     */
    @Transactional
    public ProcessedCase save(ProcessedCase batch, Map<CaseStep, LocalDate> steps, List<BigDecimal> firstSeries) {
        boolean isNew = batch.getId() == null;
        ProcessedCase saved = repository.save(batch);
        if (isNew && !firstSeries.isEmpty()) {
            addCapacitySeries(saved.getOwner(), saved.getId(), saved.getProcessedOn(), firstSeries);
        }
        stepRepository.deleteByOwnerAndProcessedCase(saved.getOwner(), saved.getId());
        steps.forEach((step, doneOn) -> {
            ProcessedCaseStep entity = new ProcessedCaseStep();
            entity.setOwner(saved.getOwner());
            entity.setProcessedCase(saved.getId());
            entity.setStep(step);
            entity.setDoneOn(doneOn);
            stepRepository.save(entity);
        });
        // read again for what the database made, e.g. the short code
        return repository.findByIdAndOwner(saved.getId(), saved.getOwner()).orElseThrow();
    }
}
