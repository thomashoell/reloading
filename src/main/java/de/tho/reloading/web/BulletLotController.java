package de.tho.reloading.web;

import de.tho.reloading.entity.AppUser;
import de.tho.reloading.utility.DateFormats;
import de.tho.reloading.utility.Measures;
import de.tho.reloading.entity.Bullet;
import de.tho.reloading.entity.BulletLot;
import de.tho.reloading.entity.BulletMeasurementSeries;
import de.tho.reloading.repository.BulletLotRepository;
import de.tho.reloading.repository.BulletMeasurementSeriesRepository;
import de.tho.reloading.repository.BulletRepository;
import de.tho.reloading.repository.StatisticsRepository;
import de.tho.reloading.service.BulletMeasurementService;
import de.tho.reloading.user.CurrentUser;
import de.tho.reloading.utility.LengthUnit;
import de.tho.reloading.utility.NumberSeries;
import de.tho.reloading.utility.WeightUnit;
import de.tho.reloading.repository.CartridgeBatchRepository;
import de.tho.reloading.repository.LoadRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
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

    // in the format of the user, see DateFormats
    private static final DateFormats.Formatter DATE = DateFormats.DATE;

    // heavier and longer than any bullet a rifle fires
    private static final BigDecimal MAX_WEIGHT = new BigDecimal("0.2");
    private static final BigDecimal MAX_LENGTH = new BigDecimal("0.1");

    private final BulletLotRepository repository;
    private final BulletRepository products;
    private final BulletMeasurementService measurements;
    private final StatisticsRepository statistics;
    private final BulletMeasurementSeriesRepository seriesRepository;
    private final Access access;

    private final CartridgeBatchRepository cartridgeBatches;
    private final LoadRepository recipes;

    public BulletLotController(BulletLotRepository repository, BulletRepository products,
                               BulletMeasurementService measurements, StatisticsRepository statistics,
                               BulletMeasurementSeriesRepository seriesRepository,
                               CartridgeBatchRepository cartridgeBatches, LoadRepository recipes, MasterDataLookup lookup,
                               CurrentUser currentUser, Access access, Connections connections) {
        super(lookup, currentUser, access, connections);
        this.seriesRepository = seriesRepository;
        this.cartridgeBatches = cartridgeBatches;
        this.recipes = recipes;
        this.repository = repository;
        this.products = products;
        this.measurements = measurements;
        this.statistics = statistics;
        this.access = access;
    }

    /** The measurements are on the page of the lot. */
    @GetMapping("/{id}/measurements")
    public String measurements(@PathVariable UUID id) {
        return "redirect:" + path() + "/" + id + "/edit#measurements";
    }

    @PostMapping("/{id}/measurements")
    public String addSeries(@PathVariable UUID id, @RequestParam(required = false) String weights,
                            @RequestParam(required = false) String lengths, RedirectAttributes redirect) {
        AppUser owner = access.changing(ownerOf(inStock(lot(id))));
        try {
            Columns columns = columns(weights, lengths, owner);
            measurements.add(owner.getId(), id, LocalDate.now(), columns.weights(), columns.lengths());
            redirect.addFlashAttribute("seriesOpen", "section");
        } catch (IllegalArgumentException e) {
            seriesError(redirect, "new", e.getMessage(), weights, lengths);
        }
        return "redirect:" + path() + "/" + id + "/edit#measurements";
    }

    @PostMapping("/{id}/measurements/{series}")
    public String replaceSeries(@PathVariable UUID id, @PathVariable UUID series,
                                @RequestParam(required = false) String weights,
                                @RequestParam(required = false) String lengths, RedirectAttributes redirect) {
        AppUser owner = access.changing(ownerOf(inStock(lot(id))));
        BulletMeasurementSeries found = series(id, series, owner);
        try {
            Columns columns = columns(weights, lengths, owner);
            measurements.replace(found, columns.weights(), columns.lengths());
            redirect.addFlashAttribute("seriesOpen", "section");
        } catch (IllegalArgumentException e) {
            if (blank(weights) && blank(lengths)) {
                // emptied: the series goes
                measurements.delete(found);
                redirect.addFlashAttribute("seriesOpen", "section");
            } else {
                seriesError(redirect, series.toString(), e.getMessage(), weights, lengths);
            }
        }
        return "redirect:" + path() + "/" + id + "/edit#measurements";
    }

    @PostMapping("/{id}/measurements/{series}/delete")
    public String deleteSeries(@PathVariable UUID id, @PathVariable UUID series, RedirectAttributes redirect) {
        AppUser owner = access.changing(ownerOf(inStock(lot(id))));
        measurements.delete(series(id, series, owner));
        redirect.addFlashAttribute("seriesOpen", "section");
        return "redirect:" + path() + "/" + id + "/edit#measurements";
    }

    private BulletMeasurementSeries series(UUID lot, UUID series, AppUser owner) {
        return seriesRepository.findByIdAndOwner(series, owner.getId())
                .filter(found -> found.getBulletLot().equals(lot))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private record Columns(List<BigDecimal> weights, List<BigDecimal> lengths) {
    }

    /**
     * The two columns of a series in SI units.
     *
     * @throws IllegalArgumentException with the message for the user if a value is no measurement or there is none
     */
    private static Columns columns(String weights, String lengths, AppUser units) {
        Columns columns = new Columns(
                values(weights, units.getWeightUnit()::toSi, MAX_WEIGHT, "Jedes Gewicht muss größer als 0 und höchstens 200 g sein."),
                values(lengths, units.getLengthUnit()::toSi, MAX_LENGTH, "Jede Länge muss größer als 0 und höchstens 100 mm sein."));
        if (columns.weights().isEmpty() && columns.lengths().isEmpty()) {
            throw new IllegalArgumentException("Bitte mindestens einen Messwert eintragen.");
        }
        return columns;
    }

    private static boolean blank(String text) {
        return text == null || text.isBlank();
    }

    private static void seriesError(RedirectAttributes redirect, String open, String message, String weights,
                                    String lengths) {
        redirect.addFlashAttribute("seriesError", message);
        redirect.addFlashAttribute("seriesOpen", open);
        redirect.addFlashAttribute("seriesValues", List.of(weights == null ? "" : weights, lengths == null ? "" : lengths));
    }

    @Override
    protected String labelOf(BulletLot lot) {
        return lot.describe();
    }

    @Override
    protected String notesOf(BulletLot lot) {
        return lot.getNotes();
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

    /** The lot page shows its series of measurements, see fragments/series.html. */
    @Override
    protected void describe(UUID id, AppUser owner, Model model) {
        // measuring more bullets only tells more about the lot, so this stays open also when the lot is used
        boolean editable = !Boolean.TRUE.equals(model.getAttribute("readOnly"))
                && !Boolean.TRUE.equals(model.getAttribute("usedUp"));
        WeightUnit weightUnit = owner.getWeightUnit();
        LengthUnit lengthUnit = owner.getLengthUnit();
        List<BulletMeasurementService.Series> all = measurements.series(owner.getId(), id);
        List<SeriesSection.Series> views = all.stream()
                .map(series -> {
                    // to edit with every digit as stored, to read with two decimal places
                    List<String> weights = series.weights().stream().map(value -> plain(weightUnit.fromSi(value))).toList();
                    List<String> lengths = series.lengths().stream().map(value -> plain(lengthUnit.fromSi(value))).toList();
                    List<String> shownWeights = series.weights().stream().map(value -> Measures.weight(value, weightUnit)).toList();
                    List<String> shownLengths = series.lengths().stream().map(value -> Measures.length(value, lengthUnit)).toList();
                    String action = path() + "/" + id + "/measurements/" + series.id();
                    return new SeriesSection.Series(series.id(), DATE.format(series.createdOn()),
                            Math.max(weights.size(), lengths.size()), medians(series.weights(), series.lengths(), owner),
                            List.of(String.join("\n", weights), String.join("\n", lengths)),
                            SeriesSection.rows(List.of(shownWeights, shownLengths)), action, action + "/delete");
                })
                .toList();
        StatisticsRepository.BulletFigures figures = statistics.ofBulletLot(owner.getId(), id);
        int points = all.stream().mapToInt(series -> Math.max(series.weights().size(), series.lengths().size())).sum();
        model.addAttribute("seriesSection", new SeriesSection("Messwerte",
                SeriesSection.summary(all.size(), points, medians(figures.weight(), figures.length(), owner)),
                "Je Messreihe gewogene und gemessene Geschosse dieses Loses, eine Zeile je Geschoss. Gewicht und "
                        + "Länge des Loses sind der Median über alle Messreihen; sie gehen in die Drallstabilität "
                        + "deiner Ladungen ein.",
                List.of(new SeriesSection.Column("weights", "Gewicht (" + weightUnit.getSymbol() + ")"),
                        new SeriesSection.Column("lengths", "Länge (" + lengthUnit.getSymbol() + ")")),
                views, path() + "/" + id + "/measurements", editable));
    }

    private String medians(List<BigDecimal> weights, List<BigDecimal> lengths, AppUser units) {
        return medians(weights.isEmpty() ? null : statistics.median(weights),
                lengths.isEmpty() ? null : statistics.median(lengths), units);
    }

    /** e.g. "140.12 gr, 35.02 mm"; null without either. */
    private static String medians(BigDecimal weight, BigDecimal length, AppUser units) {
        List<String> parts = new java.util.ArrayList<>();
        if (weight != null) {
            parts.add(Measures.weight(weight, units.getWeightUnit()) + " " + units.getWeightUnit().getSymbol());
        }
        if (length != null) {
            parts.add(Measures.length(length, units.getLengthUnit()) + " " + units.getLengthUnit().getSymbol());
        }
        return parts.isEmpty() ? null : String.join(", ", parts);
    }

    /** e.g. "140.12": three decimal places at most, no trailing zeros. */
    private static String plain(BigDecimal value) {
        BigDecimal rounded = value.setScale(3, java.math.RoundingMode.HALF_UP).stripTrailingZeros();
        return (rounded.scale() < 0 ? rounded.setScale(0) : rounded).toPlainString();
    }

    /**
     * One column of a series in SI units.
     *
     * @throws IllegalArgumentException with the message for the user if a value is no measurement
     */
    private static List<BigDecimal> values(String text, Function<BigDecimal, BigDecimal> toSi, BigDecimal max,
                                           String rangeMessage) {
        List<BigDecimal> values;
        try {
            values = NumberSeries.parse(text).stream().map(toSi).toList();
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(e.getMessage().isEmpty()
                    ? "Das sind zu viele Messwerte. Höchstens " + NumberSeries.MAX_VALUES + "."
                    : "Kein Messwert: " + e.getMessage() + ". Zahlen mit Leerzeichen oder Zeilenumbruch trennen.");
        }
        if (values.stream().anyMatch(value -> value.signum() <= 0 || value.compareTo(max) > 0)) {
            throw new IllegalArgumentException(rangeMessage);
        }
        return values;
    }

    /** Whoever it belongs to; 404 if there is none with this id. */
    /** The lot if it is not used up; a used up lot keeps its measurements as they are (409). */
    private static BulletLot inStock(BulletLot lot) {
        if (lot.isUsedUp()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, USED_UP);
        }
        return lot;
    }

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
        return cartridgeBatches.countByOwnerAndBulletLot(lot.getOwner(), lot.getId()) > 0
                || recipes.countRecipesMadeOf(lot.getOwner(), lot.getId()) > 0;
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

    @Override
    protected BigDecimal packageSizeOf(BulletLot lot) {
        return lot.getPackageQuantity() == null ? null : BigDecimal.valueOf(lot.getPackageQuantity());
    }

    @Override
    protected void applyPackageSize(BulletLot lot, BigDecimal size) {
        lot.setPackageQuantity(size == null ? null : size.intValueExact());
    }
}
