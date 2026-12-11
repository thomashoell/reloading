package de.tho.reloading.web;

import de.tho.reloading.entity.AppUser;
import de.tho.reloading.utility.DateFormats;
import de.tho.reloading.entity.Bullet;
import de.tho.reloading.entity.BulletLot;
import de.tho.reloading.entity.CartridgeBatch;
import de.tho.reloading.entity.CasingLot;
import de.tho.reloading.entity.Ladder;
import de.tho.reloading.entity.Load;
import de.tho.reloading.entity.Lot;
import de.tho.reloading.entity.PowderLot;
import de.tho.reloading.entity.PrimerLot;
import de.tho.reloading.entity.ProcessedCase;
import de.tho.reloading.entity.Recipe;
import de.tho.reloading.entity.VelocitySeries;
import de.tho.reloading.repository.BulletLotRepository;
import de.tho.reloading.repository.BulletRepository;
import de.tho.reloading.repository.CartridgeBatchRepository;
import de.tho.reloading.repository.CasingLotRepository;
import de.tho.reloading.repository.LadderRepository;
import de.tho.reloading.repository.LoadRepository;
import de.tho.reloading.repository.PowderLotRepository;
import de.tho.reloading.repository.PowderRepository;
import de.tho.reloading.repository.PrimerLotRepository;
import de.tho.reloading.repository.PrimerRepository;
import de.tho.reloading.repository.ProcessedCaseRepository;
import de.tho.reloading.repository.VelocitySeriesRepository;
import de.tho.reloading.utility.ShortCode;
import org.springframework.stereotype.Component;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * How the entries of a user are connected, for the page of an entry: what it is made of ("Gemacht aus") and what
 * was made of it ("Verwendet in"), each as a link to it. A cartridge batch leads to its load, case batch and lots;
 * a lot to the case batches, loads, ladders and cartridge batches made of it; and so on.
 * <p>
 * Everything belongs to one owner: the one of the entry, whose data is looked at.
 * The steps of a ladder are shown as their ladder: they have no page of their own.
 */
@Component
public class Connections {

    // in the format of the user, see DateFormats
    private static final DateFormats.Formatter DATE = DateFormats.DATE;

    /** The columns of both tables. */
    public static final List<ListView.Column> COLUMNS = ListView.columns(ListView.Column.of("Art"),
            ListView.Column.of("Eintrag"));

    /** What an entry is made of and what was made of it; either may be empty. */
    public record Links(List<ListView.Row> madeOf, List<ListView.Row> usedIn) {

        public List<ListView.Column> getColumns() {
            return COLUMNS;
        }

        public boolean isEmpty() {
            return madeOf.isEmpty() && usedIn.isEmpty();
        }
    }

    private final CartridgeBatchRepository batches;
    private final ProcessedCaseRepository cases;
    private final LoadRepository loads;
    private final LadderRepository ladders;
    private final VelocitySeriesRepository series;
    private final CasingLotRepository casingLots;
    private final BulletLotRepository bulletLots;
    private final PowderLotRepository powderLots;
    private final PrimerLotRepository primerLots;
    private final CasingProducts casingProducts;
    private final BulletRepository bullets;
    private final PowderRepository powders;
    private final PrimerRepository primers;
    private final MasterDataLookup lookup;
    private final UserDataLookup userData;

    private final CaseSources caseSources;

    public Connections(CartridgeBatchRepository batches, ProcessedCaseRepository cases, LoadRepository loads,
                       LadderRepository ladders, VelocitySeriesRepository series, CasingLotRepository casingLots,
                       BulletLotRepository bulletLots, PowderLotRepository powderLots,
                       PrimerLotRepository primerLots, CasingProducts casingProducts, BulletRepository bullets,
                       PowderRepository powders, PrimerRepository primers, MasterDataLookup lookup,
                       UserDataLookup userData, CaseSources caseSources) {
        this.caseSources = caseSources;
        this.batches = batches;
        this.cases = cases;
        this.loads = loads;
        this.ladders = ladders;
        this.series = series;
        this.casingLots = casingLots;
        this.bulletLots = bulletLots;
        this.powderLots = powderLots;
        this.primerLots = primerLots;
        this.casingProducts = casingProducts;
        this.bullets = bullets;
        this.powders = powders;
        this.primers = primers;
        this.lookup = lookup;
        this.userData = userData;
    }

    // ---- the entries

