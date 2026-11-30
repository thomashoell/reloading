package de.tho.reloading.web;

import de.tho.reloading.entity.AppUser;
import de.tho.reloading.entity.Bullet;
import de.tho.reloading.entity.BulletLot;
import de.tho.reloading.repository.BulletLotRepository;
import de.tho.reloading.repository.BulletRepository;
import de.tho.reloading.repository.StatisticsRepository;
import de.tho.reloading.service.BulletMeasurementService;
import de.tho.reloading.user.CurrentUser;
import de.tho.reloading.utility.LengthUnit;
import de.tho.reloading.utility.NumberSeries;
import de.tho.reloading.utility.WeightUnit;
import de.tho.reloading.repository.CartridgeBatchRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

/**
 * The lots of bullets. Other than the lots of the other components a bullet lot has measurements: bullets of the
 * lot that were weighed and measured, typed in as two series. What the lot weighs and how long its bullets are
 * is the median of them, calculated when it is shown; a load takes them for its gyroscopic stability.
 * The series are typed in the weight and length unit of the user; the database stores SI units.
 */
@Controller
@RequestMapping("/bullet-lots")
public class BulletLotController extends AbstractLotController<BulletLot> {

    // heavier and longer than any bullet a rifle fires
    private static final BigDecimal MAX_WEIGHT = new BigDecimal("0.2");
    private static final BigDecimal MAX_LENGTH = new BigDecimal("0.1");

    private final BulletLotRepository repository;
    private final BulletRepository products;
    private final BulletMeasurementService measurements;
    private final StatisticsRepository statistics;
    private final Access access;

    private final CartridgeBatchRepository cartridgeBatches;

    public BulletLotController(BulletLotRepository repository, BulletRepository products,
                               BulletMeasurementService measurements, StatisticsRepository statistics,
                               CartridgeBatchRepository cartridgeBatches, MasterDataLookup lookup,
                               CurrentUser currentUser, Access access) {
        super(lookup, currentUser, access);
        this.cartridgeBatches = cartridgeBatches;
        this.repository = repository;
        this.products = products;
        this.measurements = measurements;
        this.statistics = statistics;
        this.access = access;
    }

    @GetMapping("/{id}/measurements")
    public String measurements(@PathVariable UUID id, Model model) {
        AppUser owner = access.viewing(ownerOf(lot(id)), model);
        BulletMeasurementForm form = new BulletMeasurementForm();
        form.setWeights(NumberSeries.format(measurements.weights(owner.getId(), id).stream()
                .map(owner.getWeightUnit()::fromSi).toList()));
        form.setLengths(NumberSeries.format(measurements.lengths(owner.getId(), id).stream()
                .map(owner.getLengthUnit()::fromSi).toList()));
        return measurementPage(form, id, owner, model);
    }

    @PostMapping("/{id}/measurements")
    public String saveMeasurements(@PathVariable UUID id, @ModelAttribute("form") BulletMeasurementForm form,
                                   BindingResult result, Model model, RedirectAttributes redirect) {
        AppUser owner = access.changing(ownerOf(lot(id)), model);
        List<BigDecimal> weights = series(form.getWeights(), "weights", owner.getWeightUnit()::toSi, MAX_WEIGHT,
                "Jedes Gewicht muss größer als 0 und höchstens 200 g sein.", result);
        List<BigDecimal> lengths = series(form.getLengths(), "lengths", owner.getLengthUnit()::toSi, MAX_LENGTH,
                "Jede Länge muss größer als 0 und höchstens 100 mm sein.", result);
        if (result.hasErrors()) {
            return measurementPage(form, id, owner, model);
        }
        measurements.replace(owner.getId(), id, weights, lengths);
        redirect.addFlashAttribute("success", "Die Messwerte wurden gespeichert.");
        return "redirect:" + path() + "/" + id + "/edit";
    }

    @Override
    protected String labelOf(BulletLot lot) {
        return lot.describe();
    }

    @Override
    protected boolean lotNumberOptional() {
        return true;
    }

    /** A lot has a lot number; if it is not known, the notes have to say what the bullets are. */
    @Override
    protected void validate(LotForm form, BindingResult result) {
        if (form.getKind() != LotForm.Kind.UNKNOWN) {
            super.validate(form, result);
        } else if (form.getNotes() == null || form.getNotes().isBlank()) {
            result.rejectValue("notes", "required",
                    "Ohne Losnummer bitte im Kommentar festhalten, was das für Geschosse sind.");
        }
    }

    @Override
    protected void fill(LotForm form, BulletLot lot) {
        form.setKind(lot.getLotNumber() == null ? LotForm.Kind.UNKNOWN : LotForm.Kind.KNOWN);
        form.setNotes(lot.getNotes());
    }

    @Override
    protected void applyMore(BulletLot lot, LotForm form) {
        if (form.getKind() == LotForm.Kind.UNKNOWN) {
            // whatever was typed into the field
            lot.setLotNumber(null);
        }
        lot.setNotes(form.getNotes() == null || form.getNotes().isBlank() ? null : form.getNotes().strip());
    }

    /** The lot page says what the measurements of the lot come to and links to them. */
    @Override
    protected void describe(UUID id, AppUser owner, Model model) {
        model.addAttribute("measurementsPath", path() + "/" + id + "/measurements");
        model.addAttribute("measurementSummary", summary(statistics.ofBulletLot(owner.getId(), id), owner));
    }

