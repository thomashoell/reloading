package de.tho.reloading.web;

import de.tho.reloading.entity.AppUser;
import de.tho.reloading.utility.DateFormats;
import de.tho.reloading.entity.Bullet;
import de.tho.reloading.entity.BulletLot;
import de.tho.reloading.entity.Casing;
import de.tho.reloading.entity.Die;
import de.tho.reloading.entity.Lot;
import de.tho.reloading.entity.CasingLot;
import de.tho.reloading.entity.PowderLot;
import de.tho.reloading.entity.PrimerLot;
import de.tho.reloading.entity.ProcessedCase;
import de.tho.reloading.entity.Recipe;
import de.tho.reloading.repository.BulletLotRepository;
import de.tho.reloading.repository.BulletRepository;
import de.tho.reloading.repository.CaliberCatalog;
import de.tho.reloading.repository.CasingLotRepository;
import de.tho.reloading.repository.CasingRepository;
import de.tho.reloading.repository.DieRepository;
import de.tho.reloading.repository.PowderLotRepository;
import de.tho.reloading.repository.PowderRepository;
import de.tho.reloading.repository.PrimerLotRepository;
import de.tho.reloading.repository.PrimerRepository;
import de.tho.reloading.repository.ProcessedCaseRepository;
import de.tho.reloading.repository.SeatingStemRepository;
import de.tho.reloading.repository.RifleRepository;
import de.tho.reloading.utility.Calibration;
import de.tho.reloading.utility.DieKind;
import de.tho.reloading.utility.ShortCode;
import de.tho.reloading.utility.WeightUnit;
import org.springframework.stereotype.Component;
import org.springframework.ui.Model;
import org.springframework.validation.Errors;

import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * What a load and a ladder share: the products of the recipe, and the case batch and lots cartridges of a recipe
 * are made of. Checks what a form sends and puts the choices of a form into its model.
 * <p>
 * Field names are the same in all forms (caliber, casing, ..., processedCase, bulletLot, ...), so errors are
 * rejected on those fields.
 */
@Component
public class RecipeChecks {

    /**
     * What a recipe is made of as a form sends it: the case batch and the lots. The caliber is not stored; chosen
     * first it narrows down what fits, otherwise it follows from the case batch.
     */
    public interface Lots {

        UUID getCaliber();

        UUID getProcessedCase();

        UUID getBulletLot();

        UUID getPowderLot();

        UUID getPrimerLot();

        UUID getRifle();
    }

    /**
     * The products of the lots of a recipe.
     *
     * @param casing null if the cases are factory ammunition that the lot names without a casing
     */
    public record Products(UUID casing, UUID bullet, UUID powder, UUID primer) {
    }

    /**
     * A choice in a select box of a recipe.
     *
     * @param calibers the ids of the calibers it fits, separated by blanks, for static/js/load-caliber.js; empty
     *                 if it fits none of those offered
     */
    public record Choice(UUID id, String label, String calibers) {
    }

    // in the format of the user, see DateFormats
    private static final DateFormats.Formatter DATE = DateFormats.DATE;

    private final MasterDataLookup lookup;
    private final CaliberCatalog caliberCatalog;
    private final CasingRepository casingRepository;
    private final BulletRepository bulletRepository;
    private final PowderRepository powderRepository;
    private final PrimerRepository primerRepository;
    private final RifleRepository rifleRepository;
    private final ProcessedCaseRepository processedCaseRepository;
    private final CasingLotRepository casingLotRepository;
    private final BulletLotRepository bulletLotRepository;
    private final PowderLotRepository powderLotRepository;
    private final PrimerLotRepository primerLotRepository;
    private final UserDataLookup userData;
    private final DieRepository dieRepository;
    private final SeatingStemRepository stemRepository;
    private final CasingProducts casingProducts;