    /** Made of its load, case batch and lots; used in its series of measurements and the cases collected from it. */
    public Links ofCartridgeBatch(CartridgeBatch batch, AppUser owner) {
        List<ListView.Row> madeOf = new ArrayList<>();
        loads.findByIdAndOwner(batch.getLoad(), owner.getId()).ifPresent(load -> madeOf.add(load(load, owner)));
        madeOf.addAll(lots(batch.getProcessedCase(), batch.getBulletLot(), batch.getPowderLot(), batch.getPrimerLot(),
                owner));
        List<ListView.Row> usedIn = new ArrayList<>(seriesOf(
                series.findByOwnerAndCartridgeBatchOrderByMeasuredOnAscIdAsc(owner.getId(), batch.getId())));
        cases.findByOwnerAndSourceBatch(owner.getId(), batch.getId())
                .forEach(collected -> usedIn.add(caseBatch(collected, "Gesammelte Hülsen")));
        return new Links(madeOf, usedIn);
    }

    /**
     * Made of its casing lot, and the cartridges its cases were collected from; used in loads, ladders and
     * cartridge batches.
     */
    public Links ofProcessedCase(ProcessedCase batch, AppUser owner) {
        List<ListView.Row> madeOf = new ArrayList<>();
        casingLots.findByIdAndOwner(batch.getCasingLot(), owner.getId())
                .ifPresent(lot -> madeOf.add(casingLot(lot)));
        // one is named; more are listed in their own section of the page (#sources), not twice
        List<CartridgeBatch> sources = caseSources.of(batch);
        if (sources.size() == 1) {
            madeOf.add(cartridgeBatch(sources.getFirst(), "Gesammelt aus", owner));
        } else if (!sources.isEmpty()) {
            madeOf.add(row("Gesammelt aus", ListView.Cell.of(caseSources.collected(batch, owner).figures())
                    .link("#sources").sub("Einzeln oben unter „Gesammelt aus Patronenchargen“.")));
        }
        return new Links(madeOf, usedIn(Set.of(batch.getId()),
                batches.findByOwnerAndProcessedCase(owner.getId(), batch.getId()), owner));
    }

    /** Made of its case batch and lots, if it names them; used in its cartridge batches and series. */
    public Links ofLoad(Load load, AppUser owner) {
        List<ListView.Row> usedIn = new ArrayList<>();
        batches.findByOwnerAndLoad(owner.getId(), load.getId()).stream()
                .sorted(Comparator.comparing(CartridgeBatch::getLoadedOn).reversed())
                .forEach(batch -> usedIn.add(cartridgeBatch(batch, "Patronencharge", owner)));
        usedIn.addAll(seriesOf(series.findByOwnerAndLoad(owner.getId(), load.getId()).stream()
                .sorted(Comparator.comparing(VelocitySeries::getMeasuredOn)).toList()));
        return new Links(madeOf(load, owner), usedIn);
    }

    /** Made of its case batch and lots; its steps are on its page. */
    public Links ofLadder(Ladder ladder, AppUser owner) {
        return new Links(madeOf(ladder, owner), List.of());
    }

    /** Made of the cartridges it measured, and their load. */
    public Links ofVelocitySeries(VelocitySeries measured, AppUser owner) {
        List<ListView.Row> madeOf = new ArrayList<>();
        if (measured.getCartridgeBatch() != null) {
            batches.findByIdAndOwner(measured.getCartridgeBatch(), owner.getId())
                    .ifPresent(batch -> madeOf.add(cartridgeBatch(batch, "Patronencharge", owner)));
        }
        if (measured.getLoad() != null) {
            loads.findByIdAndOwner(measured.getLoad(), owner.getId()).ifPresent(load -> madeOf.add(load(load, owner)));
        }
        return new Links(madeOf, List.of());
    }

