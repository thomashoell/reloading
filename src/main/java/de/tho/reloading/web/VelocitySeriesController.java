package de.tho.reloading.web;

import de.tho.reloading.entity.AppUser;
import de.tho.reloading.entity.CartridgeBatch;
import de.tho.reloading.entity.Load;
import de.tho.reloading.entity.VelocitySeries;
import de.tho.reloading.garmin.GarminXeroCsv;
import de.tho.reloading.garmin.GarminXeroFormatException;
import de.tho.reloading.repository.CartridgeBatchRepository;
import de.tho.reloading.repository.LoadRepository;
import de.tho.reloading.repository.RifleRepository;
import de.tho.reloading.repository.StatisticsRepository;
import de.tho.reloading.repository.VelocitySeriesRepository;
import de.tho.reloading.service.VelocitySeriesService;
import de.tho.reloading.user.CurrentUser;
import de.tho.reloading.utility.ShortCode;
import de.tho.reloading.utility.NumberSeries;
import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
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
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * User data: a string of shots of one cartridge batch from one rifle whose muzzle velocities (V0) were measured.
 * The series belongs to the batch; its load is the one of the batch and is never taken from the request.
 * A user only sees and changes their own series, and a series can only point to a rifle and a cartridge
 * batch of the same user; the ids from the form are looked up with the owner, and the database enforces it again
 * with its foreign keys.
 * <p>
 * The velocities are either typed in, in meters per second, or read from the CSV file of a Garmin Xero
 * chronograph. From that file only the velocities of the single shots are taken; the file itself is not stored.
 * Number of shots, mean, standard deviation and extreme spread are not stored: the database calculates them
 * from the shots whenever they are shown, see {@link StatisticsRepository}. Ambient temperature (degrees Celsius in the form, kelvin in the database) and
 * a comment are optional.
 * <p>
 * Series keep growing, so the list is paged in the database.
 * <p>
 * The list of one load also shows what all its series say together: median and standard deviation of all single
 * shots, and, if series have a temperature, a chart of mean velocity over temperature.
 */
@Slf4j
@Controller
@RequestMapping("/velocity-series")
public class VelocitySeriesController {