    public RecipeChecks(MasterDataLookup lookup, CaliberCatalog caliberCatalog, CasingRepository casingRepository,
                        BulletRepository bulletRepository, PowderRepository powderRepository,
                        PrimerRepository primerRepository, RifleRepository rifleRepository,
                        ProcessedCaseRepository processedCaseRepository, CasingLotRepository casingLotRepository,
                        BulletLotRepository bulletLotRepository, PowderLotRepository powderLotRepository,
                        PrimerLotRepository primerLotRepository, UserDataLookup userData,
                        DieRepository dieRepository, SeatingStemRepository stemRepository,
                        CasingProducts casingProducts) {
        this.casingProducts = casingProducts;
        this.dieRepository = dieRepository;
        this.stemRepository = stemRepository;
        this.lookup = lookup;
        this.caliberCatalog = caliberCatalog;
        this.casingRepository = casingRepository;
        this.bulletRepository = bulletRepository;
        this.powderRepository = powderRepository;
        this.primerRepository = primerRepository;
        this.rifleRepository = rifleRepository;
        this.processedCaseRepository = processedCaseRepository;
        this.casingLotRepository = casingLotRepository;
        this.bulletLotRepository = bulletLotRepository;
        this.powderLotRepository = powderLotRepository;
        this.primerLotRepository = primerLotRepository;
        this.userData = userData;
    }

    /**
     * The case batch and the lots must belong to the user, the case batch must be completed and the lots not used
     * up, unless the stored recipe is made of them already. The case batch must have the caliber chosen first, the
     * bullet must fit the caliber of the cases. Cases that are sized for one rifle only don't go with a recipe for
     * another one. The rifle must belong to the user and be of the caliber of the recipe.
     *
     * @param stored the recipe as it is stored; null for a new one
     * @return the products of the lots; null if one of them is missing
     */
    public Products recipe(Lots form, Recipe stored, AppUser user, Errors result) {
        UUID owner = user.getId();
        UUID caliber = form.getCaliber();
        if (caliber != null && !lookup.caliberNames().containsKey(caliber)) {
            result.rejectValue("caliber", "unknown", "Bitte ein Kaliber aus der Liste wählen.");
            caliber = null;
        }
        boolean rifleKnown = form.getRifle() == null
                || rifleRepository.findByIdAndOwner(form.getRifle(), owner).isPresent();
        if (!rifleKnown) {
            result.rejectValue("rifle", "unknown", "Bitte eine Waffe aus der Liste wählen.");
        }
        UUID casing = null;
        boolean casesFound = false;
        if (form.getProcessedCase() != null) {
            ProcessedCase cases = processedCaseRepository.findByIdAndOwner(form.getProcessedCase(), owner).orElse(null);
            CasingProducts.Product product = cases == null ? null : casingProducts.of(cases);
            UUID casesCaliber = product == null ? null : product.caliber();
            UUID fixed = cases == null ? null : fixedRifle(cases);
            casesFound = product != null;
            casing = product == null ? null : product.casing();
            if (product == null) {
                result.rejectValue("processedCase", "unknown", "Bitte eine Hülsencharge aus der Liste wählen.");
            } else if (cases.getCompletedOn() == null && (stored == null || !cases.getId().equals(stored.getProcessedCase()))) {
                result.rejectValue("processedCase", "inProgress",
                        "Diese Hülsencharge ist noch in Bearbeitung. Geladen werden nur fertige Chargen.");
            } else if (caliber != null && !caliber.equals(casesCaliber)) {
                result.rejectValue("processedCase", "wrongCaliber", "Diese Hülsencharge hat nicht das gewählte Kaliber.");
            } else if (fixed != null && form.getRifle() != null && rifleKnown && !fixed.equals(form.getRifle())) {
                Map<UUID, String> rifles = userData.rifles(user);
                result.rejectValue("processedCase", "fixed", "Diese Hülsen sind teilkalibriert für " + rifles.get(fixed)
                        + ", die Waffe ist " + rifles.get(form.getRifle()) + ".");
            }
            if (caliber == null) {
                caliber = casesCaliber;
            }
        }
        // the rifle shoots the caliber of the recipe; one that is stored with another stays as it is
        if (caliber != null && form.getRifle() != null && rifleKnown
                && !(stored != null && form.getRifle().equals(stored.getRifle()))
                && !caliber.equals(rifleRepository.findByIdAndOwner(form.getRifle(), owner).orElseThrow().getCaliber())) {
            result.rejectValue("rifle", "wrongCaliber", "Diese Waffe hat ein anderes Kaliber als die Ladung.");
        }
        Set<UUID> kept = stored == null || !stored.hasLots() ? Set.of()
                : Set.of(stored.getBulletLot(), stored.getPowderLot(), stored.getPrimerLot());
        UUID bullet = null;
        if (form.getBulletLot() != null) {
            BulletLot lot = bulletLotRepository.findByIdAndOwner(form.getBulletLot(), owner).orElse(null);
            if (lot == null) {
                result.rejectValue("bulletLot", "unknown", "Bitte ein Geschoss-Los aus der Liste wählen.");
            } else {
                bullet = lot.getBullet();
                if (lot.isUsedUp() && !kept.contains(lot.getId())) {
                    result.rejectValue("bulletLot", "usedUp", USED_UP);
                } else if (caliber != null && !LoadController.fits(bulletRepository.findById(bullet).orElseThrow(),
                        caliberCatalog.bulletDiameters().get(caliber))) {
                    result.rejectValue("bulletLot", "wrongDiameter", "Dieses Geschoss passt nicht zum Kaliber.");
                }
            }
        }
        UUID powder = null;
        if (form.getPowderLot() != null) {
            PowderLot lot = powderLotRepository.findByIdAndOwner(form.getPowderLot(), owner).orElse(null);
            if (lot == null) {
                result.rejectValue("powderLot", "unknown", "Bitte ein Pulver-Los aus der Liste wählen.");
            } else {
                powder = lot.getPowder();
                if (lot.isUsedUp() && !kept.contains(lot.getId())) {
                    result.rejectValue("powderLot", "usedUp", USED_UP);
                }
            }
        }
        UUID primer = null;
        if (form.getPrimerLot() != null) {
            PrimerLot lot = primerLotRepository.findByIdAndOwner(form.getPrimerLot(), owner).orElse(null);
            if (lot == null) {
                result.rejectValue("primerLot", "unknown", "Bitte ein Zündhütchen-Los aus der Liste wählen.");
            } else {
                primer = lot.getPrimer();
                if (lot.isUsedUp() && !kept.contains(lot.getId())) {
                    result.rejectValue("primerLot", "usedUp", USED_UP);
                }
            }
        }
        return !casesFound || bullet == null || powder == null || primer == null ? null
                : new Products(casing, bullet, powder, primer);
    }