    /**
     * Used in what was made of it: for a casing lot its case batches and what was made of those, for the other lots
     * the loads, ladders and cartridge batches.
     */
    public Links ofLot(Lot lot, AppUser owner) {
        UUID id = switch (lot) {
            case CasingLot casingLot -> casingLot.getId();
            case BulletLot bulletLot -> bulletLot.getId();
            case PowderLot powderLot -> powderLot.getId();
            case PrimerLot primerLot -> primerLot.getId();
            default -> throw new IllegalArgumentException("unknown lot " + lot);
        };
        if (lot instanceof CasingLot) {
            List<ProcessedCase> made = cases.findByOwnerAndCasingLot(owner.getId(), id).stream()
                    .sorted(Comparator.comparing(ProcessedCase::getProcessedOn).reversed()).toList();
            List<ListView.Row> usedIn = new ArrayList<>(made.stream().map(batch -> caseBatch(batch, "Hülsencharge")).toList());
            Set<UUID> ids = new LinkedHashSet<>(made.stream().map(ProcessedCase::getId).toList());
            usedIn.addAll(usedIn(ids, ids.stream()
                    .flatMap(batch -> batches.findByOwnerAndProcessedCase(owner.getId(), batch).stream()).toList(), owner));
            return new Links(List.of(), usedIn);
        }
        List<CartridgeBatch> made = switch (lot) {
            case BulletLot ignored -> batches.findByOwnerAndBulletLot(owner.getId(), id);
            case PowderLot ignored -> batches.findByOwnerAndPowderLot(owner.getId(), id);
            default -> batches.findByOwnerAndPrimerLot(owner.getId(), id);
        };
        return new Links(List.of(), usedIn(Set.of(id), made, owner));
    }

    // ---- shared parts

    /** The loads and ladders made of one of these case batches or lots, and these cartridge batches. */
    private List<ListView.Row> usedIn(Set<UUID> made, List<CartridgeBatch> cartridges, AppUser owner) {
        UUID id = owner.getId();
        Map<UUID, Load> recipes = new LinkedHashMap<>();
        made.forEach(lot -> loads.findMadeOf(id, lot).forEach(load -> recipes.put(load.getId(), load)));
        // ladders that name it, and ladders whose steps were made of it
        Map<UUID, Ladder> steps = new LinkedHashMap<>();
        made.forEach(lot -> ladders.findMadeOf(id, lot).forEach(ladder -> steps.put(ladder.getId(), ladder)));
        cartridges.stream().map(CartridgeBatch::getLadder).filter(java.util.Objects::nonNull).distinct()
                .filter(ladder -> !steps.containsKey(ladder))
                .forEach(ladder -> ladders.findByIdAndOwner(ladder, id).ifPresent(found -> steps.put(ladder, found)));

        List<ListView.Row> rows = new ArrayList<>();
        Map<UUID, String> loadNames = userData.loads(owner, recipes.values());
        recipes.values().stream()
                .sorted(Comparator.comparing(load -> loadNames.get(load.getId()), String.CASE_INSENSITIVE_ORDER))
                .forEach(load -> rows.add(row("Ladung", ListView.Cell.of(loadNames.get(load.getId()))
                        .link("/loads/" + load.getId() + "/edit").breakable())));
        Map<UUID, String> ladderNames = userData.ladders(owner, steps.values());
        steps.values().forEach(ladder -> rows.add(row("Ladeleiter", ListView.Cell.of(ladderNames.get(ladder.getId()))
                .link("/ladders/" + ladder.getId() + "/edit").breakable().sub(loadedOn(ladder)))));
        cartridges.stream()
                .filter(batch -> batch.getLadder() == null)
                .sorted(Comparator.comparing(CartridgeBatch::getLoadedOn).reversed())
                .forEach(batch -> rows.add(cartridgeBatch(batch, "Patronencharge", owner)));
        return rows;
    }

    private List<ListView.Row> madeOf(Recipe recipe, AppUser owner) {
        return recipe.hasLots()
                ? lots(recipe.getProcessedCase(), recipe.getBulletLot(), recipe.getPowderLot(), recipe.getPrimerLot(), owner)
                : List.of();
    }

    /** The case batch and the lots of bullet, powder and primer, as far as they are known. */
    private List<ListView.Row> lots(UUID processedCase, UUID bulletLot, UUID powderLot, UUID primerLot, AppUser owner) {
        UUID id = owner.getId();
        Map<UUID, String> manufacturers = lookup.manufacturerNames();
        List<ListView.Row> rows = new ArrayList<>();
        if (processedCase != null) {
            cases.findByIdAndOwner(processedCase, id).ifPresent(batch -> rows.add(caseBatch(batch, "Hülsencharge")));
        }
        if (bulletLot != null) {
            bulletLots.findByIdAndOwner(bulletLot, id).ifPresent(lot -> {
                Bullet bullet = bullets.findById(lot.getBullet()).orElseThrow();
                rows.add(lot("Geschoss-Los", lot.describe(), lot.isUsedUp(), "/bullet-lots/" + lot.getId(),
                        manufacturers.get(bullet.getManufacturer()) + " " + bullet.getName() + " "
                                + owner.getWeightUnit().formatBullet(bullet.getWeight())));
            });
        }
        if (powderLot != null) {
            powderLots.findByIdAndOwner(powderLot, id).ifPresent(lot -> rows.add(lot("Pulver-Los",
                    number(lot.getLotNumber()), lot.isUsedUp(), "/powder-lots/" + lot.getId(),
                    powders.findById(lot.getPowder()).map(powder -> manufacturers.get(powder.getManufacturer())
                            + " " + powder.getName()).orElse(null))));
        }
        if (primerLot != null) {
            primerLots.findByIdAndOwner(primerLot, id).ifPresent(lot -> rows.add(lot("Zündhütchen-Los",
                    number(lot.getLotNumber()), lot.isUsedUp(), "/primer-lots/" + lot.getId(),
                    primers.findById(lot.getPrimer()).map(primer -> manufacturers.get(primer.getManufacturer())
                            + " " + primer.getName()).orElse(null))));
        }
        return rows;
    }

