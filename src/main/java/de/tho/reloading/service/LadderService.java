package de.tho.reloading.service;

import de.tho.reloading.entity.CartridgeBatch;
import de.tho.reloading.entity.Ladder;
import de.tho.reloading.entity.Load;
import de.tho.reloading.repository.CartridgeBatchRepository;
import de.tho.reloading.repository.LadderRepository;
import de.tho.reloading.repository.LoadRepository;
import de.tho.reloading.utility.LadderVariable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Writes a ladder and its steps. Each step is a load and a cartridge batch that point to the ladder; they are
 * changed in place, step by step, so the codes on the slips of the steps stay what they are. All or nothing.
 */
@Service
public class LadderService {

    /**
     * One step: its value in SI units (kilograms of powder or meters from base to ogive, see
     * {@link LadderVariable}) and how many cartridges it has.
     */
    public record Step(BigDecimal value, int quantity) {
    }

    /** How the cartridges of all steps were made; what they are made of comes from the recipe of the ladder. */
    public record Making(LocalDate loadedOn, UUID rifle, UUID seatingDie, UUID crimpDie, UUID seatingStem) {
    }

    /** A stored step: its load and its cartridges. */
    public record Stored(Load load, CartridgeBatch batch) {

        public int number() {
            return load.getLadderStep();
        }
    }

    private final LadderRepository repository;
    private final LoadRepository loadRepository;
    private final CartridgeBatchRepository batchRepository;

    public LadderService(LadderRepository repository, LoadRepository loadRepository,
                         CartridgeBatchRepository batchRepository) {
        this.repository = repository;
        this.loadRepository = loadRepository;
        this.batchRepository = batchRepository;
    }

    /** The steps of a ladder of this owner in their order. */
    public List<Stored> steps(UUID owner, UUID ladder) {
        Map<UUID, CartridgeBatch> batches = batchRepository.findByOwnerAndLadder(owner, ladder).stream()
                .collect(Collectors.toMap(CartridgeBatch::getLoad, Function.identity()));
        return loadRepository.findByOwnerAndLadderOrderByLadderStep(owner, ladder).stream()
                .map(load -> new Stored(load, batches.get(load.getId())))
                .toList();
    }

    /** The value a step differs in, in SI units. */
    public static BigDecimal valueOf(Ladder ladder, Load step) {
        return ladder.getVariable() == LadderVariable.POWDER_CHARGE ? step.getPowderCharge() : step.getBaseToOgive();
    }

    /**
     * Saves the recipe and carries it over to the steps there are. If the steps now differ in something else, the
     * old steps mean nothing any more and are deleted.
     */
    @Transactional
    public Ladder save(Ladder ladder) {
        LadderVariable before = ladder.getId() == null ? null
                : repository.findById(ladder.getId()).map(Ladder::getVariable).orElse(null);
        Ladder saved = repository.save(ladder);
        List<Stored> steps = before == null ? List.of() : steps(saved.getOwner(), saved.getId());
        if (before != null && before != saved.getVariable()) {
            delete(steps);
            return saved;
        }
        for (Stored step : steps) {
            BigDecimal value = valueOf(saved, step.load());
            fill(step.load(), saved, value, step.number());
            loadRepository.save(step.load());
            if (step.batch() != null) {
                step.batch().setRifle(saved.getRifle() != null ? saved.getRifle() : step.batch().getRifle());
                if (saved.hasLots()) {
                    lots(step.batch(), saved);
                }
                batchRepository.save(step.batch());
            }
        }
        return saved;
    }

    /**
     * One more step with this value, where it belongs: the steps stay in the order of their values, so the ones
     * above it move up by one. Its cartridges are made of what the highest step is made of and were loaded like them.
     *
     * @return the number of the new step
     */
    @Transactional
    public int addStep(Ladder ladder, BigDecimal value, int quantity) {
        List<Stored> stored = steps(ladder.getOwner(), ladder.getId());
        CartridgeBatch like = stored.getLast().batch();
        int below = (int) stored.stream().filter(step -> valueOf(ladder, step.load()).compareTo(value) < 0).count();
        // downwards, so the number a step moves to is free already
        for (Stored step : stored.subList(below, stored.size()).reversed()) {
            step.load().setLadderStep(step.number() + 1);
            loadRepository.save(step.load());
        }
        Load load = new Load();
        fill(load, ladder, value, below + 1);
        load = loadRepository.save(load);
        CartridgeBatch batch = new CartridgeBatch();
        batch.setOwner(ladder.getOwner());
        batch.setLadder(ladder.getId());
        batch.setLoad(load.getId());
        batch.setProcessedCase(like.getProcessedCase());
        batch.setBulletLot(like.getBulletLot());
        batch.setPowderLot(like.getPowderLot());
        batch.setPrimerLot(like.getPrimerLot());
        batch.setQuantity(quantity);
        batch.setLoadedOn(like.getLoadedOn());
        batch.setRifle(like.getRifle());
        batch.setSeatingDie(like.getSeatingDie());
        batch.setCrimpDie(like.getCrimpDie());
        batch.setSeatingStem(like.getSeatingStem());
        batchRepository.save(batch);
        return below + 1;
    }