    /**
     * Model attributes for the form of a recipe, see fragments/recipe.html: calibers, the calibers of the case
     * batches there are; caseBatches, bulletLots, powderLots and primerLots, choices grouped by their product;
     * rifles. Case batches are the completed ones, lots those that are not used up; what the form holds or the
     * recipe is made of stays whatever it is. Case batches and bullet lots carry the calibers they fit, so the
     * page can narrow them down (static/js/load-caliber.js).
     *
     * @param stored the recipe as it is stored; null for a new one
     */
    public void describeRecipe(Lots form, Recipe stored, AppUser user, Model model) {
        UUID owner = user.getId();
        WeightUnit unit = user.getWeightUnit();
        Map<UUID, String> manufacturers = lookup.manufacturerNames();
        Map<UUID, String> caliberNames = lookup.caliberNames();
        Map<UUID, String> rifles = userData.rifles(user);
        Set<UUID> chosen = new java.util.HashSet<>();
        java.util.stream.Stream.of(form.getProcessedCase(), form.getBulletLot(), form.getPowderLot(), form.getPrimerLot())
                .filter(java.util.Objects::nonNull).forEach(chosen::add);
        if (stored != null && stored.hasLots()) {
            chosen.addAll(List.of(stored.getProcessedCase(), stored.getBulletLot(), stored.getPowderLot(), stored.getPrimerLot()));
        }

        Map<UUID, CasingLot> casingLots = casingLotRepository.findByOwner(owner).stream()
                .collect(Collectors.toMap(CasingLot::getId, Function.identity()));
        // what the cases of each lot are
        Map<UUID, CasingProducts.Product> products = new java.util.HashMap<>();
        casingLots.values().forEach(lot -> {
            CasingProducts.Product product = casingProducts.of(lot);
            if (product != null) {
                products.put(lot.getId(), product);
            }
        });
        List<ProcessedCase> batches = processedCaseRepository.findByOwner(owner).stream()
                .filter(cases -> cases.getCompletedOn() != null || chosen.contains(cases.getId()))
                .filter(cases -> products.containsKey(cases.getCasingLot()))
                .sorted(Comparator.comparing(ProcessedCase::getProcessedOn).thenComparing(ProcessedCase::getId).reversed())
                .toList();

        // the calibers there are cases of, and the one chosen
        Map<UUID, String> calibers = new LinkedHashMap<>();
        java.util.stream.Stream.concat(
                        batches.stream().map(cases -> products.get(cases.getCasingLot()).caliber()),
                        java.util.stream.Stream.ofNullable(form.getCaliber()))
                .filter(caliberNames::containsKey).distinct()
                .sorted(Comparator.comparing(caliberNames::get, String.CASE_INSENSITIVE_ORDER))
                .forEach(id -> calibers.put(id, caliberNames.get(id)));
        model.addAttribute("calibers", calibers);

        Map<String, List<Choice>> caseBatches = new java.util.TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (ProcessedCase cases : batches) {
            CasingLot lot = casingLots.get(cases.getCasingLot());
            CasingProducts.Product product = products.get(lot.getId());
            UUID fixed = fixedRifle(cases);
            String label = ShortCode.Kind.CASES.format(cases.getCode()) + " · Los " + lot.describe()
                    + ", " + DATE.format(cases.getProcessedOn())
                    + (cases.getQuantity() == null ? "" : ", " + cases.getQuantity() + " Stück")
                    + ", " + cases.getTimesFired() + "× verschossen"
                    + (fixed == null ? "" : ", teilkalibriert für " + rifles.get(fixed))
                    + (cases.getCompletedOn() == null ? " (in Bearbeitung)" : "");
            caseBatches.computeIfAbsent(casingProducts.describe(product), key -> new java.util.ArrayList<>())
                    .add(new Choice(cases.getId(), label, product.caliber().toString()));
        }
        model.addAttribute("caseBatches", caseBatches);

        Map<UUID, BigDecimal> diameters = caliberCatalog.bulletDiameters();
        Map<String, List<Choice>> bulletLots = new java.util.TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (BulletLot lot : inStock(bulletLotRepository.findByOwner(owner), BulletLot::getId, chosen)) {
            Bullet bullet = bulletRepository.findById(lot.getBullet()).orElse(null);
            if (bullet == null) {
                continue;
            }
            String fits = calibers.keySet().stream()
                    .filter(caliber -> LoadController.fits(bullet, diameters.get(caliber)))
                    .map(UUID::toString).collect(Collectors.joining(" "));
            // the product with the lot: the closed select box shows only the option
            String product = manufacturers.get(bullet.getManufacturer()) + " " + bullet.getName() + " "
                    + unit.formatBullet(bullet.getWeight());
            bulletLots.computeIfAbsent(product, key -> new java.util.ArrayList<>())
                    .add(new Choice(lot.getId(), product + " · " + lot.describe() + used(lot), fits));
        }
        model.addAttribute("bulletLots", sorted(bulletLots));

        Map<String, List<Choice>> powderLots = new java.util.TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (PowderLot lot : inStock(powderLotRepository.findByOwner(owner), PowderLot::getId, chosen)) {
            powderRepository.findById(lot.getPowder()).ifPresent(powder -> {
                String product = manufacturers.get(powder.getManufacturer()) + " " + powder.getName();
                powderLots.computeIfAbsent(product, key -> new java.util.ArrayList<>())
                        .add(new Choice(lot.getId(), product + " · " + lotNumber(lot.getLotNumber()) + used(lot), ""));
            });
        }
        model.addAttribute("powderLots", sorted(powderLots));

        Map<String, List<Choice>> primerLots = new java.util.TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (PrimerLot lot : inStock(primerLotRepository.findByOwner(owner), PrimerLot::getId, chosen)) {
            primerRepository.findById(lot.getPrimer()).ifPresent(primer -> {
                String product = manufacturers.get(primer.getManufacturer()) + " " + primer.getName();
                primerLots.computeIfAbsent(product, key -> new java.util.ArrayList<>())
                        .add(new Choice(lot.getId(), product + " · " + lotNumber(lot.getLotNumber()) + used(lot), ""));
            });
        }
        model.addAttribute("primerLots", sorted(primerLots));
        model.addAttribute("rifles", rifles);
        // a rifle is offered for a recipe of its caliber only, see static/js/load-caliber.js
        Map<UUID, String> rifleCalibers = new java.util.HashMap<>();
        rifleRepository.findByOwner(owner).forEach(rifle -> rifleCalibers.put(rifle.getId(),
                rifle.getCaliber().toString()));
        model.addAttribute("rifleCalibers", rifleCalibers);
    }