    private ListView.Row casingLot(CasingLot lot) {
        return lot("Hülsen-Los", lot.describe(), lot.isUsedUp(), "/casing-lots/" + lot.getId(), casingProducts.describe(lot));
    }

    private ListView.Row lot(String kind, String number, boolean usedUp, String path, String product) {
        return row(kind, ListView.Cell.of(number).link(path + "/edit").sub(product)
                .withBadge(usedUp ? "verladen" : null, "secondary"));
    }

    /** "H-7K3QF", below it "Lapua Match 6.5 Creedmoor, Los C1, begonnen 01.11.2026". */
    private ListView.Row caseBatch(ProcessedCase batch, String kind) {
        String lot = casingLots.findByIdAndOwner(batch.getCasingLot(), batch.getOwner())
                .map(found -> casingProducts.describe(found) + ", Los " + found.describe()).orElse("");
        return row(kind, ListView.Cell.code(ShortCode.Kind.CASES.format(batch.getCode()))
                .link("/processed-cases/" + batch.getId() + "/edit")
                .sub(lot + ", begonnen " + DATE.format(batch.getProcessedOn()))
                .withBadge(batch.getCompletedOn() == null ? "in Bearbeitung" : null, "warning"));
    }

    /** "P-4MT9X", below it "01.11.2026, 20 Stück, 42.5 gr Vihtavuori N555, ...". */
    private ListView.Row cartridgeBatch(CartridgeBatch batch, String kind, AppUser owner) {
        String name = userData.batches(owner, List.of(batch)).get(batch.getId());
        // a step of a ladder has no page of its own: it leads to its ladder
        String path = batch.getLadder() != null ? "/ladders/" + batch.getLadder() + "/edit"
                : "/cartridge-batches/" + batch.getId() + "/edit";
        return row(kind, ListView.Cell.code(ShortCode.Kind.CARTRIDGES.format(batch.getCode())).link(path).sub(name));
    }

    private ListView.Row load(Load load, AppUser owner) {
        String path = load.getLadder() != null ? "/ladders/" + load.getLadder() + "/edit" : "/loads/" + load.getId() + "/edit";
        return row(load.getLadder() != null ? "Ladeleiter" : "Ladung",
                ListView.Cell.of(userData.loads(owner, List.of(load)).get(load.getId())).link(path).breakable());
    }

    private List<ListView.Row> seriesOf(List<VelocitySeries> measured) {
        return measured.stream().map(found -> row("Messreihe", ListView.Cell.of("Messreihe vom "
                + DATE.format(found.getMeasuredOn())).link("/velocity-series/" + found.getId() + "/edit"))).toList();
    }

    /** "geladen 29.11.2026, 5 Stufen"; null for a ladder without steps. */
    private String loadedOn(Ladder ladder) {
        List<CartridgeBatch> steps = batches.findByOwnerAndLadder(ladder.getOwner(), ladder.getId());
        return steps.stream().map(CartridgeBatch::getLoadedOn).min(Comparator.naturalOrder())
                .map(day -> "geladen " + DATE.format(day) + ", " + steps.size() + " Stufen").orElse(null);
    }


    private static String number(String lotNumber) {
        return lotNumber == null ? "ohne Losnummer" : lotNumber;
    }

    private static ListView.Row row(String kind, ListView.Cell entry) {
        // an entry may be a long name, e.g. a lot without a number: it breaks instead of widening the card
        return ListView.Row.of(null, List.of(), Stream.of(ListView.Cell.of(kind).keepTogether(), entry.breakable())
                .toList());
    }
}
