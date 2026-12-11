package de.tho.reloading.web;

import de.tho.reloading.entity.Rifle;
import de.tho.reloading.service.TrashService;
import de.tho.reloading.entity.AppUser;
import de.tho.reloading.utility.DateFormats;
import de.tho.reloading.utility.Measures;
import de.tho.reloading.utility.DiePartKind;
import de.tho.reloading.repository.DiePartRepository;
import de.tho.reloading.entity.DiePart;
import de.tho.reloading.utility.DieKind;
import de.tho.reloading.repository.DieRepository;
import de.tho.reloading.entity.Die;
import de.tho.reloading.entity.CaseCapacitySeries;
import de.tho.reloading.entity.CasingLot;
import de.tho.reloading.entity.CartridgeBatch;
import de.tho.reloading.entity.ProcessedCase;
import de.tho.reloading.repository.CaseCapacitySeriesRepository;
import de.tho.reloading.repository.CasingLotRepository;
import de.tho.reloading.repository.CasingRepository;
import de.tho.reloading.repository.CartridgeBatchRepository;
import de.tho.reloading.repository.LoadRepository;
import de.tho.reloading.repository.ProcessedCaseRepository;
import de.tho.reloading.repository.RifleRepository;
import de.tho.reloading.repository.StatisticsRepository;
import de.tho.reloading.service.ProcessedCaseService;
import de.tho.reloading.user.CurrentUser;
import de.tho.reloading.utility.Calibration;
import de.tho.reloading.utility.CaseStep;
import de.tho.reloading.utility.LengthUnit;
import de.tho.reloading.utility.NumberSeries;
import de.tho.reloading.utility.ShortCode;
import de.tho.reloading.utility.WeightUnit;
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
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * User data: a batch of cases of one lot that are prepared the same way. A user only sees and changes their own
 * batches, and a batch can only point to a casing lot, a rifle and a cartridge batch of the same user; the ids from the form
 * are looked up with the owner, and the database enforces it again with its foreign keys.
 * <p>
 * Preparing cases takes several sittings. A batch is in progress until it gets a day of completion; until then
 * the working steps done so far are ticked off with their dates. Only completed batches can be loaded.
 * A batch can be started from a cartridge batch: those are its fired cases, collected for the next round.
 * Cases that are not sized over their full length belong to the rifle they were fired from, so they need one.
 * <p>
 * Batches keep growing, so the list is paged in the database.
 * <p>
 * The database stores SI units. The form always sends millimeters (see static/js/length-field.js) and the case
 * capacity as a series of measurements in grains of water; the capacity of the batch is their median.
 */
@Slf4j
@Controller
@RequestMapping("/processed-cases")
public class ProcessedCaseController {