    /**
     * What a recipe from before is made of, for its page: "Lapua Match 6.5 Creedmoor, Hornady ELD Match 140 gr,
     * Vihtavuori N555, CCI BR-4"; null for a recipe made of lots.
     */
    public String legacyProducts(Recipe recipe, AppUser user) {
        if (recipe == null || recipe.hasLots()) {
            return null;
        }
        Map<UUID, String> manufacturers = lookup.manufacturerNames();
        Casing casing = casingRepository.findById(recipe.getCasing()).orElseThrow();
        Bullet bullet = bulletRepository.findById(recipe.getBullet()).orElseThrow();
        return casing.describe(manufacturers.get(casing.getManufacturer()), lookup.caliberNames().get(casing.getCaliber()))
                + ", " + manufacturers.get(bullet.getManufacturer()) + " " + bullet.getName() + " "
                + user.getWeightUnit().formatBullet(bullet.getWeight())
                + ", " + powderRepository.findById(recipe.getPowder())
                .map(powder -> manufacturers.get(powder.getManufacturer()) + " " + powder.getName()).orElse("")
                + ", " + primerRepository.findById(recipe.getPrimer())
                .map(primer -> manufacturers.get(primer.getManufacturer()) + " " + primer.getName()).orElse("");
    }

    /**
     * The case batch and lots of a recipe made of lots, to show them: "H-7K3QF (Lapua Match ...)", ...; empty for
     * a recipe from before.
     */
    public List<String> describeLotsOf(Recipe recipe, AppUser user) {
        if (recipe == null || !recipe.hasLots()) {
            return List.of();
        }
        UUID owner = user.getId();
        Map<UUID, String> manufacturers = lookup.manufacturerNames();
        List<String> lines = new java.util.ArrayList<>();
        processedCaseRepository.findByIdAndOwner(recipe.getProcessedCase(), owner).ifPresent(cases -> {
            CasingLot lot = casingLotRepository.findByIdAndOwner(cases.getCasingLot(), owner).orElseThrow();
            lines.add("Hülsen: " + ShortCode.Kind.CASES.format(cases.getCode()) + ", " + casingProducts.describe(lot)
                    + ", Los " + lot.describe());
        });
        bulletLotRepository.findByIdAndOwner(recipe.getBulletLot(), owner).ifPresent(lot -> {
            Bullet bullet = bulletRepository.findById(lot.getBullet()).orElseThrow();
            lines.add("Geschoss: " + manufacturers.get(bullet.getManufacturer()) + " " + bullet.getName() + " "
                    + user.getWeightUnit().formatBullet(bullet.getWeight()) + ", Los " + lot.describe() + used(lot));
        });
        powderLotRepository.findByIdAndOwner(recipe.getPowderLot(), owner).ifPresent(lot -> lines.add("Pulver: "
                + powderRepository.findById(lot.getPowder()).map(powder -> manufacturers.get(powder.getManufacturer())
                + " " + powder.getName()).orElse("") + ", Los " + lotNumber(lot.getLotNumber()) + used(lot)));
        primerLotRepository.findByIdAndOwner(recipe.getPrimerLot(), owner).ifPresent(lot -> lines.add("Zündhütchen: "
                + primerRepository.findById(lot.getPrimer()).map(primer -> manufacturers.get(primer.getManufacturer())
                + " " + primer.getName()).orElse("") + ", Los " + lotNumber(lot.getLotNumber()) + used(lot)));
        return lines;
    }

