package de.tho.reloading.web;

import de.tho.reloading.entity.AppUser;
import de.tho.reloading.entity.Bullet;
import de.tho.reloading.entity.Casing;
import de.tho.reloading.entity.Load;
import de.tho.reloading.entity.Powder;
import de.tho.reloading.entity.Primer;
import de.tho.reloading.entity.Rifle;
import de.tho.reloading.repository.BulletRepository;
import de.tho.reloading.repository.CaliberCatalog;
import de.tho.reloading.repository.CartridgeBatchRepository;
import de.tho.reloading.repository.CasingRepository;
import de.tho.reloading.repository.LoadRepository;
import de.tho.reloading.repository.PowderRepository;
import de.tho.reloading.repository.PrimerRepository;
import de.tho.reloading.repository.RifleRepository;
import de.tho.reloading.repository.StatisticsRepository;
import de.tho.reloading.repository.VelocitySeriesRepository;
import de.tho.reloading.user.CurrentUser;
import de.tho.reloading.utility.LengthUnit;
import de.tho.reloading.utility.WeightUnit;
import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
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
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * User data: a load is a recipe, i.e. casing, bullet, powder with its charge, primer and the lengths of the
 * cartridge, optionally worked up for one rifle. It names products of the master data, not lots.
 * A user only sees and changes their own loads.
 * <p>
 * The cartridges loaded with a recipe are cartridge batches, its velocities are velocity series. Once a load has
 * either of them it can't be changed any more: the batches and series would then tell of another recipe than the
 * one they were made with. A changed recipe is a new load; "copy" starts one.
 * <p>
 * A saved load shows the gyroscopic stability of its bullet in its rifle, see {@link StabilityGauge}. Like all
 * derived values it is calculated when the page is shown and not stored.
 * <p>
 * The database stores SI units. The form sends lengths in millimeters (see static/js/length-field.js) and the
 * powder charge in the weight unit of the user.
 */
@Slf4j
@Controller
@RequestMapping("/loads")
public class LoadController {

    private static final String PATH = "/loads";

    /**
     * How far the diameter of a bullet may be from the bullet diameter of a caliber to fit it, in meters. The
     * calibers carry the diameter of their standard (7.82 mm for .308 Winchester), bullets the one they are sold
     * by (.308 in = 7.8232 mm); neighbouring diameters like .308 and .311 are further apart than this.
     */
    static final BigDecimal DIAMETER_TOLERANCE = new BigDecimal("0.00005");

    private final LoadRepository repository;
    private final CartridgeBatchRepository batchRepository;
    private final VelocitySeriesRepository seriesRepository;
    private final RifleRepository rifleRepository;
    private final CasingRepository casingRepository;
    private final BulletRepository bulletRepository;
    private final PowderRepository powderRepository;
    private final PrimerRepository primerRepository;
    private final CaliberCatalog caliberCatalog;
    private final StatisticsRepository statistics;
    private final MasterDataLookup lookup;
    private final UserDataLookup userData;
    private final CurrentUser currentUser;
    private final Access access;

    public LoadController(LoadRepository repository, CartridgeBatchRepository batchRepository,
                          VelocitySeriesRepository seriesRepository, RifleRepository rifleRepository,
                          CasingRepository casingRepository, BulletRepository bulletRepository,
                          PowderRepository powderRepository, PrimerRepository primerRepository,
                          CaliberCatalog caliberCatalog, StatisticsRepository statistics, MasterDataLookup lookup,
                          UserDataLookup userData, CurrentUser currentUser, Access access) {
        this.repository = repository;
        this.batchRepository = batchRepository;
        this.seriesRepository = seriesRepository;
        this.rifleRepository = rifleRepository;
        this.casingRepository = casingRepository;
        this.bulletRepository = bulletRepository;
        this.powderRepository = powderRepository;
        this.primerRepository = primerRepository;
        this.caliberCatalog = caliberCatalog;
        this.statistics = statistics;
        this.lookup = lookup;
        this.userData = userData;
        this.currentUser = currentUser;
        this.access = access;
    }

