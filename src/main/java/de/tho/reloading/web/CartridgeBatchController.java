package de.tho.reloading.web;

import de.tho.reloading.entity.ProcessedCase;
import de.tho.reloading.service.TrashService;
import de.tho.reloading.entity.AppUser;
import de.tho.reloading.utility.DateFormats;
import de.tho.reloading.entity.BulletLot;
import de.tho.reloading.entity.CartridgeBatch;
import de.tho.reloading.entity.Load;
import de.tho.reloading.entity.PowderLot;
import de.tho.reloading.entity.PrimerLot;
import de.tho.reloading.repository.CommentThread;
import de.tho.reloading.repository.BulletLotRepository;
import de.tho.reloading.repository.CartridgeBatchRepository;
import de.tho.reloading.repository.LoadRepository;
import de.tho.reloading.repository.PowderLotRepository;
import de.tho.reloading.repository.PrimerLotRepository;
import de.tho.reloading.repository.ProcessedCaseRepository;
import de.tho.reloading.repository.RifleRepository;
import de.tho.reloading.user.CurrentUser;
import de.tho.reloading.repository.VelocitySeriesRepository;
import de.tho.reloading.utility.ShortCode;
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
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * User data: cartridges loaded in one go with one load (recipe). The batch says which case batch and which lots
 * of bullet, powder and primer went into them. A user only sees and changes their own batches, and everything a
 * batch points to must belong to the same user; the ids from the form are looked up with the owner, and the
 * database enforces it again with its foreign keys.
 * <p>
 * The load comes first and is fixed once the batch exists: it decides which case batches and lots fit, namely
 * those of the casing, bullet, powder and primer of the recipe. Only completed case batches can be loaded.
 * <p>
 * Cases that are not sized over their full length fit the chamber they were fired in. If the case batch is
 * sized like that, the rifle of the cartridge batch is the rifle the cases were fired from and can't be another.
 * <p>
 * Batches keep growing, so the list is paged in the database.
 */
@Slf4j
@Controller
@RequestMapping("/cartridge-batches")
public class CartridgeBatchController {