    /** Errors of fields that a page does not show, as errors of the whole form, with their messages. */
    static void asGlobal(Errors from, Errors to) {
        from.getAllErrors().forEach(error -> to.reject(error.getCode() == null ? "invalid" : error.getCode(),
                error.getDefaultMessage()));
    }

    private static String lotNumber(String number) {
        return number == null ? "ohne Losnummer" : number;
    }

    private static String used(Lot lot) {
        return lot.isUsedUp() ? " (verladen)" : "";
    }

    /** The choices of each group sorted by what they are called. */
    private static Map<String, List<Choice>> sorted(Map<String, List<Choice>> groups) {
        groups.values().forEach(choices -> choices.sort(Comparator.comparing(Choice::label, String.CASE_INSENSITIVE_ORDER)));
        return groups;
    }

    /** The caliber of the cases of a recipe, for a form that shows a stored recipe; null if not known. */
    public UUID caliberOf(Recipe recipe) {
        return casingProducts.caliberOf(recipe);
    }

    /**
     * Case batch and lots must belong to the user and fit the recipe; the case batch must be completed, unless it
     * is the one the cartridges were already made of. A lot that is used up only stays if it is one of the
     * stored ones.
     *
     * @param kept   the case batch as it is stored; null for new cartridges
     * @param stored the lots as they are stored; empty for new cartridges
     * @return the rifle the cases belong to because they are not sized over their full length; null if none
     */
    public UUID lots(Recipe recipe, UUID processedCase, UUID bulletLot, UUID powderLot, UUID primerLot, UUID kept,
                     Set<UUID> stored, UUID owner, Errors result) {
        UUID fixed = null;
        if (processedCase != null) {
            ProcessedCase cases = processedCaseRepository.findByIdAndOwner(processedCase, owner).orElse(null);
            if (cases == null) {
                result.rejectValue("processedCase", "unknown", "Bitte eine Hülsencharge aus der Liste wählen.");
            } else if (casingProducts.of(cases) == null || !casingProducts.of(cases).equals(casingProducts.of(recipe))) {
                result.rejectValue("processedCase", "wrongProduct", "Diese Hülsencharge hat nicht die Hülse der Ladung.");
            } else if (cases.getCompletedOn() == null && !cases.getId().equals(kept)) {
                result.rejectValue("processedCase", "inProgress",
                        "Diese Hülsencharge ist noch in Bearbeitung. Geladen werden nur fertige Chargen.");
            } else {
                fixed = fixedRifle(cases);
            }
        }
        if (bulletLot != null) {
            Optional<BulletLot> lot = bulletLotRepository.findByIdAndOwner(bulletLot, owner);
            if (lot.isEmpty()) {
                result.rejectValue("bulletLot", "unknown", "Bitte ein Geschoss-Los aus der Liste wählen.");
            } else if (!recipe.getBullet().equals(lot.get().getBullet())) {
                result.rejectValue("bulletLot", "wrongProduct", "Dieses Los hat nicht das Geschoss der Ladung.");
            } else if (lot.get().isUsedUp() && !stored.contains(bulletLot)) {
                result.rejectValue("bulletLot", "usedUp", USED_UP);
            }
        }
        if (powderLot != null) {
            Optional<PowderLot> lot = powderLotRepository.findByIdAndOwner(powderLot, owner);
            if (lot.isEmpty()) {
                result.rejectValue("powderLot", "unknown", "Bitte ein Pulver-Los aus der Liste wählen.");
            } else if (!recipe.getPowder().equals(lot.get().getPowder())) {
                result.rejectValue("powderLot", "wrongProduct", "Dieses Los hat nicht das Pulver der Ladung.");
            } else if (lot.get().isUsedUp() && !stored.contains(powderLot)) {
                result.rejectValue("powderLot", "usedUp", USED_UP);
            }
        }
        if (primerLot != null) {
            Optional<PrimerLot> lot = primerLotRepository.findByIdAndOwner(primerLot, owner);
            if (lot.isEmpty()) {
                result.rejectValue("primerLot", "unknown", "Bitte ein Zündhütchen-Los aus der Liste wählen.");
            } else if (!recipe.getPrimer().equals(lot.get().getPrimer())) {
                result.rejectValue("primerLot", "wrongProduct", "Dieses Los hat nicht das Zündhütchen der Ladung.");
            } else if (lot.get().isUsedUp() && !stored.contains(primerLot)) {
                result.rejectValue("primerLot", "usedUp", USED_UP);
            }
        }
        return fixed;
    }