    @GetMapping
    public String list(@RequestParam(required = false) String scope,
                       @RequestParam(required = false) Integer page,
                       @RequestParam(required = false) Integer size,
                       Model model) {
        AppUser user = currentUser.get();
        WeightUnit unit = user.getWeightUnit();
        Map<UUID, String> manufacturers = lookup.manufacturerNames();
        Map<UUID, String> calibers = lookup.caliberNames();
        Map<UUID, Casing> casings = byId(casingRepository.findAll(), Casing::getId);
        Map<UUID, Bullet> bullets = byId(bulletRepository.findAll(), Bullet::getId);
        Map<UUID, Powder> powders = byId(powderRepository.findAll(), Powder::getId);
        Map<UUID, Primer> primers = byId(primerRepository.findAll(), Primer::getId);
        boolean all = Access.ALL.equals(scope);
        List<Load> loads = all ? repository.findAll() : repository.findByOwner(user.getId());
        access.describe(model, all, loads, Load::getId, Load::getOwner);
        // the rifles of everybody whose loads are shown
        Map<UUID, String> rifles = new java.util.HashMap<>();
        loads.stream().map(Load::getOwner).distinct()
                .forEach(owner -> rifles.putAll(userData.rifles(access.scope(owner))));

        List<LoadRow> rows = loads.stream()
                // loads that only differ in the charge end up next to each other, lightest first
                .sorted(Comparator.comparing(Load::getPowderCharge))
                .map(load -> {
                    Casing casing = casings.get(load.getCasing());
                    Bullet bullet = bullets.get(load.getBullet());
                    Powder powder = powders.get(load.getPowder());
                    Primer primer = primers.get(load.getPrimer());
                    return new LoadRow(
                            load.getId(),
                            manufacturers.get(bullet.getManufacturer()) + " " + bullet.getName() + ", "
                                    + unit.formatBullet(bullet.getWeight()),
                            manufacturers.get(powder.getManufacturer()) + " " + powder.getName(),
                            unit.format(load.getPowderCharge()) + " " + unit.getSymbol(),
                            manufacturers.get(primer.getManufacturer()) + " " + primer.getName(),
                            calibers.get(casing.getCaliber()),
                            // the caliber has a column of its own
                            casing.describe(manufacturers.get(casing.getManufacturer()), null),
                            LengthUnit.formatMillimetersAndInches(load.getOverallLength(), 3),
                            load.getRifle() == null ? "" : rifles.get(load.getRifle()));
                })
                .sorted(Comparator.comparing(LoadRow::caliber, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(LoadRow::casing, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(LoadRow::bullet, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(LoadRow::powder, String.CASE_INSENSITIVE_ORDER))
                .toList();
        model.addAttribute("page", PageView.of(rows, page, size, PATH, Access.filters(all)));
        return "loads/list";
    }

    /** @param copy optional: a load to start from, for a recipe that differs in a detail */
    @GetMapping("/new")
    public String create(@RequestParam(required = false) UUID copy, Model model) {
        AppUser user = currentUser.get();
        LoadForm form = copy == null
                ? new LoadForm()
                // an id of another user is ignored
                : repository.findByIdAndOwner(copy, user.getId()).map(load -> toForm(load, user)).orElseGet(LoadForm::new);
        return form(form, null, user, model);
    }

    @GetMapping("/{id}/edit")
    public String edit(@PathVariable UUID id, Model model) {
        AppUser user = access.viewing(ownerOf(id), model);
        return form(toForm(find(id, user), user), id, user, model);
    }

    @PostMapping
    public String saveNew(@Valid @ModelAttribute("form") LoadForm form, BindingResult result, Model model,
                          RedirectAttributes redirect) {
        return save(new Load(), null, currentUser.get(), form, result, model, redirect);
    }

    @PostMapping("/{id}")
    public String saveExisting(@PathVariable UUID id, @Valid @ModelAttribute("form") LoadForm form,
                               BindingResult result, Model model, RedirectAttributes redirect) {
        AppUser user = access.changing(ownerOf(id), model);
        Load load = find(id, user);
        if (inUse(load)) {
            result.reject("inUse", "Diese Ladung ist schon geladen oder gemessen und bleibt, wie sie ist.");
        }
        return save(load, id, user, form, result, model, redirect);
    }

    @PostMapping("/{id}/delete")
    public String delete(@PathVariable UUID id, RedirectAttributes redirect) {
        Load load = find(id, access.changing(ownerOf(id)));
        try {
            repository.delete(load);
            redirect.addFlashAttribute("success", "Die Ladung wurde gelöscht.");
        } catch (DataIntegrityViolationException e) {
            redirect.addFlashAttribute("error",
                    "Die Ladung hat Patronenchargen oder Messreihen und kann nicht gelöscht werden.");
        }
        return "redirect:" + PATH;
    }

    private String save(Load load, UUID id, AppUser user, LoadForm form, BindingResult result, Model model,
                        RedirectAttributes redirect) {
        validate(form, user, result);
        if (!result.hasErrors()) {
            // the owner comes from the login, never from the request
            load.setOwner(user.getId());
            load.setCasing(form.getCasing());
            load.setBullet(form.getBullet());
            load.setPowder(form.getPowder());
            load.setPrimer(form.getPrimer());
            load.setPowderCharge(user.getWeightUnit().toSi(form.getPowderCharge()));
            load.setOverallLength(LengthUnit.MILLIMETER.toSi(form.getOverallLength()));
            load.setBaseToOgive(LengthUnit.MILLIMETER.toSi(form.getBaseToOgive()));
            load.setRifle(form.getRifle());
            try {
                repository.save(load);
                redirect.addFlashAttribute("success", "Die Ladung wurde gespeichert.");
                return "redirect:" + PATH;
            } catch (DuplicateKeyException e) {
                result.reject("duplicate", "Genau diese Ladung hast du bereits angelegt.");
            } catch (DataIntegrityViolationException e) {
                // the checks above mirror the constraints of the table; this is the safety net
                log.warn("Load of user {} was rejected by the database: {}", user.getId(), e.getMessage());
                result.reject("invalid", "Die Ladung konnte nicht gespeichert werden. Bitte die Angaben prüfen.");
            }
        }
        return form(form, id, user, model);
    }

    /**
     * The products must exist, the rifle must belong to the user. Casing and bullet must fit the caliber that
     * was chosen first; the form only offers those, see static/js/load-caliber.js.
     */
    private void validate(LoadForm form, AppUser user, BindingResult result) {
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
            } else if (caliber != null && !fits(bullet, caliberCatalog.bulletDiameters().get(caliber))) {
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

    /** A caliber without a bullet diameter takes any bullet. */
    static boolean fits(Bullet bullet, BigDecimal caliberDiameter) {
        return caliberDiameter == null
                || bullet.getDiameter().subtract(caliberDiameter).abs().compareTo(DIAMETER_TOLERANCE) <= 0;
    }

    private LoadForm toForm(Load load, AppUser user) {
        LoadForm form = new LoadForm();
        form.setCaliber(casingRepository.findById(load.getCasing()).map(Casing::getCaliber).orElse(null));
        form.setCasing(load.getCasing());
        form.setBullet(load.getBullet());
        form.setPowder(load.getPowder());
        form.setPrimer(load.getPrimer());
        form.setPowderCharge(user.getWeightUnit().fromSi(load.getPowderCharge()));
        form.setOverallLength(LengthUnit.MILLIMETER.fromSi(load.getOverallLength()));
        form.setBaseToOgive(LengthUnit.MILLIMETER.fromSi(load.getBaseToOgive()));
        form.setRifle(load.getRifle());
        return form;
    }

    /** @param id null for a new load */
    private String form(LoadForm form, UUID id, AppUser user, Model model) {
        WeightUnit unit = user.getWeightUnit();
        Map<UUID, String> manufacturers = lookup.manufacturerNames();
        Map<UUID, String> calibers = lookup.caliberNames();

        model.addAttribute("form", form);
        // the caliber comes first; what the casing and bullet options carry lets the page offer only what fits it
        Map<UUID, String> caliberOptions = new LinkedHashMap<>();
        calibers.entrySet().stream()
                .sorted(Map.Entry.comparingByValue(String.CASE_INSENSITIVE_ORDER))
                .forEach(entry -> caliberOptions.put(entry.getKey(), entry.getValue()));
        model.addAttribute("calibers", caliberOptions);
        model.addAttribute("caliberDiameters", plain(caliberCatalog.bulletDiameters()));
        model.addAttribute("casingCalibers", casingRepository.findAll().stream()
                .collect(Collectors.toMap(Casing::getId, Casing::getCaliber)));
        model.addAttribute("bulletDiameters", plain(bulletRepository.findAll().stream()
                .collect(Collectors.toMap(Bullet::getId, Bullet::getDiameter))));
        model.addAttribute("diameterTolerance", DIAMETER_TOLERANCE.toPlainString());
        // the caliber is chosen above, so a casing is only its manufacturer and model: "Lapua Match", "RWS"
        Map<UUID, String> casingOptions = new LinkedHashMap<>();
        casingRepository.findAll().stream()
                .map(casing -> Map.entry(casing.getId(), casing.describe(manufacturers.get(casing.getManufacturer()), null)))
                .sorted(Map.Entry.comparingByValue(String.CASE_INSENSITIVE_ORDER))
                .forEach(entry -> casingOptions.put(entry.getKey(), entry.getValue()));
        model.addAttribute("casings", casingOptions);
        model.addAttribute("bulletGroups", groups(bulletRepository.findAll().stream()
                .map(bullet -> new ProductOption(bullet.getId(), manufacturers.get(bullet.getManufacturer()),
                        bullet.getName() + ", " + LengthUnit.formatDiameter(bullet.getDiameter()) + ", "
                                + unit.formatBullet(bullet.getWeight())))));
        model.addAttribute("powderGroups", groups(powderRepository.findAll().stream()
                .map(powder -> new ProductOption(powder.getId(), manufacturers.get(powder.getManufacturer()),
                        powder.getName()))));
        model.addAttribute("primerGroups", groups(primerRepository.findAll().stream()
                .map(primer -> new ProductOption(primer.getId(), manufacturers.get(primer.getManufacturer()),
                        primer.getName() + " (" + primer.getSize().getLabel() + ")"))));
        model.addAttribute("rifles", userData.rifles(user));
        model.addAttribute("weightSymbol", unit.getSymbol());
        // a load that is loaded or measured can't be changed
        model.addAttribute("locked", id != null && inUse(find(id, user)));
        // of the saved load, not of what the form holds after a rejected change
        model.addAttribute("stability", id == null ? null : stability(find(id, user), user));
        model.addAttribute("id", id);
        model.addAttribute("action", id == null ? PATH : PATH + "/" + id);
        model.addAttribute("deleteAction", id == null ? null : PATH + "/" + id + "/delete");
        return "loads/form";
    }

    /**
     * How well the rifle of the load stabilizes its bullet, at the velocity measured so far. Weight and length
     * of the bullet are the medians measured in the bullet lots the load was loaded from (see
     * {@link StatisticsRepository#bulletsOfLoad}); what was not measured comes from the master data.
     *
     * @param units whose units the text is in
     */
    private StabilityGauge stability(Load load, AppUser units) {
        Bullet bullet = bulletRepository.findById(load.getBullet()).orElseThrow();
        Rifle rifle = load.getRifle() == null ? null
                : rifleRepository.findByIdAndOwner(load.getRifle(), load.getOwner()).orElse(null);
        StatisticsRepository.BulletFigures measured =
                statistics.bulletsOfLoad(load.getOwner(), load.getId(), load.getBullet());
        BigDecimal weight = measured.weight() != null ? measured.weight() : bullet.getWeight();
        BigDecimal length = measured.length() != null ? measured.length() : bullet.getLength();

        WeightUnit weightUnit = units.getWeightUnit();
        LengthUnit lengthUnit = units.getLengthUnit();
        String text = "Geschoss: " + weightUnit.format(weight) + " " + weightUnit.getSymbol()
                + (measured.weight() != null ? " (Median aus " + measured.weights() + ")" : " (Stammdaten)");
        if (length != null) {
            text += ", " + lengthUnit.format(length) + " " + lengthUnit.getSymbol()
                    + (measured.length() != null ? " (Median aus " + measured.lengths() + ")" : " (Stammdaten)");
        }
        if (measured.lots() > 0) {
            boolean loaded = batchRepository.countByOwnerAndLoad(load.getOwner(), load.getId()) > 0;
            text += loaded
                    ? " – gemessen in " + (measured.lots() == 1 ? "dem Geschoss-Los" : measured.lots() + " Geschoss-Losen")
                            + " der Patronenchargen dieser Ladung"
                    : " – gemessen in allen Losen dieses Geschosses, solange es keine Patronencharge gibt";
        }
        StatisticsRepository.LoadFigures figures = statistics.ofLoad(load.getOwner(), load.getId());
        return StabilityGauge.of(weight, bullet.getDiameter(), length, text, rifle, figures.median(), figures.shots());
    }

    /** Meters as plain numbers for data attributes, e.g. "0.0067056". */
    private static Map<UUID, String> plain(Map<UUID, BigDecimal> values) {
        Map<UUID, String> texts = new java.util.HashMap<>();
        values.forEach((id, value) -> texts.put(id, value.stripTrailingZeros().toPlainString()));
        return texts;
    }

    private boolean inUse(Load load) {
        return batchRepository.countByOwnerAndLoad(load.getOwner(), load.getId()) > 0
                || seriesRepository.countByOwnerAndLoad(load.getOwner(), load.getId()) > 0;
    }

    /** Products for a select box: manufacturer to its products, both sorted by name. */
    private static Map<String, List<ProductOption>> groups(Stream<ProductOption> products) {
        return products
                .sorted(Comparator.comparing(ProductOption::group, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(ProductOption::label, String.CASE_INSENSITIVE_ORDER))
                .collect(Collectors.groupingBy(ProductOption::group, LinkedHashMap::new, Collectors.toList()));
    }

    private static <T> Map<UUID, T> byId(List<T> items, Function<T, UUID> id) {
        return items.stream().collect(Collectors.toMap(id, Function.identity()));
    }

    private Load find(UUID id, AppUser user) {
        return repository.findByIdAndOwner(id, user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    /** Whose entry this is; 404 if there is none with this id. */
    private UUID ownerOf(UUID id) {
        return repository.findById(id).map(Load::getOwner)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
}
