package de.tho.reloading.web;

import de.tho.reloading.entity.AppUser;
import de.tho.reloading.entity.CartridgeBatch;
import de.tho.reloading.entity.Load;
import de.tho.reloading.entity.ProcessedCase;
import de.tho.reloading.repository.CartridgeBatchRepository;
import de.tho.reloading.repository.CasingLotRepository;
import de.tho.reloading.repository.LoadRepository;
import de.tho.reloading.repository.ProcessedCaseRepository;
import de.tho.reloading.utility.Calibration;
import de.tho.reloading.utility.DateFormats;
import de.tho.reloading.utility.ShortCode;
import de.tho.reloading.utility.WeightUnit;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Which cartridge batches the fired cases of a case batch were collected from (table processed_case_source): any
 * number on both sides, e.g. different loads shot from one rifle that end up in one batch of cases. A link can be
 * set and taken back at any time, from the page of the case batch and from the page of the cartridge batch. Both
 * belong to the same user and are of the same caliber.
 */
@Component
public class CaseSources {

    // in the format of the user, see DateFormats
    private static final DateFormats.Formatter DATE = DateFormats.DATE;

    private final JdbcTemplate jdbc;
    private final CartridgeBatchRepository batches;
    private final ProcessedCaseRepository cases;
    private final CasingLotRepository casingLots;
    private final CasingProducts casingProducts;
    private final UserDataLookup userData;
    private final LoadRepository loads;

    public CaseSources(JdbcTemplate jdbc, CartridgeBatchRepository batches, ProcessedCaseRepository cases,
                       CasingLotRepository casingLots, CasingProducts casingProducts, UserDataLookup userData,
                       LoadRepository loads) {
        this.loads = loads;
        this.jdbc = jdbc;
        this.batches = batches;
        this.cases = cases;
        this.casingLots = casingLots;
        this.casingProducts = casingProducts;
        this.userData = userData;
    }

    /** The cartridge batches the cases of the batch were collected from, in the order they were loaded. */
    public List<CartridgeBatch> of(ProcessedCase collected) {
        return jdbc.queryForList("SELECT cartridge_batch FROM processed_case_source WHERE processed_case = ? AND owner = ?",
                        UUID.class, collected.getId(), collected.getOwner()).stream()
                // one in the trash is not shown
                .flatMap(id -> batches.findByIdAndOwner(id, collected.getOwner()).stream())
                .sorted(Comparator.comparing(CartridgeBatch::getLoadedOn).thenComparing(CartridgeBatch::getId))
                .toList();
    }

    /**
     * A cartridge batch the cases were collected from, as one line.
     *
     * @param code  "P-4MT9X"
     * @param text  "01.11.2026 · 20 Stück · 42.5 gr Vihtavuori N555, Hornady ELD Match 140 gr"; for a step of a
     *              ladder "Stufe 3 · 42.5 gr · 4 Stück"
     * @param href  its page; null for a step of a ladder, which has none of its own
     */
    public record Source(UUID id, String code, String text, String href) {
    }

    /**
     * The steps of one ladder the cases were collected from, as one entry: a ladder is shot in one go, and its
     * steps would fill the page.
     *
     * @param title "Ladeleiter · Vihtavuori N555, Hornady ELD Match 140 gr"
     * @param text  "Stufen 1–5 · 20 Stück · 11.12.2026"
     */
    public record LadderSources(UUID ladder, String title, String text, String href, List<Source> steps) {
    }

    /**
     * What the cases of a batch were collected from, for its page: batches of their own one by one, the steps of
     * a ladder together.
     *
     * @param figures "3 Patronenchargen, 2 Ladeleitern · 131 Patronen"; "keine" if there are none
     */
    public record Collected(List<Source> batches, List<LadderSources> ladders, String figures) {

        public boolean isEmpty() {
            return batches.isEmpty() && ladders.isEmpty();
        }

        /** How many lines the list has when all is unfolded. */
        public int size() {
            return batches.size() + ladders.stream().mapToInt(ladder -> ladder.steps().size()).sum();
        }
    }

