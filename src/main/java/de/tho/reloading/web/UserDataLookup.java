package de.tho.reloading.web;

import de.tho.reloading.entity.AppUser;
import de.tho.reloading.utility.DateFormats;
import de.tho.reloading.entity.Bullet;
import de.tho.reloading.entity.CartridgeBatch;
import de.tho.reloading.entity.Casing;
import de.tho.reloading.entity.Die;
import de.tho.reloading.entity.DiePart;
import de.tho.reloading.entity.Ladder;
import de.tho.reloading.entity.Load;
import de.tho.reloading.entity.Recipe;
import de.tho.reloading.entity.Powder;
import de.tho.reloading.entity.Rifle;
import de.tho.reloading.repository.BulletRepository;
import de.tho.reloading.repository.CasingRepository;
import de.tho.reloading.repository.DiePartRepository;
import de.tho.reloading.repository.DieRepository;
import de.tho.reloading.repository.LoadRepository;
import de.tho.reloading.repository.PowderRepository;
import de.tho.reloading.repository.RifleRepository;
import de.tho.reloading.utility.DieKind;
import de.tho.reloading.utility.DiePartKind;
import de.tho.reloading.utility.WeightUnit;
import org.springframework.stereotype.Component;

import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Names for the data of one user, for select boxes and lists. Everything is looked up with the owner. */
@Component
public class UserDataLookup {

    // in the format of the user, see DateFormats
    private static final DateFormats.Formatter DATE = DateFormats.DATE;

    private final RifleRepository rifleRepository;
    private final LoadRepository loadRepository;
    private final CasingRepository casingRepository;
    private final BulletRepository bulletRepository;
    private final PowderRepository powderRepository;
    private final MasterDataLookup lookup;
    private final DieRepository dieRepository;
    private final DiePartRepository diePartRepository;
    private final CasingProducts casingProducts;

    public UserDataLookup(RifleRepository rifleRepository, LoadRepository loadRepository,
                          CasingRepository casingRepository, BulletRepository bulletRepository,
                          PowderRepository powderRepository, MasterDataLookup lookup, DieRepository dieRepository,
                          DiePartRepository diePartRepository, CasingProducts casingProducts) {
        this.casingProducts = casingProducts;
        this.dieRepository = dieRepository;
        this.diePartRepository = diePartRepository;
        this.rifleRepository = rifleRepository;
        this.loadRepository = loadRepository;
        this.casingRepository = casingRepository;
        this.bulletRepository = bulletRepository;
        this.powderRepository = powderRepository;
        this.lookup = lookup;
    }

    /**
     * The dies of this kind of the user that fit this caliber, sorted by name: id to their name as in
     * {@link #die}. An expander die without caliber fits any.
     *
     * @param caliber null for all of the kind
     * @param kept    a die to offer anyway, e.g. the one chosen so far; may be null
     */
    public Map<UUID, String> dies(AppUser user, DieKind kind, UUID caliber, UUID kept) {
        Map<UUID, String> manufacturers = lookup.manufacturerNames();
        Map<UUID, String> calibers = lookup.caliberNames();
        Map<UUID, String> names = new LinkedHashMap<>();
        dieRepository.findByOwnerAndKind(user.getId(), kind).stream()
                .filter(die -> caliber == null || die.getCaliber() == null || caliber.equals(die.getCaliber())
                        || die.getId().equals(kept))
                .map(die -> Map.entry(die.getId(), name(die, manufacturers, calibers)))
                .sorted(Map.Entry.comparingByValue(String.CASE_INSENSITIVE_ORDER))
                .forEach(entry -> names.put(entry.getKey(), entry.getValue()));
        return names;
    }

    /**
     * What a die is called: "Redding Type S Full Length Bushing, 6.5 Creedmoor (Vollkalibriert, Bushing)";
     * empty for null or a die of somebody else.
     */
    public String die(AppUser user, UUID id) {
        return id == null ? "" : dieRepository.findByIdAndOwner(id, user.getId())
                .map(die -> name(die, lookup.manufacturerNames(), lookup.caliberNames())).orElse("");
    }