    private static final String PATH = "/cartridge-batches";
    // in the format of the user, see DateFormats
    private static final DateFormats.Formatter DATE = DateFormats.DATE;
    // newest first; the id is a UUIDv7 and so keeps the order of creation within a day
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("loadedOn"), Sort.Order.desc("id"));

    private final Connections connections;
    private final CartridgeBatchRepository repository;
    private final LoadRepository loadRepository;
    private final ProcessedCaseRepository processedCaseRepository;
    private final RecipeChecks checks;
    private final BulletLotRepository bulletLotRepository;
    private final PowderLotRepository powderLotRepository;
    private final PrimerLotRepository primerLotRepository;
    private final RifleRepository rifleRepository;
    private final VelocitySeriesRepository velocitySeriesRepository;
    private final UserDataLookup userData;
    private final CurrentUser currentUser;
    private final Access access;
    private final Comments comments;

    private final TrashService trash;

    private final CaseSources caseSources;

    public CartridgeBatchController(CartridgeBatchRepository repository, LoadRepository loadRepository,
                                    ProcessedCaseRepository processedCaseRepository,
                                    RecipeChecks checks, BulletLotRepository bulletLotRepository,
                                    PowderLotRepository powderLotRepository, PrimerLotRepository primerLotRepository,
                                    RifleRepository rifleRepository,
                                    VelocitySeriesRepository velocitySeriesRepository, UserDataLookup userData,
                                    CurrentUser currentUser, Access access,
                                    Comments comments, Connections connections, TrashService trash, CaseSources caseSources) {
        this.caseSources = caseSources;
        this.trash = trash;
        this.connections = connections;
        this.repository = repository;
        this.loadRepository = loadRepository;
        this.processedCaseRepository = processedCaseRepository;
        this.checks = checks;
        this.bulletLotRepository = bulletLotRepository;
        this.powderLotRepository = powderLotRepository;
        this.primerLotRepository = primerLotRepository;
        this.rifleRepository = rifleRepository;
        this.velocitySeriesRepository = velocitySeriesRepository;
        this.userData = userData;
        this.currentUser = currentUser;
        this.access = access;
        this.comments = comments;
    }

    @GetMapping
    public String list(@RequestParam(required = false) String scope,
                       @RequestParam(required = false) Integer page,
                       @RequestParam(required = false) Integer size,
                       ListQuery query,
                       Model model) {
        UUID owner = currentUser.id();
        boolean all = Access.ALL.equals(scope);
        // all of them, for the search and the sort (Listing); the batches of ladders are shown with their ladder
        PageRequest request = PageRequest.of(0, Integer.MAX_VALUE, NEWEST_FIRST);
        List<CartridgeBatch> batches = all ? repository.findAllByLadderIsNull(request)
                : repository.findByOwnerAndLadderIsNull(owner, request);

        List<CartridgeBatchRow> rows = access.rows(batches, CartridgeBatch::getOwner, CartridgeBatch::getId,
                CartridgeBatchRow::id, this::rows);
        access.describe(model, all, batches, CartridgeBatch::getId, CartridgeBatch::getOwner);
        model.addAttribute("page", Listing.rows(rows.stream().map(CartridgeBatchController::listRow).toList(), query,
                page, size, PATH, Access.filters(all)));
        model.addAttribute("columns", ListView.columns(ListView.Column.of("Code"), ListView.Column.of("Geladen"),
                ListView.Column.of("Ladung"), ListView.Column.end("Anzahl")));
        return "cartridge-batches/list";
    }

    /** The rows of batches of one owner; what they point to is looked up among the data of that owner. */
    private List<CartridgeBatchRow> rows(List<CartridgeBatch> batches, AppUser user) {
        UUID owner = user.getId();
        List<UUID> loadIds = batches.stream().map(CartridgeBatch::getLoad).distinct().toList();
        Map<UUID, String> loads = loadIds.isEmpty()
                ? Map.of()
                : userData.loads(user, loadRepository.findByOwnerAndIdIn(owner, loadIds));
        Map<UUID, String> bulletLots = bulletLotRepository.findByOwner(owner).stream()
                .collect(Collectors.toMap(BulletLot::getId, BulletLot::describe));
        Map<UUID, String> powderLots = powderLotRepository.findByOwner(owner).stream()
                .collect(Collectors.toMap(PowderLot::getId, PowderLot::getLotNumber));
        Map<UUID, String> primerLots = primerLotRepository.findByOwner(owner).stream()
                .collect(Collectors.toMap(PrimerLot::getId, PrimerLot::getLotNumber));
        Map<UUID, String> rifles = userData.rifles(user);

        return batches.stream()
                .map(batch -> new CartridgeBatchRow(
                        batch.getId(),
                        ShortCode.Kind.CARTRIDGES.format(batch.getCode()),
                        DATE.format(batch.getLoadedOn()),
                        loads.get(batch.getLoad()),
                        batch.getQuantity(),
                        "Geschoss " + bulletLots.get(batch.getBulletLot()) + ", Pulver "
                                + powderLots.get(batch.getPowderLot()) + ", Zündhütchen "
                                + primerLots.get(batch.getPrimerLot()),
                        batch.getRifle() == null ? "" : rifles.get(batch.getRifle())))
                .toList();
    }

    /** @param load the load to make cartridges of; without it, or with one of another user, the user picks one */
    @GetMapping("/new")
    public String create(@RequestParam(required = false) UUID load, Model model) {
        AppUser user = currentUser.get();
        // a step of a ladder has its batch already
        Optional<Load> recipe = load == null ? Optional.empty()
                : loadRepository.findByIdAndOwner(load, user.getId()).filter(found -> found.getLadder() == null);
        if (recipe.isEmpty()) {
            model.addAttribute("loads", userData.loads(user));
            return "cartridge-batches/choose";
        }
        CartridgeBatchForm form = new CartridgeBatchForm();
        form.setLoad(recipe.get().getId());
        fixLots(form, recipe.get());
        form.setLoadedOn(LocalDate.now());
        form.setRifle(recipe.get().getRifle());
        return form(form, null, recipe.get(), user, model);
    }

    @GetMapping("/{id}/edit")
    public String edit(@PathVariable UUID id, Model model) {
        AppUser user = access.viewing(ownerOf(id), model);
        CartridgeBatch batch = find(id, user);
        if (batch.getLadder() != null) {
            // a step is shown and changed with its ladder
            return "redirect:/ladders/" + batch.getLadder() + "/edit";
        }
        CartridgeBatchForm form = new CartridgeBatchForm();
        form.setLoad(batch.getLoad());
        form.setProcessedCase(batch.getProcessedCase());
        form.setBulletLot(batch.getBulletLot());
        form.setPowderLot(batch.getPowderLot());
        form.setPrimerLot(batch.getPrimerLot());
        form.setQuantity(batch.getQuantity());
        form.setLoadedOn(batch.getLoadedOn());
        form.setRifle(batch.getRifle());
        form.setSeatingDie(batch.getSeatingDie());
        form.setCrimpDie(batch.getCrimpDie());
        form.setSeatingStem(batch.getSeatingStem());
        return form(form, id, load(batch.getLoad(), user), user, model);
    }

    @PostMapping
    public String saveNew(@Valid @ModelAttribute("form") CartridgeBatchForm form, BindingResult result, Model model,
                          RedirectAttributes redirect) {
        AppUser user = currentUser.get();
        // without a load of the user there is nothing to show a form for; a load of somebody else is
        // "not found", like everything else that belongs to another user
        Load recipe = form.getLoad() == null ? null : loadRepository.findByIdAndOwner(form.getLoad(), user.getId())
                .filter(found -> found.getLadder() == null).orElse(null);
        if (recipe == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        return save(new CartridgeBatch(), null, recipe, user, form, result, model, redirect);
    }

    @PostMapping("/{id}")
    public String saveExisting(@PathVariable UUID id, @Valid @ModelAttribute("form") CartridgeBatchForm form,
                               BindingResult result, Model model, RedirectAttributes redirect) {
        AppUser user = access.changing(ownerOf(id), model);
        CartridgeBatch batch = own(find(id, user));
        // the load of a batch is fixed, whatever the request says
        form.setLoad(batch.getLoad());
        return save(batch, id, load(batch.getLoad(), user), user, form, result, model, redirect);
    }

    @PostMapping("/{id}/delete")
    public String delete(@PathVariable UUID id, RedirectAttributes redirect) {
        AppUser user = access.changing(ownerOf(id));
        CartridgeBatch batch = own(find(id, user));
        // the series belong to the batch; the foreign key refuses it as well
        if (velocitySeriesRepository.countByOwnerAndCartridgeBatch(user.getId(), batch.getId()) > 0) {
            redirect.addFlashAttribute("error", "Die Patronencharge hat Messreihen und kann nicht gelöscht werden. "
                    + "Lösche zuerst die Messreihen.");
            return "redirect:" + PATH + "/" + id + "/edit";
        }
        if (processedCaseRepository.countByOwnerAndSourceBatch(user.getId(), batch.getId()) > 0) {
            redirect.addFlashAttribute("error", "Die Hülsen der Patronencharge sind schon gesammelt, sie kann nicht "
                    + "gelöscht werden.");
            return "redirect:" + PATH + "/" + id + "/edit";
        }
        trash.discard(new TrashService.Ref(TrashService.Kind.CARTRIDGE_BATCH, batch.getId()), batch.getOwner());
        redirect.addFlashAttribute("success", "Die Patronencharge liegt jetzt im Papierkorb.");
        return "redirect:" + PATH;
    }

    private String save(CartridgeBatch batch, UUID id, Load recipe, AppUser user, CartridgeBatchForm form,
                        BindingResult result, Model model, RedirectAttributes redirect) {
        if (recipe.hasLots()) {
            // made of the lots of the load, whatever the request says; the page does not ask for them
            fixLots(form, recipe);
            BindingResult sent = result;
            result = new org.springframework.validation.BeanPropertyBindingResult(form, "form");
            for (org.springframework.validation.FieldError error : sent.getFieldErrors()) {
                if (!LOT_FIELDS.contains(error.getField())) {
                    result.addError(error);
                }
            }
            sent.getGlobalErrors().forEach(result::addError);
            model.addAttribute(BindingResult.MODEL_KEY_PREFIX + "form", result);
        }
        if (id != null && used(batch)) {
            result.reject("used", "Zu dieser Patronencharge gibt es Messreihen oder gesammelte Hülsen. Damit sich das "
                    + "zurückverfolgen lässt, bleibt sie, wie sie ist.");
        }
        validate(form, batch, recipe, user, result);
        if (!result.hasErrors()) {
            // the owner comes from the login, never from the request
            batch.setOwner(user.getId());
            batch.setLoad(recipe.getId());
            batch.setProcessedCase(form.getProcessedCase());
            batch.setBulletLot(form.getBulletLot());
            batch.setPowderLot(form.getPowderLot());
            batch.setPrimerLot(form.getPrimerLot());
            batch.setQuantity(form.getQuantity());
            batch.setLoadedOn(form.getLoadedOn());
            batch.setRifle(form.getRifle());
            batch.setSeatingDie(form.getSeatingDie());
            batch.setCrimpDie(form.getCrimpDie());
            batch.setSeatingStem(form.getSeatingStem());
            try {
                repository.save(batch);
                String hint = checks.stemHint(recipe, form.getSeatingStem(), user.getId());
                redirect.addFlashAttribute("success", "Die Patronencharge wurde gespeichert." + (hint == null ? "" : " " + hint));
                return "redirect:" + PATH;
            } catch (DataIntegrityViolationException e) {
                // the checks above mirror the constraints of the table; this is the safety net
                log.warn("Cartridge batch of user {} was rejected by the database: {}", user.getId(), e.getMessage());
                result.reject("invalid", "Die Patronencharge konnte nicht gespeichert werden. Bitte die Angaben prüfen.");
            }
        }
        return form(form, id, recipe, user, model);
    }

    /**
     * Everything the batch points to must belong to the user and fit the recipe; the case batch must be completed.
     * Sets the rifle of the form if the cases fix it.
     *
     * @param batch the batch as it is stored; a new one for a new batch
     */
    private void validate(CartridgeBatchForm form, CartridgeBatch batch, Load recipe, AppUser user,
                          BindingResult result) {
        UUID owner = user.getId();
        // the lots of a load made of lots are not fields of the page: what is wrong with them is said for all of it,
        // e.g. that one of them is used up by now
        org.springframework.validation.Errors lots = recipe.hasLots()
                ? new org.springframework.validation.MapBindingResult(new java.util.HashMap<>(), "lots") : result;
        UUID fixed = checks.lots(recipe, form.getProcessedCase(), form.getBulletLot(), form.getPowderLot(),
                form.getPrimerLot(), batch.getProcessedCase(), lotsOf(batch), owner, lots);
        if (lots != result) {
            RecipeChecks.asGlobal(lots, result);
        }
        checks.dies(recipe, form.getSeatingDie(), form.getCrimpDie(), form.getSeatingStem(), owner, result);
        if (form.getRifle() != null && rifleRepository.findByIdAndOwner(form.getRifle(), owner).isEmpty()) {
            result.rejectValue("rifle", "unknown", "Bitte eine Waffe aus der Liste wählen.");
        }
        if (fixed != null) {
            if (form.getRifle() == null) {
                form.setRifle(fixed);
            } else if (!fixed.equals(form.getRifle())) {
                result.rejectValue("rifle", "fixed", "Diese Hülsen sind teilkalibriert und gehören zu "
                        + userData.rifles(user).get(fixed) + ". Die Waffe lässt sich nicht ändern.");
            }
        }
    }

    /** @param id null for a new batch */
    /** Whether velocities were measured with the cartridges of the batch or its fired cases were collected. */
    private boolean used(CartridgeBatch batch) {
        return velocitySeriesRepository.countByOwnerAndCartridgeBatch(batch.getOwner(), batch.getId()) > 0
                || processedCaseRepository.countByOwnerAndSourceBatch(batch.getOwner(), batch.getId()) > 0;
    }

    /** The fired cases of the batch are part of this case batch as well; possible at any time. */
    @PostMapping("/{id}/collected")
    public String addCollected(@PathVariable UUID id, @RequestParam(required = false) UUID cases,
                               RedirectAttributes redirect) {
        AppUser user = access.changing(ownerOf(id));
        CartridgeBatch batch = find(id, user);
        ProcessedCase collected = cases == null ? null
                : processedCaseRepository.findByIdAndOwner(cases, user.getId()).orElse(null);
        if (collected == null) {
            redirect.addFlashAttribute("error", "Bitte eine Hülsencharge aus der Liste wählen.");
        } else if (collected.getId().equals(batch.getProcessedCase())) {
            redirect.addFlashAttribute("error", "In diese Hülsen sind die Patronen geladen. Gesammelt werden sie in "
                    + "eine andere Hülsencharge.");
        } else {
            String refusal = caseSources.refusal(user.getId(), caseSources.caliberOf(collected), id);
            if (refusal != null) {
                redirect.addFlashAttribute("error", refusal);
            } else {
                caseSources.link(user.getId(), collected.getId(), id);
                redirect.addFlashAttribute("success", "Die Hülsencharge ist verknüpft.");
                List<String> warnings = caseSources.warnings(collected, user);
                if (!warnings.isEmpty()) {
                    redirect.addFlashAttribute("warning", "Hülsencharge "
                            + ShortCode.Kind.CASES.format(collected.getCode()) + ": " + String.join(" ", warnings));
                }
            }
        }
        return "redirect:" + PATH + "/" + id + "/edit#collected";
    }

    @PostMapping("/{id}/collected/{cases}/delete")
    public String removeCollected(@PathVariable UUID id, @PathVariable UUID cases, RedirectAttributes redirect) {
        AppUser user = access.changing(ownerOf(id));
        find(id, user);
        if (caseSources.unlink(user.getId(), cases, id)) {
            redirect.addFlashAttribute("success", "Die Verknüpfung mit der Hülsencharge ist gelöst.");
        }
        return "redirect:" + PATH + "/" + id + "/edit#collected";
    }

    private String form(CartridgeBatchForm form, UUID id, Load recipe, AppUser user, Model model) {
        checks.describeLots(recipe, form.getProcessedCase(), lotsOf(form), user, model);
        // a load made of lots fixes them; empty for a load from before, whose batches choose them
        model.addAttribute("fixedLots", checks.describeLotsOf(recipe, user));
        checks.describeDies(recipe, form.getSeatingDie(), form.getCrimpDie(), form.getSeatingStem(), user, model);
        model.addAttribute("form", form);
        model.addAttribute("locked", id != null && used(find(id, user)));
        model.addAttribute("loadName", userData.loads(user, List.of(recipe)).get(recipe.getId()));
        model.addAttribute("rifles", userData.rifles(user));
        model.addAttribute("action", id == null ? PATH : PATH + "/" + id);
        model.addAttribute("deleteAction", id == null ? null : PATH + "/" + id + "/delete");
        model.addAttribute("labelLink", id == null ? null : PATH + "/" + id + "/label");
        // a sighting-in target with rifle, caliber and load of the batch, see TargetController
        model.addAttribute("targetLink", id == null ? null : "/targets?batch=" + id);
        model.addAttribute("code", id == null ? null : ShortCode.Kind.CARTRIDGES.format(find(id, user).getCode()));
        if (id != null) {
            comments.describe(model, CommentThread.Target.CARTRIDGE_BATCH, id, user);
        }
        // what it is made of and what was made of it, as links
        model.addAttribute("links", id == null ? null : connections.ofCartridgeBatch(find(id, user), user));
        // the case batches its fired cases went to, and what else they could be linked with
        if (id != null) {
            CartridgeBatch stored = find(id, user);
            Map<UUID, String> collected = new java.util.LinkedHashMap<>();
            caseSources.collectedFrom(stored).forEach(cases -> collected.put(cases.getId(), caseSources.name(cases)));
            model.addAttribute("collected", collected);
            model.addAttribute("collectedChoices", caseSources.choicesFor(stored, user));
            model.addAttribute("collectedAction", PATH + "/" + id + "/collected");
            model.addAttribute("collectLink", "/processed-cases/new?batch=" + id);
        }
        return "cartridge-batches/form";
    }

    private static final java.util.Set<String> LOT_FIELDS = java.util.Set.of("processedCase", "bulletLot", "powderLot", "primerLot");

    /** The cartridges of a load made of lots are made of them; a load from before leaves them to the form. */
    private static void fixLots(CartridgeBatchForm form, Load recipe) {
        if (recipe.hasLots()) {
            form.setProcessedCase(recipe.getProcessedCase());
            form.setBulletLot(recipe.getBulletLot());
            form.setPowderLot(recipe.getPowderLot());
            form.setPrimerLot(recipe.getPrimerLot());
        }
    }

    private Load load(UUID id, AppUser user) {
        return loadRepository.findByIdAndOwner(id, user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    /** The lots a batch is made of, as far as they are known. */
    private static java.util.Set<UUID> lotsOf(CartridgeBatch batch) {
        return java.util.stream.Stream.of(batch.getBulletLot(), batch.getPowderLot(), batch.getPrimerLot())
                .filter(java.util.Objects::nonNull).collect(java.util.stream.Collectors.toSet());
    }

    /** The lots the form holds. */
    private static java.util.Set<UUID> lotsOf(CartridgeBatchForm form) {
        return java.util.stream.Stream.of(form.getBulletLot(), form.getPowderLot(), form.getPrimerLot())
                .filter(java.util.Objects::nonNull).collect(java.util.stream.Collectors.toSet());
    }

    /** The batch if it is no step of a ladder; a step is changed with its ladder only, so it is "not found" here. */
    private static CartridgeBatch own(CartridgeBatch batch) {
        if (batch.getLadder() != null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        return batch;
    }

    private CartridgeBatch find(UUID id, AppUser user) {
        return repository.findByIdAndOwner(id, user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    /** Whose entry this is; 404 if there is none with this id. */
    private UUID ownerOf(UUID id) {
        return repository.findById(id).map(CartridgeBatch::getOwner)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    /** A row of the list: the lots and the rifle as second lines, so the table stays narrow. */
    private static ListView.Row listRow(CartridgeBatchRow row) {
        return ListView.Row.of(row.id(), List.of(
                        ListView.Action.open(PATH + "/" + row.id() + "/edit", "Patronencharge " + row.code()),
                        ListView.Action.link("print", PATH + "/" + row.id() + "/label", "Etikett drucken",
                                "Etikett " + row.code() + " drucken").inNewWindow(),
                        ListView.Action.own("measure", "/velocity-series/new?batch=" + row.id(), "V0 erfassen",
                                "V0 erfassen für Patronencharge " + row.code()).comingBack(),
                        ListView.Action.own("target", "/targets?batch=" + row.id(), "Anschussscheibe",
                                "Anschussscheibe für Patronencharge " + row.code()),
                        ListView.Action.own("collect", "/processed-cases/new?batch=" + row.id(), "Hülsen sammeln",
                                "Abgefeuerte Hülsen der Patronencharge " + row.code() + " sammeln")),
                ListView.Cell.code(row.code()).keepTogether(),
                ListView.Cell.of(row.loadedOn()).keepTogether().sub(row.rifle()),
                ListView.Cell.of(row.load()).breakable().sub(row.lots()),
                ListView.Cell.of(row.quantity()).number());
    }
}