    /** See {@link Collected}; the latest first. */
    public Collected collected(ProcessedCase batch, AppUser owner) {
        List<CartridgeBatch> sources = of(batch);
        if (sources.isEmpty()) {
            return new Collected(List.of(), List.of(), "keine");
        }
        Map<UUID, Load> recipes = new HashMap<>();
        loads.findByOwnerAndIdIn(owner.getId(), sources.stream().map(CartridgeBatch::getLoad).distinct().toList())
                .forEach(load -> recipes.put(load.getId(), load));
        java.util.function.Function<de.tho.reloading.entity.Recipe, String> products = userData.powderAndBullet(owner);
        WeightUnit unit = owner.getWeightUnit();
        java.util.function.Function<Load, String> charge =
                load -> unit.format(load.getPowderCharge()) + " " + unit.getSymbol();
        Comparator<CartridgeBatch> latestFirst =
                Comparator.comparing(CartridgeBatch::getLoadedOn).thenComparing(CartridgeBatch::getId).reversed();

        List<Source> single = sources.stream().filter(source -> source.getLadder() == null).sorted(latestFirst)
                .map(source -> {
                    Load load = recipes.get(source.getLoad());
                    return new Source(source.getId(), ShortCode.Kind.CARTRIDGES.format(source.getCode()),
                            DATE.format(source.getLoadedOn()) + " · " + source.getQuantity() + " Stück"
                                    + (load == null ? "" : " · " + charge.apply(load) + " " + products.apply(load)),
                            "/cartridge-batches/" + source.getId() + "/edit");
                }).toList();

        Map<UUID, List<CartridgeBatch>> byLadder = new LinkedHashMap<>();
        sources.stream().filter(source -> source.getLadder() != null).sorted(latestFirst)
                .forEach(source -> byLadder.computeIfAbsent(source.getLadder(), id -> new java.util.ArrayList<>()).add(source));
        List<LadderSources> ladders = new java.util.ArrayList<>();
        byLadder.forEach((ladder, steps) -> {
            Comparator<CartridgeBatch> byStep = Comparator.comparing(step -> stepOf(recipes.get(step.getLoad())));
            List<CartridgeBatch> ordered = steps.stream().sorted(byStep).toList();
            // the charge tells the steps apart, or the seating depth if the charge is the same for all
            boolean sameCharge = ordered.stream().map(step -> recipes.get(step.getLoad()))
                    .filter(java.util.Objects::nonNull).map(Load::getPowderCharge).distinct().count() <= 1;
            List<Source> lines = ordered.stream().map(step -> {
                Load load = recipes.get(step.getLoad());
                String value = load == null ? "" : sameCharge && load.getBaseToOgive() != null
                        ? " · CBTO " + de.tho.reloading.utility.Measures.length(load.getBaseToOgive())
                        : " · " + charge.apply(load);
                return new Source(step.getId(), ShortCode.Kind.CARTRIDGES.format(step.getCode()),
                        "Stufe " + (load == null ? "?" : stepOf(load)) + value + " · " + step.getQuantity() + " Stück",
                        null);
            }).toList();
            Load first = recipes.get(ordered.getFirst().getLoad());
            ladders.add(new LadderSources(ladder,
                    "Ladeleiter" + (first == null ? "" : " · " + products.apply(first)),
                    steps(ordered.stream().map(step -> stepOf(recipes.get(step.getLoad()))).toList()) + " · "
                            + ordered.stream().mapToInt(CartridgeBatch::getQuantity).sum() + " Stück · "
                            + DATE.format(ordered.getFirst().getLoadedOn()),
                    "/ladders/" + ladder + "/edit", lines));
        });

        int cartridges = sources.stream().mapToInt(CartridgeBatch::getQuantity).sum();
        List<String> counts = new java.util.ArrayList<>();
        if (!single.isEmpty()) {
            counts.add(single.size() == 1 ? "1 Patronencharge" : single.size() + " Patronenchargen");
        }
        if (!ladders.isEmpty()) {
            counts.add(ladders.size() == 1 ? "1 Ladeleiter" : ladders.size() + " Ladeleitern");
        }
        return new Collected(single, ladders, String.join(", ", counts) + " · " + cartridges + " Patronen");
    }

    private static int stepOf(Load load) {
        return load == null || load.getLadderStep() == null ? 0 : load.getLadderStep();
    }

    /** "Stufe 3", "Stufen 1–5" for steps in a row, else "Stufen 1, 2, 4". */
    private static String steps(List<Integer> numbers) {
        if (numbers.size() == 1) {
            return "Stufe " + numbers.getFirst();
        }
        boolean inARow = true;
        for (int i = 1; i < numbers.size(); i++) {
            inARow &= numbers.get(i) == numbers.get(i - 1) + 1;
        }
        return "Stufen " + (inARow ? numbers.getFirst() + "–" + numbers.getLast()
                : String.join(", ", numbers.stream().map(String::valueOf).toList()));
    }

    /** Takes back the links to all steps of a ladder at once; how many there were. */
    public int unlinkLadder(ProcessedCase collected, UUID ladder) {
        int unlinked = 0;
        for (CartridgeBatch source : of(collected)) {
            if (ladder.equals(source.getLadder()) && unlink(collected.getOwner(), collected.getId(), source.getId())) {
                unlinked++;
            }
        }
        return unlinked;
    }

    /** The case batches collected from the cartridges of the batch. */
    public List<ProcessedCase> collectedFrom(CartridgeBatch batch) {
        return cases.findByOwnerAndSourceBatch(batch.getOwner(), batch.getId());
    }

