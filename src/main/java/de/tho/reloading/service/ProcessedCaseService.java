package de.tho.reloading.service;

import de.tho.reloading.entity.CaseCapacityMeasurement;
import de.tho.reloading.entity.ProcessedCase;
import de.tho.reloading.entity.ProcessedCaseStep;
import de.tho.reloading.repository.CaseCapacityMeasurementRepository;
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

    public ProcessedCaseService(ProcessedCaseRepository repository, ProcessedCaseStepRepository stepRepository,
                                CaseCapacityMeasurementRepository capacityRepository) {
        this.repository = repository;
        this.stepRepository = stepRepository;
        this.capacityRepository = capacityRepository;
    }

    /** The measurements of the case capacity of the batch in kilograms of water, in the order they were taken. */
    public List<BigDecimal> capacities(UUID owner, UUID processedCase) {
        return capacityRepository.findByOwnerAndProcessedCaseOrderByNumber(owner, processedCase).stream()
                .map(CaseCapacityMeasurement::getWaterCapacity)
                .toList();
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
     * Saves the batch and replaces its steps and its measurements of the case capacity; all or nothing.
     * Whether the cases are trimmed follows the step {@link CaseStep#TRIM}, the case capacity of the batch is
     * the median of the measurements, calculated by the database.
     *
     * @param steps      the steps that are done, with the day they were done
     * @param capacities the measurements of the case capacity in kilograms of water; may be empty
     */
    @Transactional
    public ProcessedCase save(ProcessedCase batch, Map<CaseStep, LocalDate> steps, List<BigDecimal> capacities) {
        batch.setTrimmed(steps.containsKey(CaseStep.TRIM));
        ProcessedCase saved = repository.save(batch);
        capacityRepository.deleteByOwnerAndProcessedCase(saved.getOwner(), saved.getId());
        int number = 1;
        for (BigDecimal capacity : capacities) {
            CaseCapacityMeasurement measurement = new CaseCapacityMeasurement();
            measurement.setOwner(saved.getOwner());
            measurement.setProcessedCase(saved.getId());
            measurement.setNumber(number++);
            measurement.setWaterCapacity(capacity);
            capacityRepository.save(measurement);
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
        repository.recalculateWaterCapacity(saved.getOwner(), saved.getId());
        return repository.findByIdAndOwner(saved.getId(), saved.getOwner()).orElseThrow();
    }
}