    /**
     * The seating and crimp die of cartridges and the stem of the seating die, all optional: they must belong to
     * the user, the dies be of their kind and of the caliber of the casing of the recipe, and a stem needs a
     * seating die that takes stems. Rejected on the fields seatingDie, crimpDie and seatingStem. Whether the stem
     * is made for the bullet is only a hint, see {@link #stemHint}.
     */
    public void dies(Recipe recipe, UUID seatingDie, UUID crimpDie, UUID seatingStem, UUID owner, Errors result) {
        UUID caliber = caliberOf(recipe);
        Die seating = die(seatingDie, DieKind.SEATING, "seatingDie", caliber, owner, result);
        die(crimpDie, DieKind.CRIMP, "crimpDie", caliber, owner, result);
        if (seatingStem != null) {
            if (stemRepository.findByIdAndOwner(seatingStem, owner).isEmpty()) {
                result.rejectValue("seatingStem", "unknown", "Bitte einen Setzstempel aus der Liste wählen.");
            } else if (seating == null || !seating.isInterchangeableStem()) {
                result.rejectValue("seatingStem", "noStemDie",
                        "Ein Setzstempel gehört zu einer Setzmatrize mit Wechselstempel.");
            }
        }
    }

    /**
     * What to tell the user if the stem is not made for the bullet of the recipe, e.g. "Hinweis: Der Setzstempel
     * R80 ist nicht für dieses Geschoss eingetragen."; null if it is, or there is no stem.
     */
    public String stemHint(Recipe recipe, UUID seatingStem, UUID owner) {
        if (seatingStem == null) {
            return null;
        }
        return stemRepository.findByIdAndOwner(seatingStem, owner)
                .filter(stem -> stem.getBullets().stream().noneMatch(bullet -> bullet.bullet().equals(recipe.getBullet())))
                .map(stem -> "Hinweis: Der Setzstempel " + stem.getCode() + " ist nicht für das Geschoss der Ladung eingetragen.")
                .orElse(null);
    }

