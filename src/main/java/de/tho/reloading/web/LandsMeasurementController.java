package de.tho.reloading.web;

import de.tho.reloading.entity.AppUser;
import de.tho.reloading.entity.Bullet;
import de.tho.reloading.entity.CasingLot;
import de.tho.reloading.entity.LandsMeasurement;
import de.tho.reloading.entity.Rifle;
import de.tho.reloading.repository.BulletRepository;
import de.tho.reloading.repository.CaliberCatalog;
import de.tho.reloading.repository.CasingLotRepository;
import de.tho.reloading.repository.LandsMeasurementRepository;
import de.tho.reloading.repository.RifleRepository;
import de.tho.reloading.service.TrashService;
import de.tho.reloading.user.CurrentUser;
import de.tho.reloading.utility.DateFormats;
import de.tho.reloading.utility.LengthUnit;
import de.tho.reloading.utility.Measures;
import jakarta.validation.Valid;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * User data: where the ogive of a bullet touches the lands of a rifle, measured on a dummy cartridge. It is the
 * reference for the seating depth of loads of the rifle and the bullet: they keep at least the minimum jump behind
 * it, see {@link LandsCheck}. The form takes millimeters; the database stores SI units.
 */
@Controller
@RequestMapping("/lands-measurements")
public class LandsMeasurementController {

    private static final String PATH = "/lands-measurements";
    // in the format of the user, see DateFormats
    private static final DateFormats.Formatter DATE = DateFormats.DATE;

    /**
     * A row of the list.
     *
     * @param limit the longest CBTO that keeps the minimum jump
     * @param best  the CBTO 1 to 2 mm behind the lands
     */
    public record Row(UUID id, LocalDate measuredOn, String rifle, String bullet, String cases, String baseToOgive,
                      String limit, String best) {
    }

    /** An earlier or later measurement of the same rifle and bullet, to see the throat wear. */
    public record Other(UUID id, String measuredOn, String baseToOgive, String difference) {
    }

    private final LandsMeasurementRepository repository;
    private final RifleRepository rifles;
    private final BulletRepository bullets;
    private final CasingLotRepository casingLots;
    private final CaliberCatalog caliberCatalog;
    private final CasingProducts casingProducts;
    private final ProductOptions productOptions;
    private final MasterDataLookup lookup;
    private final UserDataLookup userData;
    private final CurrentUser currentUser;
    private final Access access;
    private final TrashService trash;

    public LandsMeasurementController(LandsMeasurementRepository repository, RifleRepository rifles,
                                      BulletRepository bullets, CasingLotRepository casingLots,
                                      CaliberCatalog caliberCatalog, CasingProducts casingProducts,
                                      ProductOptions productOptions, MasterDataLookup lookup,
                                      UserDataLookup userData, CurrentUser currentUser, Access access,
                                      TrashService trash) {
        this.repository = repository;
        this.rifles = rifles;
        this.bullets = bullets;
        this.casingLots = casingLots;
        this.caliberCatalog = caliberCatalog;
        this.casingProducts = casingProducts;
        this.productOptions = productOptions;
        this.lookup = lookup;
        this.userData = userData;
        this.currentUser = currentUser;
        this.access = access;
        this.trash = trash;
    }