    private static String name(Die die, Map<UUID, String> manufacturers, Map<UUID, String> calibers) {
        // the maker may be unknown
        String name = (die.getManufacturer() == null ? "" : manufacturers.get(die.getManufacturer()) + " ") + die.getModel()
                + (die.getCaliber() == null ? "" : ", " + calibers.get(die.getCaliber()));
        if (die.getKind() == DieKind.SIZING) {
            name += " (" + die.getCalibration().getLabel() + (die.isBushing() ? ", Bushing)" : ")");
        } else if (die.isInterchangeableStem()) {
            name += " (Wechselstempel)";
        }
        return name;
    }

    /**
     * The bushings or mandrels of the user, sorted by manufacturer and diameter: id to their name as in
     * {@link #diePart}.
     */
    public Map<UUID, String> dieParts(AppUser user, DiePartKind kind) {
        Map<UUID, String> manufacturers = lookup.manufacturerNames();
        Map<UUID, String> names = new LinkedHashMap<>();
        diePartRepository.findByOwnerAndKind(user.getId(), kind).stream()
                .sorted(Comparator.comparing((DiePart part) -> part.getManufacturer() == null ? ""
                                : manufacturers.get(part.getManufacturer()), String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(DiePart::getDiameter))
                .forEach(part -> names.put(part.getId(), name(part, manufacturers)));
        return names;
    }

    /**
     * Who made the dies and the bushings and mandrels of the user: id to manufacturer, only where it is known.
     * For the form of a processed case, which offers only the parts that fit the chosen die.
     */
    public Map<UUID, UUID> dieMakers(AppUser user) {
        Map<UUID, UUID> makers = new HashMap<>();
        dieRepository.findByOwner(user.getId()).stream().filter(die -> die.getManufacturer() != null)
                .forEach(die -> makers.put(die.getId(), die.getManufacturer()));
        diePartRepository.findByOwner(user.getId()).stream().filter(part -> part.getManufacturer() != null)
                .forEach(part -> makers.put(part.getId(), part.getManufacturer()));
        return makers;
    }

    /** The sizing dies of the user that take a bushing; the bushing field is shown only with one of them. */
    public Set<UUID> bushingDies(AppUser user) {
        return dieRepository.findByOwnerAndKind(user.getId(), DieKind.SIZING).stream()
                .filter(Die::isBushing).map(Die::getId).collect(Collectors.toSet());
    }

    /** What a bushing or mandrel is called: "Redding 7.341 mm (0.289 in), Titannitrid"; empty for null. */
    public String diePart(AppUser user, UUID id) {
        return id == null ? "" : diePartRepository.findByIdAndOwner(id, user.getId())
                .map(part -> name(part, lookup.manufacturerNames())).orElse("");
    }

    static String name(DiePart part, Map<UUID, String> manufacturers) {
        return (part.getManufacturer() == null ? "" : manufacturers.get(part.getManufacturer()) + " ")
                + part.getKind().format(part.getDiameter())
                + (part.getName() == null ? "" : ", " + part.getName());
    }

    /** The rifles of the user sorted by name: id to "name (caliber)". */
    public Map<UUID, String> rifles(AppUser user) {
        Map<UUID, String> calibers = lookup.caliberNames();
        Map<UUID, String> names = new LinkedHashMap<>();
        rifleRepository.findByOwner(user.getId()).stream()
                .sorted(Comparator.comparing(Rifle::getName, String.CASE_INSENSITIVE_ORDER))
                .forEach(rifle -> names.put(rifle.getId(),
                        rifle.getName() + " (" + calibers.get(rifle.getCaliber()) + ")"));
        return names;
    }

    /**
     * What tells these loads apart: id to "42.5 gr Vihtavuori N555, Hornady ELD Match 140 gr, Lapua 6.5 Creedmoor",
     * weights in the unit of the user. A step of a ladder says so: "Ladeleiter, Stufe 3: 42.5 gr ...".
     */
    public Map<UUID, String> loads(AppUser user, Collection<Load> loads) {
        WeightUnit unit = user.getWeightUnit();
        Function<Recipe, String> products = products(user);
        Map<UUID, String> names = new HashMap<>();
        for (Load load : loads) {
            names.put(load.getId(), (load.getLadder() == null ? "" : "Ladeleiter, Stufe " + load.getLadderStep() + ": ")
                    + unit.format(load.getPowderCharge()) + " " + unit.getSymbol() + " " + products.apply(load));
        }
        return names;
    }

    /** What tells these ladders apart: id to "Vihtavuori N555, Hornady ELD Match 140 gr, Lapua 6.5 Creedmoor". */
    public Map<UUID, String> ladders(AppUser user, Collection<Ladder> ladders) {
        Function<Recipe, String> products = products(user);
        Map<UUID, String> names = new HashMap<>();
        ladders.forEach(ladder -> names.put(ladder.getId(), products.apply(ladder)));
        return names;
    }

    /**
     * Names a recipe by powder and bullet only: "Vihtavuori N555, Hornady ELD Match 140 gr". For a place where the
     * cases are the same for all that is listed, e.g. the cartridges a batch of cases was collected from.
     */
    public Function<Recipe, String> powderAndBullet(AppUser user) {
        WeightUnit unit = user.getWeightUnit();
        Map<UUID, String> manufacturers = lookup.manufacturerNames();
        Map<UUID, Powder> powders = powderRepository.findAll().stream()
                .collect(Collectors.toMap(Powder::getId, Function.identity()));
        Map<UUID, Bullet> bullets = bulletRepository.findAll().stream()
                .collect(Collectors.toMap(Bullet::getId, Function.identity()));
        return recipe -> {
            Powder powder = powders.get(recipe.getPowder());
            Bullet bullet = bullets.get(recipe.getBullet());
            return manufacturers.get(powder.getManufacturer()) + " " + powder.getName() + ", "
                    + manufacturers.get(bullet.getManufacturer()) + " " + bullet.getName() + " "
                    + unit.formatBullet(bullet.getWeight());
        };
    }

    /** Names a recipe by its products: "Vihtavuori N555, Hornady ELD Match 140 gr, Lapua 6.5 Creedmoor". */
    private Function<Recipe, String> products(AppUser user) {
        WeightUnit unit = user.getWeightUnit();
        Map<UUID, String> manufacturers = lookup.manufacturerNames();
        Map<UUID, String> calibers = lookup.caliberNames();
        Map<UUID, Powder> powders = powderRepository.findAll().stream()
                .collect(Collectors.toMap(Powder::getId, Function.identity()));
        Map<UUID, Bullet> bullets = bulletRepository.findAll().stream()
                .collect(Collectors.toMap(Bullet::getId, Function.identity()));
        Map<UUID, Casing> casings = casingRepository.findAll().stream()
                .collect(Collectors.toMap(Casing::getId, Function.identity()));
        return recipe -> {
            Powder powder = powders.get(recipe.getPowder());
            Bullet bullet = bullets.get(recipe.getBullet());
            Casing casing = recipe.getCasing() == null ? null : casings.get(recipe.getCasing());
            return manufacturers.get(powder.getManufacturer()) + " " + powder.getName() + ", "
                    + manufacturers.get(bullet.getManufacturer()) + " " + bullet.getName() + " "
                    + unit.formatBullet(bullet.getWeight()) + ", "
                    // without a casing the cases are factory ammunition, named by their lot
                    + (casing != null ? casing.describe(manufacturers.get(casing.getManufacturer()),
                    calibers.get(casing.getCaliber())) : casingProducts.describe(casingProducts.of(recipe)));
        };
    }

    /**
     * All loads of the user but the steps of ladders: id to its name as in {@link #loads(AppUser, Collection)},
     * sorted by that name.
     */
    public Map<UUID, String> loads(AppUser user) {
        Map<UUID, String> names = loads(user, loadRepository.findByOwnerAndLadderIsNull(user.getId()));
        return names.entrySet().stream()
                .sorted(Map.Entry.comparingByValue(String.CASE_INSENSITIVE_ORDER))
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, (a, b) -> a, LinkedHashMap::new));
    }

    /**
     * What tells these cartridge batches apart: id to "01.11.2026, 20 Stück, 42.5 gr Vihtavuori N555, ...".
     * The batches must belong to the user.
     */
    public Map<UUID, String> batches(AppUser user, Collection<CartridgeBatch> batches) {
        if (batches.isEmpty()) {
            return Map.of();
        }
        Map<UUID, String> loads = loads(user, loadRepository.findByOwnerAndIdIn(user.getId(),
                batches.stream().map(CartridgeBatch::getLoad).distinct().toList()));
        Map<UUID, String> names = new HashMap<>();
        batches.forEach(batch -> names.put(batch.getId(), DATE.format(batch.getLoadedOn()) + ", "
                + batch.getQuantity() + " Stück, " + loads.get(batch.getLoad())));
        return names;
    }
}