    private static final String PATH = "/processed-cases";
    // in the format of the user, see DateFormats
    private static final DateFormats.Formatter DATE = DateFormats.DATE;
    // values of the filter of the list
    private static final String OPEN = "open";
    private static final String DONE = "done";
    // newest first; the id is a UUIDv7 and so keeps the order of creation within a day
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("processedOn"), Sort.Order.desc("id"));
    // more water than the biggest case holds, in grains
    private static final BigDecimal MAX_CAPACITY_GRAINS = new BigDecimal("1000");

    private final Connections connections;
    private final ProcessedCaseRepository repository;
    private final ProcessedCaseService service;
    private final StatisticsRepository statistics;
    private final CasingLotRepository casingLotRepository;
    private final CaseCapacitySeriesRepository capacitySeriesRepository;
    private final CasingRepository casingRepository;
    private final CasingProducts casingProducts;
    private final RifleRepository rifleRepository;
    private final CartridgeBatchRepository batchRepository;
    private final LoadRepository recipes;
    private final MasterDataLookup lookup;
    private final UserDataLookup userData;
    private final CurrentUser currentUser;
    private final Access access;
    private final DieRepository dieRepository;
    private final DiePartRepository diePartRepository;

    private final TrashService trash;

    private final CaseSources caseSources;

    public ProcessedCaseController(ProcessedCaseRepository repository, ProcessedCaseService service,
                                   StatisticsRepository statistics,
                                   CasingLotRepository casingLotRepository,
                                   CaseCapacitySeriesRepository capacitySeriesRepository, CasingRepository casingRepository,
                                   RifleRepository rifleRepository, CartridgeBatchRepository batchRepository, LoadRepository recipes,
                                   MasterDataLookup lookup, UserDataLookup userData, CurrentUser currentUser, Access access,
                                   DieRepository dieRepository, DiePartRepository diePartRepository, Connections connections,
                                   CasingProducts casingProducts, TrashService trash, CaseSources caseSources) {
        this.caseSources = caseSources;
        this.trash = trash;
        this.casingProducts = casingProducts;
        this.connections = connections;
        this.dieRepository = dieRepository;
        this.diePartRepository = diePartRepository;
        this.capacitySeriesRepository = capacitySeriesRepository;
        this.repository = repository;
        this.service = service;
        this.statistics = statistics;
        this.casingLotRepository = casingLotRepository;
        this.casingRepository = casingRepository;
        this.rifleRepository = rifleRepository;
        this.batchRepository = batchRepository;
        this.recipes = recipes;
        this.lookup = lookup;
        this.userData = userData;
        this.currentUser = currentUser;
        this.access = access;
    }

    /** @param status "open" for batches in progress, "done" for completed ones, anything else for all */
    @GetMapping
    public String list(@RequestParam(required = false) String scope,
                       @RequestParam(required = false) String status,
                       @RequestParam(required = false) Integer page,
                       @RequestParam(required = false) Integer size,
                       ListQuery query,
                       Model model) {
        UUID owner = currentUser.id();
        boolean all = Access.ALL.equals(scope);
        String filter = OPEN.equals(status) || DONE.equals(status) ? status : null;
        // all of them, for the search and the sort (Listing)
        PageRequest request = PageRequest.of(0, Integer.MAX_VALUE, NEWEST_FIRST);
        List<ProcessedCase> batches;
        if (all) {
            batches = OPEN.equals(filter) ? repository.findByCompletedOnIsNull(request)
                    : DONE.equals(filter) ? repository.findByCompletedOnIsNotNull(request)
                    : repository.findAllBy(request);
        } else {
            batches = OPEN.equals(filter) ? repository.findByOwnerAndCompletedOnIsNull(owner, request)
                    : DONE.equals(filter) ? repository.findByOwnerAndCompletedOnIsNotNull(owner, request)
                    : repository.findByOwner(owner, request);
        }

        List<ProcessedCaseRow> rows = access.rows(batches, ProcessedCase::getOwner, ProcessedCase::getId,
                ProcessedCaseRow::id, this::rows);
        access.describe(model, all, batches, ProcessedCase::getId, ProcessedCase::getOwner);
        Map<String, Object> filters = Access.filters(all);
        filters.put("status", filter);
        model.addAttribute("page", Listing.rows(rows.stream().map(ProcessedCaseController::listRow).toList(), query,
                page, size, PATH, filters));
        model.addAttribute("columns", ListView.columns(ListView.Column.of("Code"), ListView.Column.of("Begonnen"),
                ListView.Column.of("Stand"), ListView.Column.of("Hülse"), ListView.Column.end("Anzahl"),
                ListView.Column.end("Verschossen")));
        model.addAttribute("status", filter);
        return "processed-cases/list";
    }

    /** The rows of batches of one owner; what they point to is looked up among the data of that owner. */
    private List<ProcessedCaseRow> rows(List<ProcessedCase> batches, AppUser user) {
        UUID owner = user.getId();
        Map<UUID, String> casings = casingNames();
        Map<UUID, CasingLot> lots = casingLotRepository.findByOwner(owner).stream()
                .collect(Collectors.toMap(CasingLot::getId, Function.identity()));
        Map<UUID, String> rifles = userData.rifles(user);
        // only the steps of this page
        Map<UUID, Map<CaseStep, LocalDate>> steps =
                service.steps(owner, batches.stream().map(ProcessedCase::getId).toList());
        return batches.stream()
                .map(batch -> {
                    CasingLot lot = lots.get(batch.getCasingLot());
                    return new ProcessedCaseRow(
                            batch.getId(),
                            ShortCode.Kind.CASES.format(batch.getCode()),
                            DATE.format(batch.getProcessedOn()),
                            casingName(casings, lot),
                            lot.describe(),
                            batch.getQuantity(),
                            batch.getTimesFired(),
                            batch.getFiredFrom() == null ? "" : rifles.get(batch.getFiredFrom()),
                            batch.getCompletedOn() != null,
                            batch.getCompletedOn() == null ? "" : DATE.format(batch.getCompletedOn()),
                            lastStep(steps.getOrDefault(batch.getId(), Map.of())));
                })
                .toList();
    }

    /**
     * @param batch optional: the cartridge batches whose fired cases are collected. The new case batch starts with
     *              the casing lot of the first, their rifle, one more firing and the case capacity of the case
     *              batch before. The number of cases stays open: not every case comes back.
     * @param load  optional: the same for the cartridge batches of this load, those whose cases are not collected
     *              yet
     */
    @GetMapping("/new")
    public String create(@RequestParam(required = false) List<UUID> batch, @RequestParam(required = false) UUID load,
                         Model model) {
        AppUser user = currentUser.get();
        UUID owner = user.getId();
        ProcessedCaseForm form = new ProcessedCaseForm();
        form.setCompletedOn(LocalDate.now());
        // an id of another user is ignored
        List<CartridgeBatch> fired = new ArrayList<>();
        if (batch != null) {
            batch.stream().distinct().forEach(id -> batchRepository.findByIdAndOwner(id, owner).ifPresent(fired::add));
        }
        if (load != null) {
            List<CartridgeBatch> ofLoad = batchRepository.findByOwnerAndLoad(owner, load);
            List<CartridgeBatch> open = ofLoad.stream()
                    .filter(candidate -> repository.countByOwnerAndSourceBatch(owner, candidate.getId()) == 0).toList();
            (open.isEmpty() ? ofLoad : open).stream()
                    .filter(candidate -> fired.stream().noneMatch(chosen -> chosen.getId().equals(candidate.getId())))
                    .forEach(fired::add);
        }
        if (!fired.isEmpty()) {
            CartridgeBatch first = fired.getFirst();
            repository.findByIdAndOwner(first.getProcessedCase(), owner).ifPresent(before -> {
                form.setSourceBatches(fired.stream().map(CartridgeBatch::getId).toList());
                form.setCasingLot(before.getCasingLot());
                // how many cases came back is counted at the bench: left open here and on the slip
                // the cases fired most often count
                form.setTimesFired(fired.stream()
                        .map(cartridges -> repository.findByIdAndOwner(cartridges.getProcessedCase(), owner)
                                .map(ProcessedCase::getTimesFired).orElse(0))
                        .max(Comparator.naturalOrder()).orElse(0) + 1);
                // the rifle only if all were loaded for the same one
                form.setFiredFrom(fired.stream().map(CartridgeBatch::getRifle).distinct().count() == 1
                        ? first.getRifle() : null);
                // same cases, so the capacity of the batch before is a good start: its median becomes
                // the first measurement of the new batch, and it can be changed
                BigDecimal capacity = statistics.caseCapacity(owner, before.getId());
                if (capacity != null) {
                    form.setWaterCapacities(grains(List.of(capacity)));
                }
            });
        }
        return form(form, null, Map.of(), user, model);
    }

    /**
     * Collects the fired cases of cartridge batches into a case batch that is there already, instead of starting
     * a new one: the choice the form for a new batch offers, see {@link CaseSources#openChoicesFor}.
     *
     * @param cases the case batch to collect into
     * @param batch the cartridge batches whose cases are collected
     */
    @PostMapping("/collect")
    public String collectInto(@RequestParam(required = false) UUID cases,
                              @RequestParam(required = false) List<UUID> batch, RedirectAttributes redirect) {
        AppUser user = currentUser.get();
        List<UUID> fired = batch == null ? List.of() : batch.stream().distinct().toList();
        ProcessedCase collected = cases == null ? null : repository.findByIdAndOwner(cases, user.getId()).orElse(null);
        String back = "redirect:" + PATH + "/new" + (fired.isEmpty() ? "" : "?batch="
                + fired.stream().map(UUID::toString).collect(Collectors.joining("&batch=")));
        if (collected == null || fired.isEmpty()) {
            redirect.addFlashAttribute("error", "Bitte eine Hülsencharge wählen.");
            return back;
        }
        List<CartridgeBatch> sources = fired.stream()
                .flatMap(source -> batchRepository.findByIdAndOwner(source, user.getId()).stream()).toList();
        // only into what the form offered: a batch in the works, of the caliber of the cartridges
        if (sources.size() == fired.size() && !caseSources.openChoicesFor(sources, user).containsKey(collected.getId())) {
            redirect.addFlashAttribute("error", "In diese Hülsencharge lässt sich nicht sammeln: Sie ist abgeschlossen, "
                    + "noch nicht verschossen oder hat ein anderes Kaliber.");
            return back;
        }
        // all or none: the same checks as for a single link, see addSource
        for (UUID source : fired) {
            String refusal = caseSources.refusal(user.getId(), caseSources.caliberOf(collected), source);
            if (refusal == null && batchRepository.findByIdAndOwner(source, user.getId()).orElseThrow()
                    .getProcessedCase().equals(collected.getId())) {
                refusal = "Diese Patronen sind in die Hülsen dieser Charge geladen. Gesammelt werden sie in eine "
                        + "andere Hülsencharge.";
            }
            if (refusal != null) {
                redirect.addFlashAttribute("error", refusal);
                return back;
            }
        }
        fired.forEach(source -> caseSources.link(user.getId(), collected.getId(), source));
        redirect.addFlashAttribute("success", "Die Hülsen sind in " + ShortCode.Kind.CASES.format(collected.getCode())
                + " gesammelt. Anzahl und Schusszahl der Charge bitte bei Bedarf anpassen.");
        warn(caseSources.warnings(collected, user), redirect);
        return "redirect:" + PATH + "/" + collected.getId() + "/edit#sources";
    }

    /** Warnings as a flash message, see fragments/layout :: messages. */
    private static void warn(List<String> warnings, RedirectAttributes redirect) {
        if (!warnings.isEmpty()) {
            redirect.addFlashAttribute("warning", String.join(" ", warnings));
        }
    }

    /** The fired cases of a cartridge batch are part of the case batch as well; possible at any time. */
    @PostMapping("/{id}/sources")
    public String addSource(@PathVariable UUID id, @RequestParam(required = false) UUID batch,
                            RedirectAttributes redirect) {
        AppUser user = access.changing(ownerOf(id));
        ProcessedCase collected = find(id, user);
        String refusal = batch == null ? "Bitte eine Patronencharge wählen."
                : caseSources.refusal(user.getId(), caseSources.caliberOf(collected), batch);
        if (refusal != null) {
            redirect.addFlashAttribute("error", refusal);
        } else if (batchRepository.findByIdAndOwner(batch, user.getId()).orElseThrow().getProcessedCase().equals(id)) {
            redirect.addFlashAttribute("error", "Diese Patronen sind in die Hülsen dieser Charge geladen. Gesammelt "
                    + "werden sie in eine neue Hülsencharge.");
        } else {
            caseSources.link(user.getId(), id, batch);
            redirect.addFlashAttribute("success", "Die Patronencharge ist verknüpft.");
            warn(caseSources.warnings(collected, user), redirect);
        }
        return "redirect:" + PATH + "/" + id + "/edit#sources";
    }

    @PostMapping("/{id}/sources/{batch}/delete")
    public String removeSource(@PathVariable UUID id, @PathVariable UUID batch, RedirectAttributes redirect) {
        AppUser user = access.changing(ownerOf(id));
        find(id, user);
        if (caseSources.unlink(user.getId(), id, batch)) {
            redirect.addFlashAttribute("success", "Die Verknüpfung mit der Patronencharge ist gelöst.");
        }
        return "redirect:" + PATH + "/" + id + "/edit#sources";
    }

    /** Takes back the links to all steps of a ladder at once, see {@link CaseSources.LadderSources}. */
    @PostMapping("/{id}/sources/ladder/{ladder}/delete")
    public String removeLadder(@PathVariable UUID id, @PathVariable UUID ladder, RedirectAttributes redirect) {
        AppUser user = access.changing(ownerOf(id));
        if (caseSources.unlinkLadder(find(id, user), ladder) > 0) {
            redirect.addFlashAttribute("success", "Die Verknüpfung mit der Ladeleiter ist gelöst.");
        }
        return "redirect:" + PATH + "/" + id + "/edit#sources";
    }

    @GetMapping("/{id}/edit")
    public String edit(@PathVariable UUID id, Model model) {
        AppUser user = access.viewing(ownerOf(id), model);
        ProcessedCase batch = find(id, user);
        ProcessedCaseForm form = new ProcessedCaseForm();
        form.setCasingLot(batch.getCasingLot());
        form.setQuantity(batch.getQuantity());
        form.setTimesFired(batch.getTimesFired());
        form.setFiredFrom(batch.getFiredFrom());
        form.setCaseLength(LengthUnit.MILLIMETER.fromSi(batch.getCaseLength()));
        form.setSizingDie(batch.getSizingDie());
        form.setBushing(batch.getBushing());
        form.setExpanderDie(batch.getExpanderDie());
        form.setMandrel(batch.getMandrel());
        // the day it was completed; for one in progress the day it would be completed if it was now
        form.setCompletedOn(batch.getCompletedOn() != null ? batch.getCompletedOn() : LocalDate.now());
        return form(form, id, service.steps(user.getId(), id), user, model);
    }

    @PostMapping
    public String saveNew(@Valid @ModelAttribute("form") ProcessedCaseForm form, BindingResult result, Model model,
                          RedirectAttributes redirect) {
        return save(new ProcessedCase(), null, currentUser.get(), form, result, model, redirect);
    }

    @PostMapping("/{id}")
    public String saveExisting(@PathVariable UUID id, @Valid @ModelAttribute("form") ProcessedCaseForm form,
                               BindingResult result, Model model, RedirectAttributes redirect) {
        AppUser user = access.changing(ownerOf(id), model);
        return save(find(id, user), id, user, form, result, model, redirect);
    }

    /**
     * Corrects the day a completed batch was completed, also once cartridges were loaded from it: the day tells
     * nothing about the cases themselves.
     */
    @PostMapping("/{id}/completed-on")
    public String completedOn(@PathVariable UUID id,
                              @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                              LocalDate completedOn,
                              RedirectAttributes redirect) {
        AppUser user = access.changing(ownerOf(id));
        ProcessedCase batch = find(id, user);
        String back = "redirect:" + PATH + "/" + id + "/edit";
        if (batch.getCompletedOn() == null) {
            redirect.addFlashAttribute("error", "Die Charge ist noch in Bearbeitung.");
            return back;
        }
        if (completedOn == null) {
            redirect.addFlashAttribute("error", "Bitte das Datum angeben, an dem die Charge fertig wurde.");
            return back;
        }
        org.springframework.validation.MapBindingResult errors =
                new org.springframework.validation.MapBindingResult(new java.util.HashMap<>(), "form");
        LocalDate lastStep = service.steps(user.getId(), id).values().stream().max(Comparator.naturalOrder()).orElse(null);
        if (lastStep != null && lastStep.isAfter(completedOn)) {
            errors.reject("stepAfterCompletion", "Ein Arbeitsschritt liegt nach diesem Tag (" + DATE.format(lastStep) + ").");
        }
        completedOnRules(completedOn, batch.getProcessedOn(), errors);
        if (errors.hasErrors()) {
            redirect.addFlashAttribute("error", errors.getAllErrors().getFirst().getDefaultMessage());
            return back;
        }
        batch.setCompletedOn(completedOn);
        repository.save(batch);
        redirect.addFlashAttribute("success", "Die Charge ist jetzt fertig seit " + DATE.format(completedOn) + ".");
        return back;
    }

    /** The day of completion is not in the future and not before the batch was begun. */
    private static void completedOnRules(LocalDate completedOn, LocalDate processedOn,
                                         org.springframework.validation.Errors result) {
        if (completedOn.isAfter(LocalDate.now())) {
            result.rejectValue("completedOn", "future",
                    "Das Fertigstellungsdatum liegt in der Zukunft.");
        } else if (processedOn != null && completedOn.isBefore(processedOn)) {
            result.rejectValue("completedOn", "beforeBegin",
                    "Die Charge kann nicht fertig sein, bevor sie begonnen wurde (" + DATE.format(processedOn) + ").");
        }
    }

    /** Back to work: a completed batch nobody has loaded from yet is in progress again. */
    @PostMapping("/{id}/reopen")
    public String reopen(@PathVariable UUID id, RedirectAttributes redirect) {
        AppUser user = access.changing(ownerOf(id));
        ProcessedCase batch = find(id, user);
        if (loaded(id, user.getId())) {
            redirect.addFlashAttribute("error", "Die Charge ist schon geladen und bleibt fertig.");
        } else if (batch.getCompletedOn() != null) {
            batch.setCompletedOn(null);
            repository.save(batch);
            redirect.addFlashAttribute("success", "Die Hülsencharge ist wieder in Bearbeitung.");
        }
        return "redirect:" + PATH + "/" + id + "/edit";
    }

    @PostMapping("/{id}/delete")
    public String delete(@PathVariable UUID id, RedirectAttributes redirect) {
        ProcessedCase batch = find(id, access.changing(ownerOf(id)));
        try {
            trash.discard(new TrashService.Ref(TrashService.Kind.PROCESSED_CASE, batch.getId()), batch.getOwner());
            redirect.addFlashAttribute("success", "Die Hülsencharge liegt jetzt im Papierkorb.");
        } catch (DataIntegrityViolationException e) {
            redirect.addFlashAttribute("error",
                    "Die Hülsencharge wird noch verwendet und kann nicht gelöscht werden.");
        }
        return "redirect:" + PATH;
    }

    private String save(ProcessedCase batch, UUID id, AppUser user, ProcessedCaseForm form, BindingResult result,
                        Model model, RedirectAttributes redirect) {
        // what was loaded from the batch tells of the cases as they were
        if (id != null && loaded(id, user.getId())) {
            result.reject("loaded", "Die Charge ist schon geladen. Damit sich das zurückverfolgen lässt, bleibt sie, wie sie ist.");
        }
        // loads and ladders made of the batch take their casing from its lot
        if (id != null && form.getCasingLot() != null && !form.getCasingLot().equals(batch.getCasingLot())
                && recipes.countRecipesMadeOf(user.getId(), id) > 0) {
            result.rejectValue("casingLot", "inRecipe", "Aus dieser Hülsencharge sind Ladungen oder Ladeleitern gemacht. "
                    + "Das Hülsen-Los bleibt deshalb, wie es ist.");
        }
        Map<CaseStep, LocalDate> steps = steps(form);
        // a new batch can come with its first series of measurements; the series of an existing one are changed below it
        List<BigDecimal> capacities = id == null ? capacities(form, result) : List.of();
        Dies dies = validate(form, batch, id, user, result);
        // begun on the day of the earliest step; without steps the day it was begun stays, a new batch today
        LocalDate processedOn = steps.values().stream().min(Comparator.naturalOrder())
                .orElse(batch.getProcessedOn() != null ? batch.getProcessedOn() : LocalDate.now());
        // completed when it is reported so, and it stays completed until it is reopened. The day can be typed in, e.g.
        // when the steps are entered later; without one it is today, or for a completed batch the day it has
        LocalDate completedOn = batch.getCompletedOn() == null && !form.isComplete() ? null
                : form.getCompletedOn() != null ? form.getCompletedOn()
                : batch.getCompletedOn() != null ? batch.getCompletedOn() : LocalDate.now();
        if (completedOn != null) {
            completion(form, steps, completedOn, result);
            completedOnRules(completedOn, processedOn, result);
        }
        if (!result.hasErrors()) {
            // the owner comes from the login, never from the request
            batch.setOwner(user.getId());
            batch.setCasingLot(form.getCasingLot());
            batch.setQuantity(form.getQuantity());
            batch.setProcessedOn(processedOn);
            batch.setCompletedOn(completedOn);
            batch.setTimesFired(form.getTimesFired());
            batch.setFiredFrom(form.getFiredFrom());
            batch.setCaseLength(LengthUnit.MILLIMETER.toSi(form.getCaseLength()));
            batch.setCalibrationMethod(dies.calibration());
            batch.setSizingDie(form.getSizingDie());
            batch.setBushing(form.getBushing());
            batch.setExpanderDie(form.getExpanderDie());
            batch.setMandrel(form.getMandrel());
            try {
                ProcessedCase saved = service.save(batch, steps, capacities);
                if (id == null) {
                    // later they are linked and unlinked one by one, see addSource
                    form.getSourceBatches().stream().distinct()
                            .forEach(source -> caseSources.link(user.getId(), saved.getId(), source));
                }
                redirect.addFlashAttribute("success", completedOn == null
                        ? "Die Hülsencharge wurde gespeichert. Sie ist in Bearbeitung."
                        : "Die Hülsencharge wurde gespeichert. Sie ist fertig.");
                // saved all the same: the user decides, the page tells
                warn(caseSources.warnings(saved, user), redirect);
                return "redirect:" + PATH;
            } catch (DataIntegrityViolationException e) {
                // the checks above mirror the constraints of the table; this is the safety net
                log.warn("Case batch of user {} was rejected by the database: {}", user.getId(), e.getMessage());
                result.reject("invalid", "Die Hülsencharge konnte nicht gespeichert werden. Bitte die Angaben prüfen.");
            }
        }
        return form(form, id, steps, user, model);
    }

    /**
     * Rules that need more than one field, and the check that lot, rifle and cartridge batch belong to the user.
     *
     * @param id null for a new batch
     */
    private Dies validate(ProcessedCaseForm form, ProcessedCase batch, UUID id, AppUser user, BindingResult result) {
        UUID owner = user.getId();
        CasingLot lot = form.getCasingLot() == null ? null
                : casingLotRepository.findByIdAndOwner(form.getCasingLot(), owner).orElse(null);
        if (form.getCasingLot() != null && lot == null) {
            result.rejectValue("casingLot", "unknown", "Bitte ein Hülsen-Los aus der Liste wählen.");
        } else if (lot != null && lot.isUsedUp() && !lot.getId().equals(batch.getCasingLot())) {
            result.rejectValue("casingLot", "usedUp", RecipeChecks.USED_UP);
        }
        // the factory fired them once before they came to the bench
        if (lot != null && lot.isFactoryAmmunition() && form.getTimesFired() != null && form.getTimesFired() == 0) {
            result.rejectValue("timesFired", "factoryAmmunition",
                    "Hülsen aus Werksmunition sind mindestens 1 mal verschossen.");
        }
        UUID caliber = lot == null ? null : caliberOf(lot);
        Rifle rifle = form.getFiredFrom() == null ? null
                : rifleRepository.findByIdAndOwner(form.getFiredFrom(), owner).orElse(null);
        if (form.getFiredFrom() != null && rifle == null) {
            result.rejectValue("firedFrom", "unknown", "Bitte eine Waffe aus der Liste wählen.");
        } else if (rifle != null && caliber != null && !caliber.equals(rifle.getCaliber())) {
            // cases can only have been fired from a rifle of their caliber
            result.rejectValue("firedFrom", "wrongCaliber", "Die Waffe hat nicht das Kaliber der Hülsen.");
        }
        if (id == null) {
            for (UUID source : form.getSourceBatches()) {
                String refusal = caseSources.refusal(owner, caliber, source);
                if (refusal != null) {
                    result.reject("source", refusal);
                }
            }
        }
        Die sizing = die(form.getSizingDie(), DieKind.SIZING, "sizingDie", caliber, owner, result);
        Die expander = die(form.getExpanderDie(), DieKind.EXPANDER, "expanderDie", caliber, owner, result);
        // batches from before dies were data of their own keep what they had until a die is chosen
        Calibration calibration = sizing != null ? sizing.getCalibration()
                : form.getSizingDie() == null && batch.getSizingDie() == null ? batch.getCalibrationMethod() : null;
        // cases that are not sized over their full length fit one chamber only
        if (calibration != null && calibration != Calibration.FULL
                && form.getFiredFrom() == null) {
            result.rejectValue("firedFrom", "requiredForSizing",
                    "Teilkalibrierte Hülsen gehören zu einer Waffe. Bitte die Waffe wählen.");
        }
        if (form.getTimesFired() != null && form.getTimesFired() > 0 && form.getFiredFrom() == null) {
            result.rejectValue("firedFrom", "required",
                    "Bitte die Waffe wählen, aus der die Hülsen zuletzt verschossen wurden.");
        }
        DiePart bushing = part(form.getBushing(), DiePartKind.BUSHING, "bushing", owner, result);
        if (bushing != null) {
            // batches from before dies were data of their own may keep a bushing without die
            boolean kept = bushing.getId().equals(batch.getBushing()) && batch.getSizingDie() == null;
            if ((sizing == null || !sizing.isBushing()) && !kept) {
                result.rejectValue("bushing", "noBushingDie", "Ein Bushing gibt es nur mit einer Kalibriermatrize, die Bushings nimmt.");
            } else if (sizing != null && !sameMaker(sizing, bushing)) {
                result.rejectValue("bushing", "otherMaker", "Dieses Bushing ist von einem anderen Hersteller als die Matrize.");
            }
        }
        DiePart mandrel = part(form.getMandrel(), DiePartKind.MANDREL, "mandrel", owner, result);
        if (expander != null && form.getMandrel() == null) {
            result.rejectValue("mandrel", "required", "Bitte den Aufweitdorn wählen.");
        }
        if (mandrel != null) {
            // batches from before dies were data of their own may keep a mandrel without die
            boolean kept = mandrel.getId().equals(batch.getMandrel()) && batch.getExpanderDie() == null;
            if (expander == null && !kept) {
                result.rejectValue("mandrel", "noExpanderDie", "Ein Aufweitdorn gehört zu einer Dornmatrize.");
            } else if (expander != null && !sameMaker(expander, mandrel)) {
                result.rejectValue("mandrel", "otherMaker", "Dieser Aufweitdorn ist von einem anderen Hersteller als die Dornmatrize.");
            }
        }
        return new Dies(calibration);
    }

    /** What the dies of a batch make of it: its calibration method. */
    private record Dies(Calibration calibration) {
    }

    /** The bushing or mandrel of the user with this id, if it is of this kind; null for none. */
    private DiePart part(UUID id, DiePartKind kind, String field, UUID owner, BindingResult result) {
        if (id == null) {
            return null;
        }
        DiePart part = diePartRepository.findByIdAndOwner(id, owner).filter(found -> found.getKind() == kind).orElse(null);
        if (part == null) {
            result.rejectValue(field, "unknown", "Bitte einen " + kind.getLabel() + " aus der Liste wählen.");
        }
        return part;
    }

    /** Parts are made for the dies of their manufacturer; an unknown manufacturer fits any. */
    private static boolean sameMaker(Die die, DiePart part) {
        return die.getManufacturer() == null || part.getManufacturer() == null
                || die.getManufacturer().equals(part.getManufacturer());
    }

    /**
     * The die of the user with this id, if it is of this kind and fits the caliber; null for none.
     *
     * @param caliber of the cases; null if unknown, then any caliber is taken
     */
    private Die die(UUID id, DieKind kind, String field, UUID caliber, UUID owner, BindingResult result) {
        if (id == null) {
            return null;
        }
        Die die = dieRepository.findByIdAndOwner(id, owner).filter(found -> found.getKind() == kind).orElse(null);
        if (die == null) {
            result.rejectValue(field, "unknown", "Bitte eine " + kind.getLabel() + " aus der Liste wählen.");
        } else if (caliber != null && die.getCaliber() != null && !caliber.equals(die.getCaliber())) {
            result.rejectValue(field, "wrongCaliber", "Diese Matrize hat nicht das Kaliber der Hülsen.");
            return null;
        }
        return die;
    }

    private UUID caliberOf(CasingLot lot) {
        return casingProducts.caliberOf(lot);
    }

    /**
     * A batch is only ready for loading once every step that is not optional is done (for new cases neither
     * depriming nor sizing), before the day it was
     * completed, and its case length is known.
     */
    private static void completion(ProcessedCaseForm form, Map<CaseStep, LocalDate> steps, LocalDate completedOn,
                                   BindingResult result) {
        List<String> missing = new ArrayList<>();
        for (CaseStep step : CaseStep.values()) {
            // without a number of shots the cases count as fired: then everything is asked for
            if (!step.isOptionalFor(form.getTimesFired() == null ? 1 : form.getTimesFired()) && !steps.containsKey(step)) {
                missing.add(step.getLabel());
            }
        }
        if (!missing.isEmpty()) {
            result.reject("stepsMissing", "Zum Fertigmelden fehlt noch das Datum für: " + String.join(", ", missing) + ".");
        }
        if (steps.values().stream().anyMatch(doneOn -> doneOn.isAfter(completedOn))) {
            result.reject("stepAfterCompletion", "Ein Arbeitsschritt liegt nach dem Tag, an dem die Charge fertig "
                    + "gemeldet wurde (" + DATE.format(completedOn) + ").");
        }
        if (form.getCaseLength() == null) {
            result.rejectValue("caseLength", "required", "Eine fertige Charge braucht die Hülsenlänge.");
        }
    }

    /**
     * The measurements of the case capacity from the text field, in kilograms of water.
     * What can't be read is reported on the field; then the result is empty.
     */
    private static List<BigDecimal> capacities(ProcessedCaseForm form, BindingResult result) {
        try {
            return grains(form.getWaterCapacities());
        } catch (IllegalArgumentException e) {
            result.rejectValue("waterCapacities", "invalid", e.getMessage());
            return List.of();
        }
    }

    /**
     * Measurements of the case capacity typed in grains of water, in kilograms of water.
     *
     * @throws IllegalArgumentException with the message for the user if a value is no measurement
     */
    private static List<BigDecimal> grains(String text) {
        List<BigDecimal> grains;
        try {
            grains = NumberSeries.parse(text);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(e.getMessage().isEmpty()
                    ? "Das sind zu viele Messwerte. Höchstens " + NumberSeries.MAX_VALUES + "."
                    : "Kein Messwert: " + e.getMessage() + ". Zahlen mit Leerzeichen oder Zeilenumbruch trennen.");
        }
        if (grains.stream().anyMatch(value -> value.signum() <= 0 || value.compareTo(MAX_CAPACITY_GRAINS) > 0)) {
            throw new IllegalArgumentException(
                    "Jeder Messwert muss größer als 0 und höchstens " + MAX_CAPACITY_GRAINS + " gr sein.");
        }
        return grains.stream().map(WeightUnit.GRAIN::toSi).toList();
    }

    /** Kilograms of water to the text of the field: grains, one measurement per line. */
    private static String grains(List<BigDecimal> capacities) {
        return NumberSeries.format(capacities.stream().map(WeightUnit.GRAIN::fromSi).toList());
    }

    // ---- series of measurements of the case capacity of an existing batch

    @PostMapping("/{id}/capacities")
    public String addCapacitySeries(@PathVariable UUID id, @RequestParam(required = false) String values,
                                    RedirectAttributes redirect) {
        ProcessedCase batch = changeableSeries(id, redirect);
        if (batch != null) {
            try {
                List<BigDecimal> capacities = grains(values);
                if (capacities.isEmpty()) {
                    throw new IllegalArgumentException("Bitte mindestens einen Messwert eintragen.");
                }
                service.addCapacitySeries(batch.getOwner(), id, LocalDate.now(), capacities);
                redirect.addFlashAttribute("seriesOpen", "section");
            } catch (IllegalArgumentException e) {
                seriesError(redirect, "new", e.getMessage(), values);
            }
        }
        return "redirect:" + PATH + "/" + id + "/edit#measurements";
    }

    @PostMapping("/{id}/capacities/{series}")
    public String replaceCapacitySeries(@PathVariable UUID id, @PathVariable UUID series,
                                        @RequestParam(required = false) String values, RedirectAttributes redirect) {
        ProcessedCase batch = changeableSeries(id, redirect);
        if (batch != null) {
            CaseCapacitySeries found = capacitySeries(batch, series);
            try {
                List<BigDecimal> capacities = grains(values);
                if (capacities.isEmpty()) {
                    service.deleteCapacitySeries(found);
                } else {
                    service.replaceCapacitySeries(found, capacities);
                }
                redirect.addFlashAttribute("seriesOpen", "section");
            } catch (IllegalArgumentException e) {
                seriesError(redirect, series.toString(), e.getMessage(), values);
            }
        }
        return "redirect:" + PATH + "/" + id + "/edit#measurements";
    }

    @PostMapping("/{id}/capacities/{series}/delete")
    public String deleteCapacitySeries(@PathVariable UUID id, @PathVariable UUID series, RedirectAttributes redirect) {
        ProcessedCase batch = changeableSeries(id, redirect);
        if (batch != null) {
            service.deleteCapacitySeries(capacitySeries(batch, series));
            redirect.addFlashAttribute("seriesOpen", "section");
        }
        return "redirect:" + PATH + "/" + id + "/edit#measurements";
    }

    /** The batch if its series may be changed by the current user; null, with a message, if it is loaded. */
    private ProcessedCase changeableSeries(UUID id, RedirectAttributes redirect) {
        AppUser user = access.changing(ownerOf(id));
        ProcessedCase batch = find(id, user);
        if (loaded(id, batch.getOwner())) {
            redirect.addFlashAttribute("seriesError",
                    "Die Charge ist schon geladen. Damit sich das zurückverfolgen lässt, bleibt ihr Hülsenvolumen, wie es ist.");
            redirect.addFlashAttribute("seriesOpen", "section");
            return null;
        }
        return batch;
    }

    private CaseCapacitySeries capacitySeries(ProcessedCase batch, UUID series) {
        return capacitySeriesRepository.findByIdAndOwner(series, batch.getOwner())
                .filter(found -> found.getProcessedCase().equals(batch.getId()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private static void seriesError(RedirectAttributes redirect, String open, String message, String values) {
        redirect.addFlashAttribute("seriesError", message);
        redirect.addFlashAttribute("seriesOpen", open);
        redirect.addFlashAttribute("seriesValues", List.of(values == null ? "" : values));
    }

    /** The series of the batch for fragments/series.html, in grains of water. */
    private SeriesSection capacitySection(UUID id, AppUser user, boolean editable) {
        UUID owner = find(id, user).getOwner();
        List<ProcessedCaseService.Series> all = service.capacitySeries(owner, id);
        List<SeriesSection.Series> views = all.stream()
                .map(series -> {
                    // to edit with every digit as stored, to read with two decimal places
                    List<String> values = series.values().stream()
                            .map(value -> plain(WeightUnit.GRAIN.fromSi(value))).toList();
                    List<String> shown = series.values().stream()
                            .map(value -> Measures.weight(value, WeightUnit.GRAIN)).toList();
                    String path = PATH + "/" + id + "/capacities/" + series.id();
                    return new SeriesSection.Series(series.id(), DATE.format(series.createdOn()), values.size(),
                            water(series.values()), List.of(String.join("\n", values)),
                            SeriesSection.rows(List.of(shown)), path, path + "/delete");
                })
                .toList();
        List<BigDecimal> every = all.stream().flatMap(series -> series.values().stream()).toList();
        return new SeriesSection("Hülsenvolumen", SeriesSection.summary(all.size(), every.size(), water(every)),
                "Je Messreihe das Gewicht des Wassers, das eine abgefeuerte Hülse bis zum Rand fasst, in Grain. "
                        + "Als Hülsenvolumen der Charge gilt der Median über alle Messreihen.",
                List.of(new SeriesSection.Column("values", "Wasser (gr)")), views, PATH + "/" + id + "/capacities",
                editable);
    }

    /** The median of capacities in kilograms of water as grains, e.g. "52.50 gr H₂O"; null without any. */
    private String water(List<BigDecimal> capacities) {
        if (capacities.isEmpty()) {
            return null;
        }
        return Measures.weight(statistics.median(capacities), WeightUnit.GRAIN) + " gr H₂O";
    }

    /** e.g. "52.5": three decimal places at most, no trailing zeros. */
    private static String plain(BigDecimal value) {
        BigDecimal rounded = value.setScale(3, java.math.RoundingMode.HALF_UP).stripTrailingZeros();
        return (rounded.scale() < 0 ? rounded.setScale(0) : rounded).toPlainString();
    }

    /** The steps of the form that have a date. Entries without a step, e.g. from a tampered request, are dropped. */
    private static Map<CaseStep, LocalDate> steps(ProcessedCaseForm form) {
        Map<CaseStep, LocalDate> steps = new EnumMap<>(CaseStep.class);
        for (StepForm step : form.getSteps()) {
            if (step != null && step.getStep() != null && step.getDoneOn() != null) {
                steps.put(step.getStep(), step.getDoneOn());
            }
        }
        return steps;
    }

    /**
     * @param id    null for a new batch
     * @param steps the steps that are done; the form gets one entry per step, in working order
     */
    /** Whether cartridges were loaded from this case batch of this owner. */
    private boolean loaded(UUID id, UUID owner) {
        return !batchRepository.findByOwnerAndProcessedCase(owner, id).isEmpty();
    }

    private String form(ProcessedCaseForm form, UUID id, Map<CaseStep, LocalDate> steps, AppUser user, Model model) {
        List<StepForm> all = new ArrayList<>();
        for (CaseStep step : CaseStep.values()) {
            all.add(new StepForm(step, steps.get(step)));
        }
        form.setSteps(all);

        model.addAttribute("form", form);
        ProcessedCase stored = id == null ? null : find(id, user);
        // derived, see save
        model.addAttribute("processedOn", stored == null ? null : DATE.format(stored.getProcessedOn()));
        model.addAttribute("completedOn", stored == null || stored.getCompletedOn() == null ? null
                : DATE.format(stored.getCompletedOn()));
        model.addAttribute("completedOnAction", stored == null || stored.getCompletedOn() == null ? null
                : PATH + "/" + id + "/completed-on");
        model.addAttribute("completedOnValue", stored == null ? null : stored.getCompletedOn());
        model.addAttribute("reopenAction", stored == null || stored.getCompletedOn() == null ? null
                : PATH + "/" + id + "/reopen");
        model.addAttribute("locked", id != null && loaded(id, user.getId()));
        model.addAttribute("lotGroups", lotGroups(user, form.getCasingLot()));
        // for these the form starts at "fired once", see static/js/factory-lot.js
        model.addAttribute("factoryLots", casingLotRepository.findByOwner(user.getId()).stream()
                .filter(CasingLot::isFactoryAmmunition).map(CasingLot::getId).collect(Collectors.toSet()));
        model.addAttribute("rifles", userData.rifles(user));
        // the dies of the caliber of the cases, as far as the lot is known
        UUID caliber = form.getCasingLot() == null ? null : casingLotRepository.findByIdAndOwner(form.getCasingLot(), user.getId())
                .map(this::caliberOf).orElse(null);
        model.addAttribute("sizingDies", userData.dies(user, DieKind.SIZING, caliber, form.getSizingDie()));
        model.addAttribute("expanderDies", userData.dies(user, DieKind.EXPANDER, caliber, form.getExpanderDie()));
        model.addAttribute("bushings", userData.dieParts(user, DiePartKind.BUSHING));
        model.addAttribute("mandrels", userData.dieParts(user, DiePartKind.MANDREL));
        // only the parts of the maker of the chosen die are offered, see static/js/die-part-maker.js
        model.addAttribute("makers", userData.dieMakers(user));
        // the bushing is asked for only with a die that takes one, see static/js/die-part-maker.js
        model.addAttribute("bushingDies", userData.bushingDies(user));
        model.addAttribute("legacyCalibration", stored != null && stored.getSizingDie() == null
                && stored.getCalibrationMethod() != null ? stored.getCalibrationMethod().getLabel() : null);
        // a new batch: what the form holds; later the links, with what else could be linked
        List<CartridgeBatch> sources = stored != null ? caseSources.of(stored)
                : form.getSourceBatches().stream()
                .flatMap(source -> batchRepository.findByIdAndOwner(source, user.getId()).stream()).toList();
        Map<UUID, String> sourceNames = new LinkedHashMap<>();
        sources.forEach(source -> sourceNames.put(source.getId(), caseSources.name(source, user)));
        model.addAttribute("sources", sourceNames);
        model.addAttribute("sourceChoices", stored == null ? Map.of() : caseSources.choicesFor(stored, user));
        model.addAttribute("sourcesAction", id == null ? null : PATH + "/" + id + "/sources");
        // on its page: one line per batch, the steps of a ladder together, see CaseSources.Collected
        model.addAttribute("collected", stored == null ? null : caseSources.collected(stored, user));
        // a new batch of collected cases: they can go into a batch that is in the works already instead
        model.addAttribute("collectInto", stored == null ? caseSources.openChoicesFor(sources, user) : Map.of());
        // several rifles, or several makes or lots of cases; see CaseSources.warnings
        model.addAttribute("sourceWarnings", stored != null ? caseSources.warnings(stored, user)
                : caseSources.warnings(form.getCasingLot(), form.getFiredFrom(), null, sources, user));
        model.addAttribute("capacityMedian", capacityMedian(form.getWaterCapacities()));
        if (id != null) {
            model.addAttribute("seriesSection", capacitySection(id, user,
                    !loaded(id, user.getId()) && !Boolean.TRUE.equals(model.getAttribute("readOnly"))));
        }
        model.addAttribute("action", id == null ? PATH : PATH + "/" + id);
        model.addAttribute("deleteAction", id == null ? null : PATH + "/" + id + "/delete");
        model.addAttribute("slipLink", id == null ? null : PATH + "/" + id + "/slip");
        model.addAttribute("code", id == null ? null : ShortCode.Kind.CASES.format(find(id, user).getCode()));
        model.addAttribute("links", id == null ? null : connections.ofProcessedCase(find(id, user), user));
        return "processed-cases/form";
    }

    /**
     * The median of the measurements in the text field, e.g. "52.50 gr H₂O (Median aus 5 Messungen)";
     * null if there are none or they can't be read.
     */
    private String capacityMedian(String text) {
        List<BigDecimal> grains;
        try {
            grains = NumberSeries.parse(text);
        } catch (IllegalArgumentException e) {
            return null;
        }
        if (grains.isEmpty()) {
            return null;
        }
        // the database calculates it, as it does for the stored measurements
        return Measures.fixed(statistics.median(grains)) + " gr H₂O (Median aus "
                + grains.size() + (grains.size() == 1 ? " Messung)" : " Messungen)");
    }

    /** What was done last, e.g. "Glühen am 12.11.2026"; of steps done on the same day the later one in working order. */
    private static String lastStep(Map<CaseStep, LocalDate> steps) {
        return steps.entrySet().stream()
                .max(Map.Entry.<CaseStep, LocalDate>comparingByValue().thenComparing(Map.Entry.comparingByKey()))
                .map(last -> last.getKey().getLabel() + " am " + DATE.format(last.getValue()))
                .orElse("");
    }

    /** The casing lots of the user for the select box: casing ("Lapua 6.5 Creedmoor") to its lots. */
    /** The casing lots for the select box, by casing; used up ones only if chosen. */
    private Map<String, List<ProductOption>> lotGroups(AppUser user, UUID chosen) {
        Map<UUID, String> casings = casingNames();
        return casingLotRepository.findByOwner(user.getId()).stream()
                .filter(lot -> !lot.isUsedUp() || lot.getId().equals(chosen))
                .map(lot -> new ProductOption(lot.getId(), casingName(casings, lot), lot.describe()))
                .sorted(Comparator.comparing(ProductOption::group, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(ProductOption::label, String.CASE_INSENSITIVE_ORDER))
                .collect(Collectors.groupingBy(ProductOption::group, LinkedHashMap::new, Collectors.toList()));
    }

    /** What the cases of the lot are, by {@link #casingNames} if it has a casing. */
    private String casingName(Map<UUID, String> casings, CasingLot lot) {
        return lot.getCasing() != null ? casings.get(lot.getCasing()) : casingProducts.describe(lot);
    }

    /** Casing id to "manufacturer caliber". */
    private Map<UUID, String> casingNames() {
        Map<UUID, String> manufacturers = lookup.manufacturerNames();
        Map<UUID, String> calibers = lookup.caliberNames();
        Map<UUID, String> names = new HashMap<>();
        casingRepository.findAll().forEach(casing -> names.put(casing.getId(),
                casing.describe(manufacturers.get(casing.getManufacturer()), calibers.get(casing.getCaliber()))));
        return names;
    }

    private ProcessedCase find(UUID id, AppUser user) {
        return repository.findByIdAndOwner(id, user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    /** Whose entry this is; 404 if there is none with this id. */
    private UUID ownerOf(UUID id) {
        return repository.findById(id).map(ProcessedCase::getOwner)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    /** A row of the list: what tells batches apart; length, trimming and sizing are on the batch. */
    private static ListView.Row listRow(ProcessedCaseRow row) {
        return ListView.Row.of(row.id(), List.of(
                        ListView.Action.open(PATH + "/" + row.id() + "/edit", "Charge " + row.code()),
                        ListView.Action.link("print", PATH + "/" + row.id() + "/slip", "Laufzettel drucken",
                                "Laufzettel " + row.code() + " drucken").inNewWindow()),
                ListView.Cell.code(row.code()).keepTogether(),
                ListView.Cell.of(row.processedOn()).keepTogether(),
                (row.finished() ? ListView.Cell.badge("fertig " + row.completedOn(), "success")
                        : ListView.Cell.badge("in Bearbeitung", "warning")).sub(row.finished() ? null : row.progress()),
                ListView.Cell.of(row.casing()).sub("Los " + row.lotNumber()),
                ListView.Cell.of(row.quantity()).number(),
                ListView.Cell.of(row.timesFired() + "×").number().sub(row.rifle()));
    }
}
