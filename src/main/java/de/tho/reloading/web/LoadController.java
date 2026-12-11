package de.tho.reloading.web;

import de.tho.reloading.service.TrashService;
import de.tho.reloading.entity.AppUser;
import de.tho.reloading.entity.Bullet;
import de.tho.reloading.entity.Load;
import de.tho.reloading.entity.Powder;
import de.tho.reloading.entity.Primer;
import de.tho.reloading.entity.Rifle;
import de.tho.reloading.repository.CommentThread;
import de.tho.reloading.repository.BulletRepository;
import de.tho.reloading.repository.CartridgeBatchRepository;
import de.tho.reloading.repository.LoadRepository;
import de.tho.reloading.repository.PowderRepository;
import de.tho.reloading.repository.PrimerRepository;
import de.tho.reloading.repository.RifleRepository;
import de.tho.reloading.repository.StatisticsRepository;
import de.tho.reloading.repository.VelocitySeriesRepository;
import de.tho.reloading.user.CurrentUser;
import de.tho.reloading.utility.LengthUnit;
import de.tho.reloading.utility.Measures;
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
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * User data: a load is a recipe, i.e. casing, bullet, powder with its charge, primer and the lengths of the
 * cartridge, optionally worked up for one rifle. It is made of the case batches and lots of the user, and only
 * those are chosen: the products come from them. The caliber may be chosen first to narrow down case batches and
 * bullet lots, or follows from the case batch. Loads from before only name products; they stay as they are.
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

    private final Connections connections;
    private final LoadRepository repository;
    private final CartridgeBatchRepository batchRepository;
    private final VelocitySeriesRepository seriesRepository;
    private final RifleRepository rifleRepository;
    private final CasingProducts casingProducts;
    private final BulletRepository bulletRepository;
    private final PowderRepository powderRepository;
    private final PrimerRepository primerRepository;
    private final StatisticsRepository statistics;
    private final MasterDataLookup lookup;
    private final UserDataLookup userData;
    private final CurrentUser currentUser;
    private final Access access;
    private final Comments comments;
    private final RecipeChecks checks;

    private final TrashService trash;

    private final LandsCheck landsCheck;

    private final de.tho.reloading.repository.TricklerRepository tricklerRepository;

    public LoadController(LoadRepository repository, CartridgeBatchRepository batchRepository,
                          VelocitySeriesRepository seriesRepository, RifleRepository rifleRepository,
                          CasingProducts casingProducts, BulletRepository bulletRepository,
                          PowderRepository powderRepository, PrimerRepository primerRepository,
                          StatisticsRepository statistics,
                          MasterDataLookup lookup,
                          UserDataLookup userData, CurrentUser currentUser, Access access,
                          Comments comments, RecipeChecks checks, Connections connections, TrashService trash, LandsCheck landsCheck, de.tho.reloading.repository.TricklerRepository tricklerRepository) {
        this.tricklerRepository = tricklerRepository;
        this.landsCheck = landsCheck;
        this.trash = trash;
        this.connections = connections;
        this.repository = repository;
        this.batchRepository = batchRepository;
        this.seriesRepository = seriesRepository;
        this.rifleRepository = rifleRepository;
        this.casingProducts = casingProducts;
        this.bulletRepository = bulletRepository;
        this.powderRepository = powderRepository;
        this.primerRepository = primerRepository;
        this.statistics = statistics;
        this.lookup = lookup;
        this.userData = userData;
        this.currentUser = currentUser;
        this.access = access;
        this.comments = comments;
        this.checks = checks;
    }

    @GetMapping
    public String list(@RequestParam(required = false) String scope,
                       @RequestParam(required = false) Integer page,
                       @RequestParam(required = false) Integer size,
                       ListQuery query,
                       Model model) {
        AppUser user = currentUser.get();
        WeightUnit unit = user.getWeightUnit();
        Map<UUID, String> manufacturers = lookup.manufacturerNames();
        Map<UUID, String> calibers = lookup.caliberNames();
        Map<UUID, Bullet> bullets = byId(bulletRepository.findAll(), Bullet::getId);
        Map<UUID, Powder> powders = byId(powderRepository.findAll(), Powder::getId);
        Map<UUID, Primer> primers = byId(primerRepository.findAll(), Primer::getId);
        boolean all = Access.ALL.equals(scope);
        // the steps of ladders are shown with their ladder
        List<Load> loads = all ? repository.findByLadderIsNull() : repository.findByOwnerAndLadderIsNull(user.getId());
        access.describe(model, all, loads, Load::getId, Load::getOwner);
        // the rifles of everybody whose loads are shown
        Map<UUID, String> rifles = new java.util.HashMap<>();
        loads.stream().map(Load::getOwner).distinct()
                .forEach(owner -> rifles.putAll(userData.rifles(access.scope(owner))));

        List<LoadRow> rows = loads.stream()
                // loads that only differ in the charge end up next to each other, lightest first
                .sorted(Comparator.comparing(Load::getPowderCharge))
                .map(load -> {
                    CasingProducts.Product casing = casingProducts.of(load);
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
                            casing == null ? "" : calibers.get(casing.caliber()),
                            // the caliber has a column of its own
                            casingProducts.describeWithoutCaliber(casing),
                            Measures.length(load.getOverallLength()),
                            load.getRifle() == null ? "" : rifles.get(load.getRifle()));
                })
                .sorted(Comparator.comparing(LoadRow::caliber, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(LoadRow::casing, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(LoadRow::bullet, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(LoadRow::powder, String.CASE_INSENSITIVE_ORDER))
                .toList();
        model.addAttribute("page", Listing.rows(rows.stream().<ListView.Row>map(LoadController::listRow).toList(), query, page, size,
                PATH, Access.filters(all)));
        model.addAttribute("columns", ListView.columns(ListView.Column.of("Kaliber"), ListView.Column.of("Geschoss"),
                ListView.Column.of("Pulver"), ListView.Column.end("Ladung"), ListView.Column.end("Patronenlänge"),
                ListView.Column.of("Waffe")));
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
        Load load = find(id, user);
        if (load.getLadder() != null) {
            // a step is shown and changed with its ladder
            return "redirect:/ladders/" + load.getLadder() + "/edit";
        }
        return form(toForm(load, user), id, user, model);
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
        Load load = own(find(id, user));
        if (inUse(load)) {
            result.reject("inUse", "Diese Ladung ist schon geladen oder gemessen und bleibt, wie sie ist.");
        }
        return save(load, id, user, form, result, model, redirect);
    }

    @PostMapping("/{id}/delete")
    public String delete(@PathVariable UUID id, RedirectAttributes redirect) {
        Load load = own(find(id, access.changing(ownerOf(id))));
        try {
            trash.discard(new TrashService.Ref(TrashService.Kind.LOAD, load.getId()), load.getOwner());
            redirect.addFlashAttribute("success", "Die Ladung liegt jetzt im Papierkorb.");
        } catch (DataIntegrityViolationException e) {
            redirect.addFlashAttribute("error",
                    "Die Ladung hat Patronenchargen oder Messreihen und kann nicht gelöscht werden.");
        }
        return "redirect:" + PATH;
    }

    private String save(Load load, UUID id, AppUser user, LoadForm form, BindingResult result, Model model,
                        RedirectAttributes redirect) {
        RecipeChecks.Products products = checks.recipe(form, id == null ? null : load, user, result);
        if (!result.hasErrors() && products != null) {
            // the owner comes from the login, never from the request
            load.setOwner(user.getId());
            load.setCasing(products.casing());
            load.setBullet(products.bullet());
            load.setPowder(products.powder());
            load.setPrimer(products.primer());
            load.setProcessedCase(form.getProcessedCase());
            load.setBulletLot(form.getBulletLot());
            load.setPowderLot(form.getPowderLot());
            load.setPrimerLot(form.getPrimerLot());
            load.setPowderCharge(user.getWeightUnit().toSi(form.getPowderCharge()));
            load.setOverallLength(LengthUnit.MILLIMETER.toSi(form.getOverallLength()));
            load.setBaseToOgive(LengthUnit.MILLIMETER.toSi(form.getBaseToOgive()));
            load.setRifle(form.getRifle());
            try {
                repository.save(load);
                redirect.addFlashAttribute("success", "Die Ladung wurde gespeichert.");
                // saved all the same: the user decides, the page tells
                LandsCheck.Result lands = landsCheck.check(load);
                if (lands != null && lands.tooClose()) {
                    redirect.addFlashAttribute("warning", lands.message());
                }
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

    /** A caliber without a bullet diameter takes any bullet. */
    static boolean fits(Bullet bullet, BigDecimal caliberDiameter) {
        return caliberDiameter == null
                || bullet.getDiameter().subtract(caliberDiameter).abs().compareTo(DIAMETER_TOLERANCE) <= 0;
    }

    private LoadForm toForm(Load load, AppUser user) {
        LoadForm form = new LoadForm();
        form.setCaliber(checks.caliberOf(load));
        // a load from before has none of them: they are chosen anew
        form.setProcessedCase(load.getProcessedCase());
        form.setBulletLot(load.getBulletLot());
        form.setPowderLot(load.getPowderLot());
        form.setPrimerLot(load.getPrimerLot());
        form.setPowderCharge(user.getWeightUnit().fromSi(load.getPowderCharge()));
        form.setOverallLength(LengthUnit.MILLIMETER.fromSi(load.getOverallLength()));
        form.setBaseToOgive(LengthUnit.MILLIMETER.fromSi(load.getBaseToOgive()));
        form.setRifle(load.getRifle());
        return form;
    }

    /** @param id null for a new load */
    private String form(LoadForm form, UUID id, AppUser user, Model model) {
        WeightUnit unit = user.getWeightUnit();
        Load stored = id == null ? null : find(id, user);
        model.addAttribute("form", form);
        checks.describeRecipe(form, stored, user, model);
        // a load from before names products only
        model.addAttribute("legacy", checks.legacyProducts(stored, user));
        model.addAttribute("weightSymbol", unit.getSymbol());
        // a load that is loaded or measured can't be changed
        model.addAttribute("locked", id != null && inUse(find(id, user)));
        // of the saved load, not of what the form holds after a rejected change
        model.addAttribute("stability", id == null ? null : stability(find(id, user), user));
        // how far the bullet sits behind the lands of the rifle, see LandsCheck
        model.addAttribute("lands", id == null ? null : landsCheck.check(find(id, user)));
        model.addAttribute("id", id);
        model.addAttribute("action", id == null ? PATH : PATH + "/" + id);
        model.addAttribute("deleteAction", id == null ? null : PATH + "/" + id + "/delete");
        if (id != null) {
            comments.describe(model, CommentThread.Target.LOAD, id, user);
        }
        model.addAttribute("links", stored == null ? null : connections.ofLoad(stored, user));
        // the user's own tricklers, to send them the charge as target (TricklerController.send); nobody else's
        model.addAttribute("tricklers", stored == null || !stored.getOwner().equals(currentUser.id()) ? List.of()
                : tricklerRepository.findByOwner(stored.getOwner()).stream()
                .sorted(Comparator.comparing(de.tho.reloading.entity.Trickler::getName, String.CASE_INSENSITIVE_ORDER)).toList());
        model.addAttribute("tricklerCharge", stored == null ? null
                : WeightUnit.GRAIN.fromSi(stored.getPowderCharge()).setScale(3, java.math.RoundingMode.HALF_UP).toPlainString());
        // the fired cases of its cartridges become a new case batch, see ProcessedCaseController.create
        model.addAttribute("collectLink", stored == null
                || batchRepository.findByOwnerAndLoad(user.getId(), stored.getId()).isEmpty()
                ? null : "/processed-cases/new?load=" + stored.getId());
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
        String text = "Geschoss: " + Measures.weight(weight, weightUnit) + " " + weightUnit.getSymbol()
                + (measured.weight() != null ? " (Median aus " + measured.weights() + ")" : " (Stammdaten)");
        if (length != null) {
            text += ", " + Measures.length(length, lengthUnit) + " " + lengthUnit.getSymbol()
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

    private boolean inUse(Load load) {
        return batchRepository.countByOwnerAndLoad(load.getOwner(), load.getId()) > 0
                || seriesRepository.countByOwnerAndLoad(load.getOwner(), load.getId()) > 0;
    }

    private static <T> Map<UUID, T> byId(List<T> items, Function<T, UUID> id) {
        return items.stream().collect(Collectors.toMap(id, Function.identity()));
    }

    /** The load if it is no step of a ladder; a step is changed with its ladder only, so it is "not found" here. */
    private static Load own(Load load) {
        if (load.getLadder() != null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        return load;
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

    /** A row of the list: the casing below the caliber, the primer below the powder. */
    private static ListView.Row listRow(LoadRow row) {
        String name = row.powderCharge() + " " + row.powder() + ", " + row.bullet();
        return ListView.Row.of(row.id(), List.of(
                        ListView.Action.open(PATH + "/" + row.id() + "/edit", "Ladung " + name),
                        ListView.Action.own("cartridge", "/cartridge-batches/new?load=" + row.id(), "Patronen laden",
                                "Patronen laden mit " + name),
                        ListView.Action.own("measure", "/velocity-series/new?load=" + row.id(), "V0 erfassen",
                                "V0 erfassen für " + name).comingBack(),
                        ListView.Action.link("chart", "/velocity-series?load=" + row.id(), "Messreihen",
                                "Messreihen zu " + name)),
                ListView.Cell.of(row.caliber()).sub(row.casing()),
                ListView.Cell.of(row.bullet()).breakable(),
                ListView.Cell.of(row.powder()).sub(row.primer()),
                ListView.Cell.of(row.powderCharge()).number(),
                ListView.Cell.of(row.overallLength()).number(),
                ListView.Cell.of(row.rifle()).breakable());
    }
}
