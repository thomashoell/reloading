package de.tho.reloading.web;

import de.tho.reloading.entity.AppUser;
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
import org.springframework.stereotype.Component;
import org.springframework.ui.Model;
import org.springframework.validation.Errors;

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

    /** The products of a recipe as a form sends them; the caliber is not stored but decides what fits. */
    public interface Products {

        UUID getCaliber();

        UUID getCasing();

        UUID getBullet();

        UUID getPowder();

        UUID getPrimer();

        UUID getRifle();
    }

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");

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
    private final ProductOptions options;
    private final UserDataLookup userData;
    private final DieRepository dieRepository;
    private final SeatingStemRepository stemRepository;

    public RecipeChecks(MasterDataLookup lookup, CaliberCatalog caliberCatalog, CasingRepository casingRepository,
                        BulletRepository bulletRepository, PowderRepository powderRepository,
                        PrimerRepository primerRepository, RifleRepository rifleRepository,
                        ProcessedCaseRepository processedCaseRepository, CasingLotRepository casingLotRepository,
                        BulletLotRepository bulletLotRepository, PowderLotRepository powderLotRepository,
                        PrimerLotRepository primerLotRepository, ProductOptions options, UserDataLookup userData,
                        DieRepository dieRepository, SeatingStemRepository stemRepository) {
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
        this.options = options;
        this.userData = userData;
    }

    /**
     * The products must exist, the rifle must belong to the user. Casing and bullet must fit the caliber that
     * was chosen first; the form only offers those, see static/js/load-caliber.js.
     */
    public void products(Products form, AppUser user, Errors result) {
        UUID caliber = form.getCaliber();
        if (caliber != null && !lookup.caliberNames().containsKey(caliber)) {
            result.rejectValue("caliber", "unknown", "Bitte ein Kaliber aus der Liste wählen.");
            caliber = null;
        }
        if (form.getCasing() != null) {
            Casing casing = casingRepository.findById(form.getCasing()).orElse(null);
            if (casing == null) {
                result.rejectValue("casing", "unknown", "Bitte eine Hülse aus der Liste wählen.");
            } else if (caliber != null && !casing.getCaliber().equals(caliber)) {
                result.rejectValue("casing", "wrongCaliber", "Diese Hülse hat nicht das gewählte Kaliber.");
            }
        }
        if (form.getBullet() != null) {
            Bullet bullet = bulletRepository.findById(form.getBullet()).orElse(null);
            if (bullet == null) {
                result.rejectValue("bullet", "unknown", "Bitte ein Geschoss aus der Liste wählen.");
            } else if (caliber != null && !LoadController.fits(bullet, caliberCatalog.bulletDiameters().get(caliber))) {
                result.rejectValue("bullet", "wrongDiameter", "Dieses Geschoss passt nicht zum gewählten Kaliber.");
            }
        }
        if (form.getPowder() != null && powderRepository.findById(form.getPowder()).isEmpty()) {
            result.rejectValue("powder", "unknown", "Bitte ein Pulver aus der Liste wählen.");
        }
        if (form.getPrimer() != null && primerRepository.findById(form.getPrimer()).isEmpty()) {
            result.rejectValue("primer", "unknown", "Bitte ein Zündhütchen aus der Liste wählen.");
        }
        if (form.getRifle() != null && rifleRepository.findByIdAndOwner(form.getRifle(), user.getId()).isEmpty()) {
            result.rejectValue("rifle", "unknown", "Bitte eine Waffe aus der Liste wählen.");
        }
    }

    /**
     * Model attributes caliberChoice, casingChoice, bulletChoice, powderChoice, primerChoice and rifles. The
     * select boxes only hold what is chosen; the rest is searched (SearchController, search-select.js). The caliber
     * comes first: casings and bullets are searched among those that fit it (load-caliber.js).
     */
    public void describeProducts(Products form, AppUser user, Model model) {
        UUID caliber = form.getCaliber();
        model.addAttribute("caliberChoice", options.chosen(ProductOptions.Kind.CALIBERS, caliber, null, user));
        model.addAttribute("casingChoice", options.chosen(ProductOptions.Kind.CASINGS, form.getCasing(), caliber, user));
        model.addAttribute("bulletChoice", options.chosen(ProductOptions.Kind.BULLETS, form.getBullet(), null, user));
        model.addAttribute("powderChoice", options.chosen(ProductOptions.Kind.POWDERS, form.getPowder(), null, user));
        model.addAttribute("primerChoice", options.chosen(ProductOptions.Kind.PRIMERS, form.getPrimer(), null, user));
        model.addAttribute("rifles", userData.rifles(user));
    }

    /** The caliber of a casing, for a form that shows a stored recipe; null if there is no such casing. */
    public UUID caliberOf(UUID casing) {
        return casingRepository.findById(casing).map(Casing::getCaliber).orElse(null);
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
            } else if (!recipe.getCasing().equals(casingOf(cases, owner))) {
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
        UUID caliber = caliberOf(recipe.getCasing());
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
        UUID caliber = caliberOf(recipe.getCasing());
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
        Map<UUID, String> caseBatches = new LinkedHashMap<>();
        processedCaseRepository.findByOwner(owner).stream()
                .filter(cases -> recipe.getCasing().equals(casingLots.get(cases.getCasingLot()).getCasing()))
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

    private UUID casingOf(ProcessedCase cases, UUID owner) {
        return casingLotRepository.findByIdAndOwner(cases.getCasingLot(), owner).map(CasingLot::getCasing).orElse(null);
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