    /**
     * Why the cases of the cartridge batch can't be part of cases of this caliber; null if they can.
     *
     * @param caliber the caliber of the case batch; null if not known yet
     */
    public String refusal(UUID owner, UUID caliber, UUID cartridgeBatch) {
        CartridgeBatch batch = cartridgeBatch == null ? null : batches.findByIdAndOwner(cartridgeBatch, owner).orElse(null);
        if (batch == null) {
            return "Die Patronencharge, aus der die Hülsen stammen sollen, gibt es nicht.";
        }
        UUID fired = caliberOf(batch);
        if (caliber != null && fired != null && !caliber.equals(fired)) {
            return "Die Patronencharge " + ShortCode.Kind.CARTRIDGES.format(batch.getCode())
                    + " hat ein anderes Kaliber als die Hülsencharge.";
        }
        return null;
    }

    /** What to keep in mind with the cases of a stored batch, see the other {@code warnings}. */
    public List<String> warnings(ProcessedCase collected, AppUser owner) {
        return warnings(collected.getCasingLot(), collected.getFiredFrom(), collected.getCalibrationMethod(),
                of(collected), owner);
    }

    /**
     * What to keep in mind with cases collected from these cartridge batches. Cases fired from several rifles
     * have to be sized over their full length: each chamber formed its own. Cases of several makes, models or lots
     * differ in capacity and wall thickness. Warnings only, nothing is refused.
     *
     * @param casingLot   the lot of the case batch; may be null
     * @param firedFrom   the rifle of the case batch; may be null
     * @param calibration how the case batch is sized; null if not at all or not known
     */
    public List<String> warnings(UUID casingLot, UUID firedFrom, Calibration calibration, List<CartridgeBatch> sources,
                                 AppUser owner) {
        List<String> warnings = new java.util.ArrayList<>();
        if (sources.isEmpty()) {
            return warnings;
        }
        Set<UUID> rifles = new java.util.LinkedHashSet<>();
        if (firedFrom != null) {
            rifles.add(firedFrom);
        }
        sources.stream().map(CartridgeBatch::getRifle).filter(java.util.Objects::nonNull).forEach(rifles::add);
        if (rifles.size() > 1) {
            Map<UUID, String> names = userData.rifles(owner);
            warnings.add("Die Hülsen stammen aus mehreren Waffen (" + String.join(", ",
                    rifles.stream().map(rifle -> names.getOrDefault(rifle, "unbekannt")).toList())
                    + "). Sie müssen vollkalibriert werden, damit sie in jedes Patronenlager passen."
                    + (calibration != null && calibration != Calibration.FULL
                    ? " Diese Charge ist bisher nur so kalibriert: " + calibration.getLabel() + "." : ""));
        }
        // the lots the cases come from: the one of the batch, and those the cartridges were loaded into
        Set<UUID> lots = new java.util.LinkedHashSet<>();
        if (casingLot != null) {
            lots.add(casingLot);
        }
        sources.forEach(source -> cases.findById(source.getProcessedCase())
                .ifPresent(loaded -> lots.add(loaded.getCasingLot())));
        if (lots.size() > 1) {
            Map<String, List<String>> byProduct = new LinkedHashMap<>();
            lots.forEach(id -> casingLots.findById(id).ifPresent(lot -> byProduct
                    .computeIfAbsent(casingProducts.describe(lot), key -> new java.util.ArrayList<>())
                    .add(lot.describe())));
            if (byProduct.size() > 1) {
                warnings.add("Die Hülsen sind von unterschiedlichen Herstellern oder Modellen ("
                        + String.join(", ", byProduct.keySet())
                        + "). Volumen und Wandstärke können sich unterscheiden, und damit Druck und Geschwindigkeit.");
            } else {
                warnings.add("Die Hülsen stammen aus unterschiedlichen Losen (" + String.join(", ",
                        byProduct.values().iterator().next()) + "). Volumen und Wandstärke können sich unterscheiden.");
            }
        }
        return warnings;
    }

    /** The caliber of the cases the cartridges were loaded into; null if not known. */
    public UUID caliberOf(CartridgeBatch batch) {
        return cases.findById(batch.getProcessedCase()).map(this::caliberOf).orElse(null);
    }

    /** The caliber of the cases of the batch; null if not known. */
    public UUID caliberOf(ProcessedCase batch) {
        return casingLots.findById(batch.getCasingLot()).map(casingProducts::caliberOf).orElse(null);
    }

    /** Links them; nothing happens if they are linked already. Check with {@link #refusal} before. */
    public void link(UUID owner, UUID processedCase, UUID cartridgeBatch) {
        jdbc.update("INSERT INTO processed_case_source (processed_case, cartridge_batch, owner) VALUES (?, ?, ?) "
                + "ON CONFLICT DO NOTHING", processedCase, cartridgeBatch, owner);
    }