    @GetMapping
    public String list(@RequestParam(required = false) String scope,
                       @RequestParam(required = false) Integer page,
                       @RequestParam(required = false) Integer size,
                       ListQuery query,
                       Model model) {
        AppUser user = currentUser.get();
        boolean all = Access.ALL.equals(scope);
        List<LandsMeasurement> measurements = all ? repository.findAll() : repository.findByOwner(user.getId());
        access.describe(model, all, measurements, LandsMeasurement::getId, LandsMeasurement::getOwner);
        Map<UUID, String> rifleNames = new java.util.HashMap<>();
        measurements.stream().map(LandsMeasurement::getOwner).distinct()
                .forEach(owner -> rifleNames.putAll(userData.rifles(access.scope(owner))));
        Map<UUID, String> manufacturers = lookup.manufacturerNames();
        List<Row> rows = measurements.stream()
                .map(measurement -> new Row(measurement.getId(), measurement.getMeasuredOn(),
                        rifleNames.getOrDefault(measurement.getRifle(), ""),
                        bullets.findById(measurement.getBullet()).map(bullet -> bulletName(bullet, manufacturers, user))
                                .orElse(""),
                        casingLots.findById(measurement.getCasingLot()).map(casingProducts::describe).orElse(""),
                        Measures.length(measurement.getBaseToOgive()),
                        LandsCheck.mm(measurement.getBaseToOgive().subtract(measurement.getMinJump())),
                        LandsCheck.mm(measurement.getBaseToOgive().subtract(LandsCheck.BEST_TO)) + " – "
                                + LandsCheck.mm(measurement.getBaseToOgive().subtract(LandsCheck.BEST_FROM))))
                // the latest first; the measurements of a rifle and bullet next to each other
                .sorted(Comparator.comparing(Row::rifle, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(Row::bullet, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(Row::measuredOn, Comparator.reverseOrder()))
                .toList();
        model.addAttribute("page", Listing.rows(rows.stream().<ListView.Row>map(LandsMeasurementController::listRow).toList(), query, page, size,
                PATH, Access.filters(all)));
        model.addAttribute("columns", ListView.columns(ListView.Column.of("Gemessen am"), ListView.Column.of("Waffe"),
                ListView.Column.of("Geschoss"), ListView.Column.end("CBTO Feldkontakt"),
                ListView.Column.end("CBTO höchstens"), ListView.Column.end("CBTO 1–2 mm dahinter")));
        return "lands-measurements/list";
    }

    private static ListView.Row listRow(Row row) {
        return ListView.Row.of(row.id(), List.of(ListView.Action.open(PATH + "/" + row.id() + "/edit",
                        "Messung vom " + DATE.format(row.measuredOn()))),
                List.of(ListView.Cell.of(DATE.format(row.measuredOn())).keepTogether(),
                        ListView.Cell.of(row.rifle()),
                        ListView.Cell.of(row.bullet()).sub(row.cases()).breakable(),
                        ListView.Cell.of(row.baseToOgive()).number(),
                        ListView.Cell.of(row.limit()).number(),
                        ListView.Cell.of(row.best()).number()));
    }

    /** A new measurement, for a rifle and a bullet if given (e.g. from the page of the rifle). */
    @GetMapping("/new")
    public String create(@RequestParam(required = false) UUID rifle, @RequestParam(required = false) UUID bullet,
                         Model model) {
        AppUser user = currentUser.get();
        LandsMeasurementForm form = new LandsMeasurementForm();
        form.setRifle(rifle == null ? null : rifles.findByIdAndOwner(rifle, user.getId()).map(Rifle::getId).orElse(null));
        form.setBullet(bullet);
        form.setMeasuredOn(LocalDate.now());
        return form(form, null, user, model);
    }

    @GetMapping("/{id}/edit")
    public String edit(@PathVariable UUID id, Model model) {
        AppUser user = access.viewing(ownerOf(id), model);
        LandsMeasurement measurement = find(id, user);
        LandsMeasurementForm form = new LandsMeasurementForm();
        form.setRifle(measurement.getRifle());
        form.setBullet(measurement.getBullet());
        form.setCasingLot(measurement.getCasingLot());
        form.setTimesFired(measurement.getTimesFired());
        form.setMeasuredOn(measurement.getMeasuredOn());
        form.setBaseToOgive(LengthUnit.MILLIMETER.fromSi(measurement.getBaseToOgive()));
        form.setOverallLength(LengthUnit.MILLIMETER.fromSi(measurement.getOverallLength()));
        form.setCaseLength(LengthUnit.MILLIMETER.fromSi(measurement.getCaseLength()));
        form.setBaseToShoulder(LengthUnit.MILLIMETER.fromSi(measurement.getBaseToShoulder()));
        form.setBulletLength(LengthUnit.MILLIMETER.fromSi(measurement.getBulletLength()));
        form.setMinJump(LengthUnit.MILLIMETER.fromSi(measurement.getMinJump()));
        form.setNotes(measurement.getNotes());
        return form(form, measurement, user, model);
    }

    @PostMapping
    public String saveNew(@Valid @ModelAttribute("form") LandsMeasurementForm form, BindingResult result, Model model,
                          RedirectAttributes redirect) {
        return save(new LandsMeasurement(), null, currentUser.get(), form, result, model, redirect);
    }

    @PostMapping("/{id}")
    public String saveExisting(@PathVariable UUID id, @Valid @ModelAttribute("form") LandsMeasurementForm form,
                               BindingResult result, Model model, RedirectAttributes redirect) {
        AppUser user = access.changing(ownerOf(id), model);
        LandsMeasurement measurement = find(id, user);
        return save(measurement, measurement, user, form, result, model, redirect);
    }

    @PostMapping("/{id}/delete")
    public String delete(@PathVariable UUID id, RedirectAttributes redirect) {
        LandsMeasurement measurement = find(id, access.changing(ownerOf(id)));
        try {
            trash.discard(new TrashService.Ref(TrashService.Kind.LANDS_MEASUREMENT, measurement.getId()),
                    measurement.getOwner());
            redirect.addFlashAttribute("success", "Die Messung liegt jetzt im Papierkorb.");
        } catch (DataIntegrityViolationException e) {
            redirect.addFlashAttribute("error", "Die Messung kann nicht gelöscht werden.");
        }
        return "redirect:" + PATH;
    }

    /**
     * The rifle and the case lot must belong to the owner; bullet and case must fit the caliber of the rifle.
     *
     * @param stored null for a new measurement
     * @param user   who creates it, or whom it belongs to
     */
    private String save(LandsMeasurement measurement, LandsMeasurement stored, AppUser user, LandsMeasurementForm form,
                        BindingResult result, Model model, RedirectAttributes redirect) {
        UUID owner = user.getId();
        Rifle rifle = form.getRifle() == null ? null : rifles.findByIdAndOwner(form.getRifle(), owner).orElse(null);
        if (form.getRifle() != null && rifle == null) {
            result.rejectValue("rifle", "unknown", "Bitte eine Waffe aus der Liste wählen.");
        }
        Bullet bullet = form.getBullet() == null ? null : bullets.findById(form.getBullet()).orElse(null);
        if (form.getBullet() != null && bullet == null) {
            result.rejectValue("bullet", "unknown", "Bitte ein Geschoss aus der Liste wählen.");
        } else if (bullet != null && rifle != null
                && !LoadController.fits(bullet, caliberCatalog.bulletDiameters().get(rifle.getCaliber()))) {
            result.rejectValue("bullet", "wrongDiameter", "Dieses Geschoss passt nicht zum Kaliber der Waffe.");
        }
        CasingLot lot = form.getCasingLot() == null ? null
                : casingLots.findByIdAndOwner(form.getCasingLot(), owner).orElse(null);
        if (form.getCasingLot() != null && lot == null) {
            result.rejectValue("casingLot", "unknown", "Bitte ein Hülsen-Los aus der Liste wählen.");
        } else if (lot != null && rifle != null && !rifle.getCaliber().equals(casingProducts.caliberOf(lot))) {
            result.rejectValue("casingLot", "wrongCaliber", "Diese Hülsen haben nicht das Kaliber der Waffe.");
        }
        if (form.getMeasuredOn() != null && form.getMeasuredOn().isAfter(LocalDate.now())) {
            result.rejectValue("measuredOn", "future", "Das Datum liegt in der Zukunft.");
        }
        if (form.getOverallLength() != null && form.getBaseToOgive() != null
                && form.getOverallLength().compareTo(form.getBaseToOgive()) <= 0) {
            result.rejectValue("overallLength", "tooShort", "Die Patronenlänge ist länger als die CBTO.");
        }
        if (result.hasErrors()) {
            return form(form, stored, user, model);
        }
        // never from the request: who creates it, or whom it belongs to already
        measurement.setOwner(owner);
        measurement.setRifle(form.getRifle());
        measurement.setBullet(form.getBullet());
        measurement.setCasingLot(form.getCasingLot());
        measurement.setTimesFired(form.getTimesFired());
        measurement.setMeasuredOn(form.getMeasuredOn());
        measurement.setBaseToOgive(LengthUnit.MILLIMETER.toSi(form.getBaseToOgive()));
        measurement.setOverallLength(LengthUnit.MILLIMETER.toSi(form.getOverallLength()));
        measurement.setCaseLength(LengthUnit.MILLIMETER.toSi(form.getCaseLength()));
        measurement.setBaseToShoulder(LengthUnit.MILLIMETER.toSi(form.getBaseToShoulder()));
        measurement.setBulletLength(LengthUnit.MILLIMETER.toSi(form.getBulletLength()));
        measurement.setMinJump(LengthUnit.MILLIMETER.toSi(form.getMinJump()));
        measurement.setNotes(form.getNotes() == null || form.getNotes().isBlank() ? null : form.getNotes().strip());
        repository.save(measurement);
        redirect.addFlashAttribute("success", "Die Messung vom " + DATE.format(measurement.getMeasuredOn())
                + " wurde gespeichert.");
        return "redirect:" + PATH + "/" + measurement.getId() + "/edit";
    }

    /** @param stored null for a new measurement */
    private String form(LandsMeasurementForm form, LandsMeasurement stored, AppUser user, Model model) {
        UUID id = stored == null ? null : stored.getId();
        model.addAttribute("form", form);
        model.addAttribute("rifles", userData.rifles(user));
        // only the chosen bullet; the others are searched (search-select.js)
        model.addAttribute("bulletChoice", form.getBullet() == null ? List.of()
                : productOptions.chosen(ProductOptions.Kind.BULLETS, form.getBullet(), null, user));
        model.addAttribute("lotGroups", lotGroups(user, form.getCasingLot()));
        model.addAttribute("action", id == null ? PATH : PATH + "/" + id);
        model.addAttribute("deleteAction", id == null ? null : PATH + "/" + id + "/delete");
        if (stored != null) {
            reference(stored, model);
        }
        return "lands-measurements/form";
    }

    /**
     * What the measurement means for loads (reference: label to value) and the other measurements of the same rifle
     * and bullet (others).
     */
    private void reference(LandsMeasurement measurement, Model model) {
        BigDecimal lands = measurement.getBaseToOgive();
        Map<String, String> reference = new LinkedHashMap<>();
        reference.put("CBTO am Feldkontakt", Measures.length(lands));
        reference.put("CBTO höchstens (" + LandsCheck.mm(measurement.getMinJump()) + " Abstand)",
                Measures.length(lands.subtract(measurement.getMinJump())));
        reference.put("CBTO für 1–2 mm Abstand", LandsCheck.mm(lands.subtract(LandsCheck.BEST_TO)) + " – "
                + LandsCheck.mm(lands.subtract(LandsCheck.BEST_FROM)));
        if (measurement.getOverallLength() != null) {
            BigDecimal coal = measurement.getOverallLength();
            reference.put("Patronenlänge am Feldkontakt", Measures.length(coal));
            reference.put("Patronenlänge höchstens", Measures.length(coal.subtract(measurement.getMinJump())));
        }
        model.addAttribute("reference", reference);
        List<Other> others = repository.findByOwnerAndRifleAndBulletOrderByMeasuredOnDescIdDesc(
                        measurement.getOwner(), measurement.getRifle(), measurement.getBullet()).stream()
                .filter(other -> !other.getId().equals(measurement.getId()))
                .map(other -> new Other(other.getId(), DATE.format(other.getMeasuredOn()),
                        Measures.length(other.getBaseToOgive()),
                        signed(lands.subtract(other.getBaseToOgive()))))
                .toList();
        model.addAttribute("others", others);
    }

    /** "+0.12 mm", "−0.05 mm" */
    private static String signed(BigDecimal si) {
        return (si.signum() < 0 ? "−" : "+") + LandsCheck.mm(si.abs());
    }

    /** The casing lots of the user, by what the cases are; used up ones only if chosen. */
    private Map<String, List<ProductOption>> lotGroups(AppUser user, UUID chosen) {
        return casingLots.findByOwner(user.getId()).stream()
                .filter(lot -> !lot.isUsedUp() || lot.getId().equals(chosen))
                .map(lot -> new ProductOption(lot.getId(), casingProducts.describe(lot), lot.describe()))
                .sorted(Comparator.comparing(ProductOption::group, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(ProductOption::label, String.CASE_INSENSITIVE_ORDER))
                .collect(Collectors.groupingBy(ProductOption::group, LinkedHashMap::new, Collectors.toList()));
    }

    private static String bulletName(Bullet bullet, Map<UUID, String> manufacturers, AppUser user) {
        return manufacturers.get(bullet.getManufacturer()) + " " + bullet.getName() + " "
                + user.getWeightUnit().formatBullet(bullet.getWeight());
    }

    private LandsMeasurement find(UUID id, AppUser user) {
        return repository.findByIdAndOwner(id, user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    /** Whose entry this is; 404 if there is none with this id. */
    private UUID ownerOf(UUID id) {
        return repository.findById(id).map(LandsMeasurement::getOwner)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
}