    private Die die(UUID id, DieKind kind, String field, UUID caliber, UUID owner, Errors result) {
        if (id == null) {
            return null;
        }
        Die die = dieRepository.findByIdAndOwner(id, owner).filter(found -> found.getKind() == kind).orElse(null);
        if (die == null) {
            result.rejectValue(field, "unknown", "Bitte eine " + kind.getLabel() + " aus der Liste wählen.");
        } else if (die.getCaliber() != null && !die.getCaliber().equals(caliber)) {
            result.rejectValue(field, "wrongCaliber", "Diese Matrize hat nicht das Kaliber der Hülse.");
            return null;
        }
        return die;
    }

    /**
     * Model attributes seatingDies and crimpDies: the dies of the caliber of the casing of the recipe; the ones
     * chosen so far stay whatever they are. seatingStems: all stems of the user, those made for the bullet of the
     * recipe first and marked; stemHint, see {@link #stemHint}.
     */
    public void describeDies(Recipe recipe, UUID seatingDie, UUID crimpDie, UUID seatingStem, AppUser user,
                             Model model) {
        UUID caliber = caliberOf(recipe);
        model.addAttribute("seatingDies", userData.dies(user, DieKind.SEATING, caliber, seatingDie));
        model.addAttribute("crimpDies", userData.dies(user, DieKind.CRIMP, caliber, crimpDie));
        Map<UUID, String> manufacturers = lookup.manufacturerNames();
        Map<UUID, String> stems = new LinkedHashMap<>();
        stemRepository.findByOwner(user.getId()).stream()
                .map(stem -> {
                    boolean fits = stem.getBullets().stream().anyMatch(bullet -> bullet.bullet().equals(recipe.getBullet()));
                    return Map.entry(stem.getId(), (fits ? "0" : "1")
                            + (stem.getManufacturer() == null ? "" : manufacturers.get(stem.getManufacturer()) + " ")
                            + stem.getCode() + (fits ? " – für dieses Geschoss" : ""));
                })
                .sorted(Map.Entry.comparingByValue(String.CASE_INSENSITIVE_ORDER))
                .forEach(entry -> stems.put(entry.getKey(), entry.getValue().substring(1)));
        model.addAttribute("seatingStems", stems);
        model.addAttribute("stemHint", stemHint(recipe, seatingStem, user.getId()));
    }