    /** Whether there was such a link. */
    public boolean unlink(UUID owner, UUID processedCase, UUID cartridgeBatch) {
        return jdbc.update("DELETE FROM processed_case_source WHERE processed_case = ? AND cartridge_batch = ? "
                + "AND owner = ?", processedCase, cartridgeBatch, owner) > 0;
    }

    /** "P-4MT9X · 01.11.2026, 20 Stück, 42.5 gr Vihtavuori N555, ..." */
    public String name(CartridgeBatch batch, AppUser owner) {
        return ShortCode.Kind.CARTRIDGES.format(batch.getCode()) + " · "
                + userData.batches(owner, List.of(batch)).get(batch.getId());
    }

    /** "H-7K3QF · Lapua Match 6.5 Creedmoor, Los C1, begonnen 01.11.2026, 2× verschossen" */
    public String name(ProcessedCase batch) {
        return ShortCode.Kind.CASES.format(batch.getCode()) + " · " + casingLots.findById(batch.getCasingLot())
                .map(lot -> casingProducts.describe(lot) + ", Los " + lot.describe() + ", ").orElse("")
                + "begonnen " + DATE.format(batch.getProcessedOn()) + ", " + batch.getTimesFired() + "× verschossen";
    }

    /**
     * The cartridge batches of the user whose cases could be part of the case batch as well: of its caliber and
     * not linked yet, the latest first; id to name.
     */
    public Map<UUID, String> choicesFor(ProcessedCase collected, AppUser owner) {
        UUID caliber = caliberOf(collected);
        Set<UUID> linked = Set.copyOf(of(collected).stream().map(CartridgeBatch::getId).toList());
        Map<UUID, UUID> calibers = new HashMap<>();
        Map<UUID, String> choices = new LinkedHashMap<>();
        batches.findByOwner(owner.getId()).stream()
                .filter(batch -> !linked.contains(batch.getId()))
                // cartridges are not loaded into the cases collected from them
                .filter(batch -> !collected.getId().equals(batch.getProcessedCase()))
                .filter(batch -> caliber != null && caliber.equals(
                        calibers.computeIfAbsent(batch.getProcessedCase(), id -> caliberOf(batch))))
                .sorted(Comparator.comparing(CartridgeBatch::getLoadedOn).thenComparing(CartridgeBatch::getId).reversed())
                .forEach(batch -> choices.put(batch.getId(), name(batch, owner)));
        return choices;
    }

    /**
     * The case batches of the user that fired cases of these cartridge batches can be collected into instead of
     * starting a new one: still in the works (not completed), fired at least once, of the caliber of the
     * cartridges, and not the cases any of them was loaded into; the latest first, id to name.
     */
    public Map<UUID, String> openChoicesFor(List<CartridgeBatch> fired, AppUser owner) {
        Map<UUID, String> choices = new LinkedHashMap<>();
        if (fired.isEmpty()) {
            return choices;
        }
        UUID caliber = caliberOf(fired.getFirst());
        Set<UUID> loadedInto = Set.copyOf(fired.stream().map(CartridgeBatch::getProcessedCase).toList());
        cases.findByOwner(owner.getId()).stream()
                .filter(candidate -> candidate.getCompletedOn() == null)
                .filter(candidate -> !loadedInto.contains(candidate.getId()))
                .filter(candidate -> candidate.getTimesFired() != null && candidate.getTimesFired() > 0)
                .filter(candidate -> caliber != null && caliber.equals(caliberOf(candidate)))
                .sorted(Comparator.comparing(ProcessedCase::getProcessedOn).thenComparing(ProcessedCase::getId).reversed())
                .forEach(candidate -> choices.put(candidate.getId(), name(candidate)));
        return choices;
    }

    /**
     * The case batches of the user the fired cases of the cartridge batch could be part of: fired at least once,
     * of its caliber and not linked yet, the latest first; id to name.
     */
    public Map<UUID, String> choicesFor(CartridgeBatch batch, AppUser owner) {
        UUID caliber = caliberOf(batch);
        Set<UUID> linked = Set.copyOf(collectedFrom(batch).stream().map(ProcessedCase::getId).toList());
        Map<UUID, String> choices = new LinkedHashMap<>();
        cases.findByOwner(owner.getId()).stream()
                .filter(candidate -> !linked.contains(candidate.getId()))
                .filter(candidate -> !candidate.getId().equals(batch.getProcessedCase()))
                .filter(candidate -> candidate.getTimesFired() != null && candidate.getTimesFired() > 0)
                .filter(candidate -> caliber != null && caliber.equals(caliberOf(candidate)))
                .sorted(Comparator.comparing(ProcessedCase::getProcessedOn).thenComparing(ProcessedCase::getId).reversed())
                .forEach(candidate -> choices.put(candidate.getId(), name(candidate)));
        return choices;
    }
}