    private static final String PATH = "/velocity-series";
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    // newest first; the id is a UUIDv7 and so keeps the order of creation within a day
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("measuredOn"), Sort.Order.desc("id"));
    private static final Sort NEWEST_BATCH_FIRST = Sort.by(Sort.Order.desc("loadedOn"), Sort.Order.desc("id"));
    // the select box offers the newest cartridge batches; older ones are reached from the list of batches
    private static final int BATCHES_OFFERED = 100;
    private static final BigDecimal ZERO_CELSIUS_IN_KELVIN = new BigDecimal("273.15");
    // faster than anything fired from a barrel, in m/s
    private static final BigDecimal MAX_VELOCITY = new BigDecimal("3000");
    // a shot list is a few kilobytes
    private static final long MAX_IMPORT_BYTES = 256 * 1024;

    private final VelocitySeriesRepository repository;
    private final VelocitySeriesService service;
    private final StatisticsRepository statistics;
    private final LoadRepository loadRepository;
    private final CartridgeBatchRepository batchRepository;
    private final RifleRepository rifleRepository;
    private final UserDataLookup userData;
    private final CurrentUser currentUser;

    public VelocitySeriesController(VelocitySeriesRepository repository, VelocitySeriesService service,
                                    StatisticsRepository statistics,
                                    LoadRepository loadRepository, CartridgeBatchRepository batchRepository,
                                    RifleRepository rifleRepository, UserDataLookup userData,
                                    CurrentUser currentUser) {
        this.repository = repository;
        this.service = service;
        this.statistics = statistics;
        this.loadRepository = loadRepository;
        this.batchRepository = batchRepository;
        this.rifleRepository = rifleRepository;
        this.userData = userData;
        this.currentUser = currentUser;
    }

    /** @param load optional: only the series of this load; one of another user is ignored */
    @GetMapping
    public String list(@RequestParam(required = false) UUID load,
                       @RequestParam(required = false) Integer page,
                       @RequestParam(required = false) Integer size,
                       Model model) {
        AppUser user = currentUser.get();
        UUID owner = user.getId();
        Optional<Load> filter = load == null ? Optional.empty() : loadRepository.findByIdAndOwner(load, owner);
        int pageSize = PageView.sizeOf(size);
        long total = filter.isPresent()
                ? repository.countByOwnerAndLoad(owner, filter.get().getId())
                : repository.countByOwner(owner);
        int number = PageView.numberOf(page, pageSize, total);
        PageRequest request = PageRequest.of(number - 1, pageSize, NEWEST_FIRST);
        List<VelocitySeries> all = filter.isPresent()
                ? repository.findByOwnerAndLoad(owner, filter.get().getId(), request)
                : repository.findByOwner(owner, request);

        // only the loads of this page
        List<UUID> loadIds = all.stream().map(VelocitySeries::getLoad).distinct().toList();
        Map<UUID, String> loads = loadIds.isEmpty()
                ? Map.of()
                : userData.loads(user, loadRepository.findByOwnerAndIdIn(owner, loadIds));
        Map<UUID, String> rifles = userData.rifles(user);
        // only the batches of this page
        List<UUID> batchIds = all.stream().map(VelocitySeries::getCartridgeBatch).filter(Objects::nonNull).distinct()
                .toList();
        Map<UUID, String> codes = new HashMap<>();
        if (!batchIds.isEmpty()) {
            batchRepository.findByOwnerAndIdIn(owner, batchIds)
                    .forEach(batch -> codes.put(batch.getId(), ShortCode.Kind.CARTRIDGES.format(batch.getCode())));
        }

        // calculated from the shots of the series of this page
        Map<UUID, StatisticsRepository.VelocityFigures> figures =
                statistics.ofSeries(owner, all.stream().map(VelocitySeries::getId).toList());

        List<VelocitySeriesRow> rows = all.stream()
                .map(series -> row(series, figures.get(series.getId()), codes, loads, rifles))
                .toList();
        Map<String, Object> filters = new HashMap<>();
        filters.put("load", filter.map(Load::getId).orElse(null));
        model.addAttribute("page", PageView.ofPage(rows, number, pageSize, total, PATH, filters));
        model.addAttribute("filterLoad", filter.map(Load::getId).orElse(null));
        model.addAttribute("filterLoadName",
                filter.map(found -> userData.loads(user, List.of(found)).get(found.getId())).orElse(null));
        // figures over all series of the load, not only the ones on this page
        model.addAttribute("loadSummary", filter.map(found -> summary(owner, found.getId())).orElse(null));
        model.addAttribute("chart", filter.map(found -> chart(owner, found.getId(), rifles)).orElse(null));
        return "velocity-series/list";
    }

    /**
     * @param load  optional: the load to start with, e.g. from the list of loads; its newest cartridge batch
     *              is taken, with the rifle of that batch or else the one of the load
     * @param batch optional: the cartridge batch that is shot; its rifle is taken over
     */
    @GetMapping("/new")
    public String create(@RequestParam(required = false) UUID load, @RequestParam(required = false) UUID batch,
                         Model model) {
        AppUser user = currentUser.get();
        VelocitySeriesForm form = new VelocitySeriesForm();
        form.setMeasuredOn(LocalDate.now());
        // ids of another user are ignored
        if (batch != null) {
            batchRepository.findByIdAndOwner(batch, user.getId()).ifPresent(found -> {
                form.setCartridgeBatch(found.getId());
                form.setRifle(found.getRifle());
            });
        } else if (load != null) {
            loadRepository.findByIdAndOwner(load, user.getId()).ifPresent(found -> {
                form.setRifle(found.getRifle());
                batchRepository.findByOwnerAndLoad(user.getId(), found.getId()).stream()
                        .max(Comparator.comparing(CartridgeBatch::getLoadedOn).thenComparing(CartridgeBatch::getId))
                        .ifPresent(newest -> {
                            form.setCartridgeBatch(newest.getId());
                            if (newest.getRifle() != null) {
                                form.setRifle(newest.getRifle());
                            }
                        });
            });
        }
        return form(form, null, user, model);
    }

    @GetMapping("/{id}/edit")
    public String edit(@PathVariable UUID id, Model model) {
        AppUser user = currentUser.get();
        VelocitySeries series = find(id, user);
        VelocitySeriesForm form = new VelocitySeriesForm();
        form.setRifle(series.getRifle());
        form.setCartridgeBatch(series.getCartridgeBatch());
        form.setMeasuredOn(series.getMeasuredOn());
        form.setVelocities(NumberSeries.format(service.velocities(user.getId(), id)));
        form.setTemperature(series.getTemperature() == null
                ? null : tidy(series.getTemperature().subtract(ZERO_CELSIUS_IN_KELVIN)));
        form.setNotes(series.getNotes());
        return form(form, id, user, model);
    }

    /** @param file optional: the CSV file of a Garmin Xero; its velocities replace the ones in the text field */
    @PostMapping
    public String saveNew(@Valid @ModelAttribute("form") VelocitySeriesForm form, BindingResult result,
                          @RequestParam(required = false) MultipartFile file, Model model,
                          RedirectAttributes redirect) {
        return save(new VelocitySeries(), null, currentUser.get(), form, file, result, model, redirect);
    }

    @PostMapping("/{id}")
    public String saveExisting(@PathVariable UUID id, @Valid @ModelAttribute("form") VelocitySeriesForm form,
                               BindingResult result, @RequestParam(required = false) MultipartFile file,
                               Model model, RedirectAttributes redirect) {
        AppUser user = currentUser.get();
        return save(find(id, user), id, user, form, file, result, model, redirect);
    }

    @PostMapping("/{id}/delete")
    public String delete(@PathVariable UUID id, RedirectAttributes redirect) {
        repository.delete(find(id, currentUser.get()));
        redirect.addFlashAttribute("success", "Die Messreihe wurde gelöscht.");
        return "redirect:" + PATH;
    }

    private String save(VelocitySeries series, UUID id, AppUser user, VelocitySeriesForm form, MultipartFile file,
                        BindingResult result, Model model, RedirectAttributes redirect) {
        UUID owner = user.getId();
        List<BigDecimal> velocities = velocities(form, file, result);
        // a series from before single shots were kept has none and may stay like that
        boolean mayBeEmpty = id != null && service.velocities(owner, id).isEmpty();
        if (velocities.isEmpty() && !mayBeEmpty && !result.hasFieldErrors("velocities")) {
            result.rejectValue("velocities", "required",
                    "Bitte mindestens eine Geschwindigkeit eintragen oder eine Garmin-Datei wählen.");
        }
        // rifle and cartridge batch must belong to the user; the load is the one of the batch
        UUID load = null;
        if (form.getRifle() != null && rifleRepository.findByIdAndOwner(form.getRifle(), owner).isEmpty()) {
            result.rejectValue("rifle", "unknown", "Bitte eine Waffe aus der Liste wählen.");
        }
        if (form.getCartridgeBatch() != null) {
            Optional<CartridgeBatch> batch = batchRepository.findByIdAndOwner(form.getCartridgeBatch(), owner);
            if (batch.isEmpty()) {
                result.rejectValue("cartridgeBatch", "unknown", "Bitte eine Patronencharge aus der Liste wählen.");
            } else {
                load = batch.get().getLoad();
            }
        }
        if (!result.hasErrors()) {
            // the owner comes from the login, never from the request
            series.setOwner(owner);
            series.setLoad(load);
            series.setRifle(form.getRifle());
            series.setCartridgeBatch(form.getCartridgeBatch());
            series.setMeasuredOn(form.getMeasuredOn());
            series.setTemperature(form.getTemperature() == null
                    ? null : form.getTemperature().add(ZERO_CELSIUS_IN_KELVIN));
            series.setNotes(form.getNotes() == null || form.getNotes().isBlank() ? null : form.getNotes().strip());
            try {
                service.save(series, velocities);
                redirect.addFlashAttribute("success", velocities.isEmpty()
                        ? "Die Messreihe wurde gespeichert."
                        : "Die Messreihe wurde gespeichert. " + summary(statistics.velocities(velocities)) + ".");
                return "redirect:" + PATH;
            } catch (DataIntegrityViolationException e) {
                // the checks above mirror the constraints of the table; this is the safety net
                log.warn("Velocity series of user {} was rejected by the database: {}", owner, e.getMessage());
                result.reject("invalid", "Die Messreihe konnte nicht gespeichert werden. Bitte die Angaben prüfen.");
            }
        }
        return form(form, id, user, model);
    }

    /**
     * The velocities in meters per second: from the file if there is one, else from the text field.
     * What was read from a file is written into the text field, so it is not lost if something else in the form
     * is wrong. What can't be read is reported on the field; then the result is empty.
     */
    private List<BigDecimal> velocities(VelocitySeriesForm form, MultipartFile file, BindingResult result) {
        if (file != null && !file.isEmpty()) {
            if (file.getSize() > MAX_IMPORT_BYTES) {
                result.rejectValue("velocities", "tooBig", "Die Datei ist zu groß für eine Schussliste.");
                return List.of();
            }
            try {
                List<BigDecimal> velocities =
                        GarminXeroCsv.velocities(new String(file.getBytes(), StandardCharsets.UTF_8));
                form.setVelocities(NumberSeries.format(velocities));
                return velocities;
            } catch (GarminXeroFormatException e) {
                result.rejectValue("velocities", "garmin", "Nichts aus der Datei übernommen. " + e.getMessage());
            } catch (IOException e) {
                log.warn("Upload of user {} could not be read: {}", currentUser.id(), e.getMessage());
                result.rejectValue("velocities", "unreadable", "Die Datei konnte nicht gelesen werden.");
            }
            return List.of();
        }
        List<BigDecimal> velocities;
        try {
            velocities = NumberSeries.parse(form.getVelocities());
        } catch (IllegalArgumentException e) {
            result.rejectValue("velocities", "invalid", e.getMessage().isEmpty()
                    ? "Das sind zu viele Messwerte. Höchstens " + NumberSeries.MAX_VALUES + "."
                    : "Keine Geschwindigkeit: " + e.getMessage() + ". Zahlen mit Leerzeichen oder Zeilenumbruch trennen.");
            return List.of();
        }
        if (velocities.stream().anyMatch(value -> value.signum() <= 0 || value.compareTo(MAX_VELOCITY) > 0)) {
            result.rejectValue("velocities", "range",
                    "Jede Geschwindigkeit muss größer als 0 und höchstens " + MAX_VELOCITY + " m/s sein.");
            return List.of();
        }
        return velocities.stream().map(VelocitySeriesController::tidy).toList();
    }

    /**
     * Median and standard deviation of all single shots of the load; null if it has none.
     * Series from before single shots were kept have no shots and do not count.
     */
    private LoadSummary summary(UUID owner, UUID load) {
        StatisticsRepository.LoadFigures figures = statistics.ofLoad(owner, load);
        if (figures.shots() == 0) {
            return null;
        }
        return new LoadSummary(plain(figures.median()), plain(figures.standardDeviation()), figures.shots(),
                figures.series());
    }

    /** Mean velocity over ambient temperature for the series of the load that have both; null for fewer than two. */
    private TemperatureChart chart(UUID owner, UUID load, Map<UUID, String> rifles) {
        List<VelocitySeries> all = repository.findByOwnerAndLoad(owner, load).stream()
                .filter(series -> series.getTemperature() != null)
                .toList();
        Map<UUID, StatisticsRepository.VelocityFigures> figures =
                statistics.ofSeries(owner, all.stream().map(VelocitySeries::getId).toList());
        List<TemperatureChart.Sample> samples = all.stream()
                .filter(series -> figures.containsKey(series.getId()))
                .map(series -> {
                    BigDecimal celsius = tidy(series.getTemperature().subtract(ZERO_CELSIUS_IN_KELVIN));
                    BigDecimal mean = figures.get(series.getId()).mean();
                    return new TemperatureChart.Sample(celsius, mean,
                            DATE.format(series.getMeasuredOn()) + ", " + rifles.get(series.getRifle()) + ": "
                                    + celsius.toPlainString() + " °C, " + plain(mean) + " m/s");
                })
                .toList();
        return TemperatureChart.of(samples, statistics.trend(owner, load));
    }

    /** @param id null for a new series */
    private String form(VelocitySeriesForm form, UUID id, AppUser user, Model model) {
        model.addAttribute("form", form);
        model.addAttribute("rifles", userData.rifles(user));
        model.addAttribute("batches", batchOptions(user, form.getCartridgeBatch()));
        model.addAttribute("summary", summary(form.getVelocities()));
        model.addAttribute("action", id == null ? PATH : PATH + "/" + id);
        model.addAttribute("deleteAction", id == null ? null : PATH + "/" + id + "/delete");
        return "velocity-series/form";
    }

    /**
     * The newest cartridge batches of the user for the select box, newest first.
     *
     * @param selected the batch of the form; offered as well if it is an older one. May be null.
     */
    private Map<UUID, String> batchOptions(AppUser user, UUID selected) {
        UUID owner = user.getId();
        List<CartridgeBatch> batches = new ArrayList<>(
                batchRepository.findByOwner(owner, PageRequest.of(0, BATCHES_OFFERED, NEWEST_BATCH_FIRST)));
        if (selected != null && batches.stream().noneMatch(batch -> batch.getId().equals(selected))) {
            batchRepository.findByIdAndOwner(selected, owner).ifPresent(batches::add);
        }
        Map<UUID, String> names = userData.batches(user, batches);
        Map<UUID, String> options = new LinkedHashMap<>();
        batches.forEach(batch -> options.put(batch.getId(), names.get(batch.getId())));
        return options;
    }

    /** What the velocities in the text field add up to; null if there are none or they can't be read. */
    private String summary(String text) {
        List<BigDecimal> velocities;
        try {
            velocities = NumberSeries.parse(text);
        } catch (IllegalArgumentException e) {
            return null;
        }
        if (velocities.isEmpty() || velocities.stream().anyMatch(value -> value.signum() <= 0)) {
            return null;
        }
        // the database calculates it, as it does for the stored shots
        return summary(statistics.velocities(velocities));
    }

    /** @param figures of the series; null for a series without shots */
    private static VelocitySeriesRow row(VelocitySeries series, StatisticsRepository.VelocityFigures figures,
                                         Map<UUID, String> codes, Map<UUID, String> loads,
                                         Map<UUID, String> rifles) {
        return new VelocitySeriesRow(
                series.getId(),
                DATE.format(series.getMeasuredOn()),
                series.getCartridgeBatch(),
                codes.getOrDefault(series.getCartridgeBatch(), ""),
                loads.get(series.getLoad()),
                rifles.get(series.getRifle()),
                figures == null ? "" : Integer.toString(figures.count()),
                figures == null ? "" : withUnit(figures.mean(), "m/s"),
                figures == null ? "" : plain(figures.standardDeviation()),
                figures == null ? "" : plain(figures.extremeSpread()),
                series.getTemperature() == null
                        ? "" : withUnit(series.getTemperature().subtract(ZERO_CELSIUS_IN_KELVIN), "°C"));
    }

    /** E.g. "14 Schüsse, Mittelwert 863.51 m/s, SD 3.09 m/s, ES 11.4 m/s". */
    private static String summary(StatisticsRepository.VelocityFigures figures) {
        return figures.count() + (figures.count() == 1 ? " Schuss" : " Schüsse") + ", Mittelwert "
                + plain(figures.mean()) + " m/s, SD " + plain(figures.standardDeviation()) + " m/s, ES "
                + plain(figures.extremeSpread()) + " m/s";
    }

    private VelocitySeries find(UUID id, AppUser user) {
        return repository.findByIdAndOwner(id, user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    /** Without trailing zeros and without an exponent; null stays null. */
    private static BigDecimal tidy(BigDecimal value) {
        if (value == null) {
            return null;
        }
        BigDecimal stripped = value.stripTrailingZeros();
        return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
    }

    private static String plain(BigDecimal value) {
        return value == null ? "" : tidy(value).toPlainString();
    }

    private static String withUnit(BigDecimal value, String unit) {
        return value == null ? "" : plain(value) + " " + unit;
    }
}