    /** Removes step number n; the steps above it move down by one, so the numbers have no gaps. */
    @Transactional
    public void removeStep(Ladder ladder, int number) {
        List<Stored> stored = steps(ladder.getOwner(), ladder.getId());
        delete(stored.subList(number - 1, number));
        // upwards, so the number a step moves to is free already
        for (Stored step : stored.subList(number, stored.size())) {
            step.load().setLadderStep(step.number() - 1);
            loadRepository.save(step.load());
        }
    }

    /** A new ladder with its steps, all or nothing. */
    @Transactional
    public Ladder create(Ladder ladder, Making making, List<Step> steps) {
        Ladder saved = save(ladder);
        saveSteps(saved, making, steps);
        return saved;
    }

    /** Replaces the steps of a stored ladder with these; step n of before becomes step n of after. */
    @Transactional
    public void saveSteps(Ladder ladder, Making making, List<Step> steps) {
        List<Stored> stored = steps(ladder.getOwner(), ladder.getId());
        for (int i = 0; i < steps.size(); i++) {
            Step step = steps.get(i);
            Stored old = i < stored.size() ? stored.get(i) : null;
            Load load = old == null ? new Load() : old.load();
            fill(load, ladder, step.value(), i + 1);
            load = loadRepository.save(load);

            CartridgeBatch batch = old == null || old.batch() == null ? new CartridgeBatch() : old.batch();
            batch.setOwner(ladder.getOwner());
            batch.setLadder(ladder.getId());
            batch.setLoad(load.getId());
            lots(batch, ladder);
            batch.setQuantity(step.quantity());
            batch.setLoadedOn(making.loadedOn());
            batch.setRifle(making.rifle());
            batch.setSeatingDie(making.seatingDie());
            batch.setCrimpDie(making.crimpDie());
            batch.setSeatingStem(making.seatingStem());
            batchRepository.save(batch);
        }
        delete(stored.subList(Math.min(steps.size(), stored.size()), stored.size()));
    }

    /**
     * The day all steps were loaded on. It may be corrected also once the ladder was measured: it says nothing
     * about what the cartridges are made of.
     */
    @Transactional
    public void loadedOn(Ladder ladder, LocalDate loadedOn) {
        for (Stored step : steps(ladder.getOwner(), ladder.getId())) {
            step.batch().setLoadedOn(loadedOn);
            batchRepository.save(step.batch());
        }
    }

    /** Deletes a ladder with its steps; the database refuses it if a step was measured. */
    @Transactional
    public void delete(Ladder ladder) {
        // the batches and loads of the steps go with it (ON DELETE CASCADE)
        repository.delete(ladder);
    }

    private void delete(List<Stored> steps) {
        for (Stored step : steps) {
            if (step.batch() != null) {
                batchRepository.delete(step.batch());
            }
            loadRepository.delete(step.load());
        }
    }

    /** The cartridges of a step are made of the case batch and lots of the ladder. */
    private static void lots(CartridgeBatch batch, Ladder ladder) {
        batch.setProcessedCase(ladder.getProcessedCase());
        batch.setBulletLot(ladder.getBulletLot());
        batch.setPowderLot(ladder.getPowderLot());
        batch.setPrimerLot(ladder.getPrimerLot());
    }

    /**
     * The load of step number n with this value: the recipe of the ladder, and what the steps differ in from the
     * step. A seating depth moves the overall length with it.
     */
    private static void fill(Load load, Ladder ladder, BigDecimal value, int number) {
        load.setOwner(ladder.getOwner());
        load.setLadder(ladder.getId());
        load.setLadderStep(number);
        load.setCasing(ladder.getCasing());
        load.setBullet(ladder.getBullet());
        load.setPowder(ladder.getPowder());
        load.setPrimer(ladder.getPrimer());
        load.setProcessedCase(ladder.getProcessedCase());
        load.setBulletLot(ladder.getBulletLot());
        load.setPowderLot(ladder.getPowderLot());
        load.setPrimerLot(ladder.getPrimerLot());
        load.setRifle(ladder.getRifle());
        if (ladder.getVariable() == LadderVariable.POWDER_CHARGE) {
            load.setPowderCharge(value);
            load.setOverallLength(ladder.getOverallLength());
            load.setBaseToOgive(ladder.getBaseToOgive());
        } else {
            load.setPowderCharge(ladder.getPowderCharge());
            load.setBaseToOgive(value);
            load.setOverallLength(ladder.getOverallLength().add(value.subtract(ladder.getBaseToOgive())));
        }
    }
}