    private String measurementPage(BulletMeasurementForm form, UUID id, AppUser owner, Model model) {
        BulletLot lot = lot(id);
        Bullet bullet = products.findById(lot.getBullet()).orElseThrow();
        WeightUnit weightUnit = owner.getWeightUnit();
        model.addAttribute("form", form);
        model.addAttribute("lotName", lookup.manufacturerNames().get(bullet.getManufacturer()) + " " + bullet.getName()
                + ", " + weightUnit.formatBullet(bullet.getWeight()) + ", Los "
                + lot.describe());
        model.addAttribute("weightSymbol", weightUnit.getSymbol());
        model.addAttribute("lengthSymbol", owner.getLengthUnit().getSymbol());
        // of what is stored, not of what is typed
        model.addAttribute("measurementSummary", summary(statistics.ofBulletLot(owner.getId(), id), owner));
        model.addAttribute("action", path() + "/" + id + "/measurements");
        model.addAttribute("back", path() + "/" + id + "/edit");
        return "lots/bullet-measurements";
    }

    /**
     * A series from its text field in SI units. What can't be read is reported on the field; then the result
     * is empty.
     */
    private static List<BigDecimal> series(String text, String field, Function<BigDecimal, BigDecimal> toSi,
                                           BigDecimal max, String rangeMessage, BindingResult result) {
        List<BigDecimal> values;
        try {
            values = NumberSeries.parse(text).stream().map(toSi).toList();
        } catch (IllegalArgumentException e) {
            result.rejectValue(field, "invalid", e.getMessage().isEmpty()
                    ? "Das sind zu viele Messwerte. Höchstens " + NumberSeries.MAX_VALUES + "."
                    : "Kein Messwert: " + e.getMessage() + ". Zahlen mit Leerzeichen oder Zeilenumbruch trennen.");
            return List.of();
        }
        if (values.stream().anyMatch(value -> value.signum() <= 0 || value.compareTo(max) > 0)) {
            result.rejectValue(field, "range", rangeMessage);
            return List.of();
        }
        return values;
    }

    /** E.g. "Gewicht 140.12 gr (Median aus 10), Länge 35.021 mm (Median aus 8)"; null without measurements. */
    private static String summary(StatisticsRepository.BulletFigures figures, AppUser owner) {
        List<String> parts = new java.util.ArrayList<>();
        if (figures.weight() != null) {
            parts.add("Gewicht " + owner.getWeightUnit().format(figures.weight()) + " "
                    + owner.getWeightUnit().getSymbol() + " (Median aus " + figures.weights() + ")");
        }
        if (figures.length() != null) {
            parts.add("Länge " + owner.getLengthUnit().format(figures.length()) + " "
                    + owner.getLengthUnit().getSymbol() + " (Median aus " + figures.lengths() + ")");
        }
        return parts.isEmpty() ? null : String.join(", ", parts);
    }

    /** Whoever it belongs to; 404 if there is none with this id. */
    private BulletLot lot(UUID id) {
        return repository.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    @Override
    protected String path() {
        return "/bullet-lots";
    }

    @Override
    protected String title() {
        return "Geschoss-Lose";
    }

    @Override
    protected String singular() {
        return "Geschoss-Los";
    }

    @Override
    protected String productLabel() {
        return "Geschoss";
    }

    @Override
    protected boolean inUse(BulletLot lot) {
        return cartridgeBatches.countByOwnerAndBulletLot(lot.getOwner(), lot.getId()) > 0;
    }

    @Override
    protected ProductOptions.Kind searchKind() {
        return ProductOptions.Kind.BULLETS;
    }

    @Override
    protected List<ProductOption> products(AppUser user) {
        Map<UUID, String> manufacturers = lookup.manufacturerNames();
        return options(products.findAll(),
                bullet -> new ProductOption(bullet.getId(), manufacturers.get(bullet.getManufacturer()),
                        bullet.getName() + ", " + LengthUnit.formatDiameter(bullet.getDiameter()) + ", "
                                + user.getWeightUnit().formatBullet(bullet.getWeight())),
                Comparator.comparing(Bullet::getName, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(Bullet::getDiameter)
                        .thenComparing(Bullet::getWeight));
    }

    @Override
    protected List<BulletLot> findByOwner(UUID owner) {
        return repository.findByOwner(owner);
    }

    @Override
    protected Optional<BulletLot> findByIdAndOwner(UUID id, UUID owner) {
        return repository.findByIdAndOwner(id, owner);
    }

    @Override
    protected List<BulletLot> findAll() {
        return repository.findAll();
    }

    @Override
    protected Optional<BulletLot> findById(UUID id) {
        return repository.findById(id);
    }

    @Override
    protected UUID ownerOf(BulletLot lot) {
        return lot.getOwner();
    }

    @Override
    protected BulletLot newLot() {
        return new BulletLot();
    }

    @Override
    protected void save(BulletLot lot) {
        repository.save(lot);
    }

    @Override
    protected void delete(BulletLot lot) {
        repository.delete(lot);
    }

    @Override
    protected UUID idOf(BulletLot lot) {
        return lot.getId();
    }

    @Override
    protected UUID productOf(BulletLot lot) {
        return lot.getBullet();
    }

    @Override
    protected String lotNumberOf(BulletLot lot) {
        return lot.getLotNumber();
    }

    @Override
    protected void apply(BulletLot lot, UUID owner, UUID product, String lotNumber) {
        lot.setOwner(owner);
        lot.setBullet(product);
        lot.setLotNumber(lotNumber);
    }
}