    /**
     * Model attributes caseBatches, bulletLots, powderLots and primerLots: what fits the recipe. Case batches are
     * the completed ones of its casing, newest first; the one in use stays whatever it is. Lots that are used up
     * are left out, but for those that are chosen.
     *
     * @param chosen the lots the form holds
     */
    public void describeLots(Recipe recipe, UUID kept, Set<UUID> chosen, AppUser user, Model model) {
        UUID owner = user.getId();
        Map<UUID, String> rifles = userData.rifles(user);
        Map<UUID, CasingLot> casingLots = casingLotRepository.findByOwner(owner).stream()
                .collect(Collectors.toMap(CasingLot::getId, Function.identity()));
        // the case batches of the same cases as the recipe
        CasingProducts.Product wanted = casingProducts.of(recipe);
        Map<UUID, CasingProducts.Product> products = new java.util.HashMap<>();
        Map<UUID, String> caseBatches = new LinkedHashMap<>();
        processedCaseRepository.findByOwner(owner).stream()
                .filter(cases -> wanted != null && wanted.equals(products.computeIfAbsent(cases.getCasingLot(),
                        lot -> casingProducts.of(casingLots.get(lot)))))
                .filter(cases -> cases.getCompletedOn() != null || cases.getId().equals(kept))
                .sorted(Comparator.comparing(ProcessedCase::getProcessedOn).thenComparing(ProcessedCase::getId).reversed())
                .forEach(cases -> {
                    UUID fixed = fixedRifle(cases);
                    caseBatches.put(cases.getId(), "Los " + casingLots.get(cases.getCasingLot()).describe()
                            + ", " + DATE.format(cases.getProcessedOn())
                            + (cases.getQuantity() == null ? "" : ", " + cases.getQuantity() + " Stück") + ", "
                            + cases.getTimesFired() + "× verschossen"
                            + (fixed == null ? "" : ", teilkalibriert für " + rifles.get(fixed)));
                });
        model.addAttribute("caseBatches", caseBatches);
        model.addAttribute("bulletLots", lots(inStock(bulletLotRepository.findByOwnerAndBullet(owner, recipe.getBullet()),
                BulletLot::getId, chosen), BulletLot::getId, BulletLot::describe));
        model.addAttribute("powderLots", lots(inStock(powderLotRepository.findByOwnerAndPowder(owner, recipe.getPowder()),
                PowderLot::getId, chosen), PowderLot::getId, PowderLot::getLotNumber));
        model.addAttribute("primerLots", lots(inStock(primerLotRepository.findByOwnerAndPrimer(owner, recipe.getPrimer()),
                PrimerLot::getId, chosen), PrimerLot::getId, PrimerLot::getLotNumber));
    }

    /**
     * The rifle cases belong to because they are not sized over their full length; null if they are sized fully,
     * not at all, or were never assigned a rifle.
     */
    static UUID fixedRifle(ProcessedCase cases) {
        Calibration method = cases.getCalibrationMethod();
        return method == null || method == Calibration.FULL ? null : cases.getFiredFrom();
    }

    static final String USED_UP = "Dieses Los ist verladen. Bitte ein anderes wählen.";

    /** The lots that are not used up, and those that are chosen anyway. */
    static <L extends Lot> List<L> inStock(List<L> lots, Function<L, UUID> id, Set<UUID> chosen) {
        return lots.stream().filter(lot -> !lot.isUsedUp() || chosen.contains(id.apply(lot))).toList();
    }

    /** Lots for a select box, sorted by lot number: id to lot number. */
    private static <L> Map<UUID, String> lots(List<L> lots, Function<L, UUID> id, Function<L, String> lotNumber) {
        Map<UUID, String> options = new LinkedHashMap<>();
        lots.stream()
                .sorted(Comparator.comparing(lotNumber, String.CASE_INSENSITIVE_ORDER))
                .forEach(lot -> options.put(id.apply(lot), lotNumber.apply(lot)));
        return options;
    }
}
