package de.tho.reloading.web;

import de.tho.reloading.service.TrashService;
import de.tho.reloading.entity.AppUser;
import de.tho.reloading.utility.DateFormats;
import de.tho.reloading.utility.Measures;
import de.tho.reloading.entity.CartridgeBatch;
import de.tho.reloading.entity.Ladder;
import de.tho.reloading.repository.CommentThread;
import de.tho.reloading.repository.LadderRepository;
import de.tho.reloading.repository.ProcessedCaseRepository;
import de.tho.reloading.repository.StatisticsRepository;
import de.tho.reloading.repository.VelocitySeriesRepository;
import de.tho.reloading.service.LadderService;
import de.tho.reloading.user.CurrentUser;
import de.tho.reloading.utility.LadderVariable;
import de.tho.reloading.utility.LengthUnit;
import de.tho.reloading.utility.NumberSeries;
import de.tho.reloading.utility.ShortCode;
import de.tho.reloading.utility.WeightUnit;
import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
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
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * User data: a ladder (Ladeleiter) is a handful of cartridges of one recipe in steps that differ in one thing only,
 * the powder charge or the seating depth (CBTO), shot to find the step that does best. It is a special cartridge
 * batch: each step is a load and a cartridge batch of its own (see {@link LadderService}), so its velocities are
 * measured like any other, but they stay out of the lists of loads and cartridge batches and are shown and
 * changed here only.
 * <p>
 * A ladder is made in two parts: first the recipe, which all steps share, with the case batch and lots they are
 * made of (see {@link RecipeChecks#recipe}), then on its page the steps. Once a step was measured or its cases collected the ladder stays as it is,
 * like a cartridge batch. The page shows what each step did, and a step that did well becomes a load of its own
 * with "Als Ladung übernehmen", which starts a new load from it.
 * <p>
 * The database stores SI units. Powder charges come in the weight unit of the user, lengths in millimeters.
 */
@Slf4j
@Controller
@RequestMapping("/ladders")
public class LadderController {

    private static final String PATH = "/ladders";
    // in the format of the user, see DateFormats
    private static final DateFormats.Formatter DATE = DateFormats.DATE;
    private static final int MIN_STEPS = 2;
    private static final int MAX_STEPS = 20;
    private static final int MAX_QUANTITY = 1000;
    // more than any rifle cartridge holds: 0.01 kg is 154 gr
    private static final BigDecimal MAX_CHARGE = new BigDecimal("0.01");
    private static final BigDecimal MAX_LENGTH = new BigDecimal("0.2");
    private static final BigDecimal MILLIMETER = new BigDecimal("0.001");

    private final Connections connections;
    private final LadderRepository repository;
    private final LadderService service;
    private final VelocitySeriesRepository seriesRepository;
    private final ProcessedCaseRepository processedCaseRepository;
    private final StatisticsRepository statistics;
    private final RecipeChecks checks;
    private final UserDataLookup userData;
    private final CurrentUser currentUser;
    private final Access access;
    private final Comments comments;

    private final TrashService trash;

    private final LandsCheck landsCheck;

    private final de.tho.reloading.repository.TricklerRepository tricklerRepository;

    public LadderController(LadderRepository repository, LadderService service,
                            VelocitySeriesRepository seriesRepository, ProcessedCaseRepository processedCaseRepository,
                            StatisticsRepository statistics, RecipeChecks checks, UserDataLookup userData,
                            CurrentUser currentUser, Access access, Comments comments, Connections connections, TrashService trash, LandsCheck landsCheck, de.tho.reloading.repository.TricklerRepository tricklerRepository) {
        this.tricklerRepository = tricklerRepository;
        this.landsCheck = landsCheck;
        this.trash = trash;
        this.connections = connections;
        this.repository = repository;
        this.service = service;
        this.seriesRepository = seriesRepository;
        this.processedCaseRepository = processedCaseRepository;
        this.statistics = statistics;
        this.checks = checks;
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
        boolean all = Access.ALL.equals(scope);
        List<Ladder> ladders = (all ? repository.findAll() : repository.findByOwner(currentUser.id())).stream()
                // newest first: the id is a UUIDv7
                .sorted(Comparator.comparing(Ladder::getId).reversed())
                .toList();
        List<LadderRow> rows = access.rows(ladders, Ladder::getOwner, Ladder::getId, LadderRow::id, this::rows);
        access.describe(model, all, ladders, Ladder::getId, Ladder::getOwner);
        model.addAttribute("page", Listing.rows(rows.stream().<ListView.Row>map(LadderController::listRow).toList(), query, page, size,
                PATH, Access.filters(all)));
        model.addAttribute("columns", ListView.columns(ListView.Column.of("Geladen"), ListView.Column.of("Rezept"),
                ListView.Column.of("Stufen")));
        return "ladders/list";
    }

    private List<LadderRow> rows(List<Ladder> ladders, AppUser user) {
        Map<UUID, String> names = userData.ladders(user, ladders);
        Map<UUID, String> rifles = userData.rifles(user);
        return ladders.stream().map(ladder -> {
            List<LadderService.Stored> steps = service.steps(user.getId(), ladder.getId());
            String range = steps.isEmpty() ? "" : value(ladder, steps.getFirst(), user) + " – "
                    + value(ladder, steps.getLast(), user) + " " + symbol(ladder, user) + ", " + steps.size() + " Stufen";
            return new LadderRow(ladder.getId(), names.get(ladder.getId()), ladder.getVariable().getLabel(), range,
                    steps.isEmpty() ? "" : DATE.format(steps.getFirst().batch().getLoadedOn()),
                    ladder.getRifle() == null ? "" : rifles.get(ladder.getRifle()),
                    steps.size() >= MIN_STEPS);
        }).toList();
    }

    // ---- the recipe

    @GetMapping("/new")
    public String create(Model model) {
        return recipeForm(new LadderForm(), null, currentUser.get(), model);
    }

    @PostMapping
    public String saveNew(@Valid @ModelAttribute("form") LadderForm form, BindingResult result, Model model,
                          RedirectAttributes redirect) {
        return saveRecipe(new Ladder(), null, currentUser.get(), form, result, model, redirect);
    }

    @GetMapping("/{id}/recipe")
    public String editRecipe(@PathVariable UUID id, Model model) {
        AppUser user = access.viewing(ownerOf(id), model);
        Ladder ladder = find(id, user);
        LadderForm form = new LadderForm();
        form.setCaliber(checks.caliberOf(ladder));
        // a ladder from before has none of them: they are chosen anew
        form.setProcessedCase(ladder.getProcessedCase());
        form.setBulletLot(ladder.getBulletLot());
        form.setPowderLot(ladder.getPowderLot());
        form.setPrimerLot(ladder.getPrimerLot());
        form.setVariable(ladder.getVariable());
        form.setPowderCharge(ladder.getPowderCharge() == null ? null : user.getWeightUnit().fromSi(ladder.getPowderCharge()));
        form.setOverallLength(LengthUnit.MILLIMETER.fromSi(ladder.getOverallLength()));
        form.setBaseToOgive(ladder.getBaseToOgive() == null ? null : LengthUnit.MILLIMETER.fromSi(ladder.getBaseToOgive()));
        form.setRifle(ladder.getRifle());
        return recipeForm(form, id, user, model);
    }

    @PostMapping("/{id}/recipe")
    public String saveRecipe(@PathVariable UUID id, @Valid @ModelAttribute("form") LadderForm form,
                             BindingResult result, Model model, RedirectAttributes redirect) {
        AppUser user = access.changing(ownerOf(id), model);
        Ladder ladder = find(id, user);
        if (used(ladder)) {
            result.reject("used", LOCKED);
        }
        return saveRecipe(ladder, id, user, form, result, model, redirect);
    }

    private String saveRecipe(Ladder ladder, UUID id, AppUser user, LadderForm form, BindingResult result,
                              Model model, RedirectAttributes redirect) {
        RecipeChecks.Products products = checks.recipe(form, id == null ? null : ladder, user, result);
        if (form.getVariable() == LadderVariable.BASE_TO_OGIVE) {
            // what the steps don't change must be known
            if (form.getPowderCharge() == null) {
                result.rejectValue("powderCharge", "required", "Bitte die Pulverladung angeben, sie ist für alle Stufen gleich.");
            }
            if (form.getBaseToOgive() == null) {
                result.rejectValue("baseToOgive", "required",
                        "Bitte das Maß der Patronenlänge angeben: Die Stufen verschieben sie um so viel, wie ihr CBTO davon abweicht.");
            }
        }
        if (!result.hasErrors() && products != null) {
            boolean charges = form.getVariable() == LadderVariable.POWDER_CHARGE;
            // the owner comes from the login, never from the request
            ladder.setOwner(user.getId());
            ladder.setVariable(form.getVariable());
            ladder.setCasing(products.casing());
            ladder.setBullet(products.bullet());
            ladder.setPowder(products.powder());
            ladder.setPrimer(products.primer());
            ladder.setProcessedCase(form.getProcessedCase());
            ladder.setBulletLot(form.getBulletLot());
            ladder.setPowderLot(form.getPowderLot());
            ladder.setPrimerLot(form.getPrimerLot());
            // the charge of a ladder of charges comes from its steps
            ladder.setPowderCharge(charges || form.getPowderCharge() == null ? null
                    : user.getWeightUnit().toSi(form.getPowderCharge()));
            ladder.setOverallLength(LengthUnit.MILLIMETER.toSi(form.getOverallLength()));
            ladder.setBaseToOgive(LengthUnit.MILLIMETER.toSi(form.getBaseToOgive()));
            ladder.setRifle(form.getRifle());
            try {
                Ladder saved = service.save(ladder);
                redirect.addFlashAttribute("success", id == null
                        ? "Die Ladeleiter wurde angelegt. Jetzt die Stufen eintragen." : "Das Rezept wurde gespeichert.");
                return "redirect:" + PATH + "/" + saved.getId() + "/edit" + (id == null ? "#steps" : "");
            } catch (DataIntegrityViolationException e) {
                // the checks above mirror the constraints of the tables; this is the safety net
                log.warn("Ladder of user {} was rejected by the database: {}", user.getId(), e.getMessage());
                result.reject("invalid", "Die Ladeleiter konnte nicht gespeichert werden. Bitte die Angaben prüfen.");
            }
        }
        return recipeForm(form, id, user, model);
    }

    private String recipeForm(LadderForm form, UUID id, AppUser user, Model model) {
        Ladder stored = id == null ? null : find(id, user);
        model.addAttribute("form", form);
        checks.describeRecipe(form, stored, user, model);
        // a ladder from before names products only
        model.addAttribute("legacy", checks.legacyProducts(stored, user));
        model.addAttribute("variables", LadderVariable.values());
        model.addAttribute("weightSymbol", user.getWeightUnit().getSymbol());
        model.addAttribute("locked", id != null && used(find(id, user)));
        model.addAttribute("action", id == null ? PATH : PATH + "/" + id + "/recipe");
        model.addAttribute("back", id == null ? PATH : PATH + "/" + id + "/edit");
        return "ladders/recipe";
    }

    // ---- the page of a ladder: its steps and what they did

    static final String LOCKED = "Zu dieser Ladeleiter gibt es Messreihen oder gesammelte Hülsen. Damit sich das "
            + "zurückverfolgen lässt, bleibt sie, wie sie ist.";

    @GetMapping("/{id}/edit")
    public String edit(@PathVariable UUID id, Model model) {
        AppUser user = access.viewing(ownerOf(id), model);
        Ladder ladder = find(id, user);
        List<LadderService.Stored> steps = service.steps(user.getId(), id);
        LadderStepsForm form = new LadderStepsForm();
        if (steps.isEmpty()) {
            form.setLoadedOn(LocalDate.now());
        } else {
            CartridgeBatch first = steps.getFirst().batch();
            form.setLoadedOn(first.getLoadedOn());
            form.setSeatingDie(first.getSeatingDie());
            form.setCrimpDie(first.getCrimpDie());
            form.setSeatingStem(first.getSeatingStem());
        }
        return page(form, ladder, steps, user, model, false);
    }

    @PostMapping("/{id}/steps")
    public String saveSteps(@PathVariable UUID id, @Valid @ModelAttribute("form") LadderStepsForm form,
                            BindingResult result, Model model, RedirectAttributes redirect) {
        AppUser user = access.changing(ownerOf(id), model);
        Ladder ladder = find(id, user);
        List<LadderService.Stored> stored = service.steps(user.getId(), id);
        if (used(ladder)) {
            result.reject("used", LOCKED);
        }
        UUID fixed = null;
        if (!ladder.hasLots()) {
            result.reject("noLots", "Im Rezept fehlen noch die Hülsencharge und die Lose, aus denen die Stufen geladen werden.");
        } else {
            // made of the lots of the recipe: they are checked as well, a lot may be used up since. The page does not
            // show them as fields
            UUID kept = stored.isEmpty() ? null : stored.getFirst().batch().getProcessedCase();
            org.springframework.validation.Errors lots =
                    new org.springframework.validation.MapBindingResult(new java.util.HashMap<>(), "lots");
            fixed = checks.lots(ladder, ladder.getProcessedCase(), ladder.getBulletLot(), ladder.getPowderLot(),
                    ladder.getPrimerLot(), kept, stored.isEmpty() ? java.util.Set.of() : lotsOf(stored.getFirst().batch()),
                    user.getId(), lots);
            RecipeChecks.asGlobal(lots, result);
        }
        checks.dies(ladder, form.getSeatingDie(), form.getCrimpDie(), form.getSeatingStem(), user.getId(), result);
        // the steps are typed in once; afterwards they are added and removed one by one (addStep, removeStep), and
        // this form only changes how they were loaded
        List<LadderService.Step> steps = stored.isEmpty() ? steps(ladder, form, user, result)
                : stored.stream().map(step -> new LadderService.Step(LadderService.valueOf(ladder, step.load()),
                step.batch().getQuantity())).toList();
        if (!result.hasErrors()) {
            try {
                service.saveSteps(ladder, new LadderService.Making(form.getLoadedOn(),
                        ladder.getRifle() != null ? ladder.getRifle() : fixed, form.getSeatingDie(),
                        form.getCrimpDie(), form.getSeatingStem()), steps);
                String hint = checks.stemHint(ladder, form.getSeatingStem(), user.getId());
                redirect.addFlashAttribute("success", "Die Stufen wurden gespeichert." + (hint == null ? "" : " " + hint));
                return "redirect:" + PATH + "/" + id + "/edit";
            } catch (DataIntegrityViolationException e) {
                log.warn("Steps of ladder {} were rejected by the database: {}", id, e.getMessage());
                result.reject("invalid", "Die Stufen konnten nicht gespeichert werden. Bitte die Angaben prüfen.");
            }
        }
        return page(form, ladder, stored, user, model, true);
    }

    /**
     * One more step with this value and as many cartridges, where it belongs among the others, also below the
     * lowest one. Without a value it goes on top, the distance of the two highest steps above the highest one, with
     * as many cartridges as that has. The steps there are keep their values, so this works also once they were
     * measured.
     *
     * @param value    in the unit of the form: the weight unit of the user for charges, millimeters for depths
     * @param quantity how many cartridges; without it, as many as the highest step has
     */
    @PostMapping("/{id}/steps/add")
    public String addStep(@PathVariable UUID id, @RequestParam(required = false) BigDecimal value,
                          @RequestParam(required = false) Integer quantity, RedirectAttributes redirect) {
        AppUser user = access.changing(ownerOf(id));
        Ladder ladder = find(id, user);
        List<LadderService.Stored> steps = service.steps(user.getId(), id);
        String back = "redirect:" + PATH + "/" + id + "/edit";
        if (steps.size() < MIN_STEPS || steps.size() >= MAX_STEPS) {
            redirect.addFlashAttribute("error", "Eine Ladeleiter hat " + MIN_STEPS + " bis " + MAX_STEPS + " Stufen.");
            return back;
        }
        boolean charges = ladder.getVariable() == LadderVariable.POWDER_CHARGE;
        BigDecimal si = value == null ? nextStep(ladder, steps)
                : charges ? user.getWeightUnit().toSi(value) : value.multiply(MILLIMETER);
        if (si.signum() <= 0 || si.compareTo(charges ? MAX_CHARGE : MAX_LENGTH) > 0) {
            redirect.addFlashAttribute("error", charges ? "Die Pulverladung muss größer als 0 sein und in eine Hülse passen."
                    : "Das CBTO muss größer als 0 und höchstens 200 mm sein.");
            return back;
        }
        if (steps.stream().anyMatch(step -> LadderService.valueOf(ladder, step.load()).compareTo(si) == 0)) {
            redirect.addFlashAttribute("error", "Eine Stufe mit " + plain(display(ladder, si, user)) + " "
                    + symbol(ladder, user) + " gibt es schon.");
            return back;
        }
        if (quantity != null && (quantity < 1 || quantity > MAX_QUANTITY)) {
            redirect.addFlashAttribute("error", "Die Anzahl Patronen ist eine ganze Zahl von 1 bis " + MAX_QUANTITY + ".");
            return back;
        }
        // made of what the other steps are made of: the lots must still be there, a lot may be used up since
        CartridgeBatch last = steps.getLast().batch();
        org.springframework.validation.Errors lots =
                new org.springframework.validation.MapBindingResult(new java.util.HashMap<>(), "lots");
        checks.lots(ladder, last.getProcessedCase(), last.getBulletLot(), last.getPowderLot(), last.getPrimerLot(),
                last.getProcessedCase(), java.util.Set.of(), user.getId(), lots);
        if (lots.hasErrors()) {
            redirect.addFlashAttribute("error", "Keine Stufe mehr möglich: " + String.join(" ",
                    lots.getAllErrors().stream().map(error -> error.getDefaultMessage()).toList()));
            return back;
        }
        int number = service.addStep(ladder, si, quantity != null ? quantity : last.getQuantity());
        redirect.addFlashAttribute("success", "Stufe " + number + " mit "
                + plain(display(ladder, si, user)) + " " + symbol(ladder, user) + " wurde hinzugefügt.");
        return back;
    }

    /** Removes a step that was neither measured nor its cases collected; the steps above it move down. */
    @PostMapping("/{id}/steps/{number}/delete")
    public String removeStep(@PathVariable UUID id, @PathVariable int number, RedirectAttributes redirect) {
        AppUser user = access.changing(ownerOf(id));
        Ladder ladder = find(id, user);
        List<LadderService.Stored> steps = service.steps(user.getId(), id);
        String back = "redirect:" + PATH + "/" + id + "/edit";
        if (number < 1 || number > steps.size()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        UUID batch = steps.get(number - 1).batch().getId();
        if (steps.size() <= MIN_STEPS) {
            redirect.addFlashAttribute("error", "Eine Ladeleiter hat mindestens " + MIN_STEPS + " Stufen.");
        } else if (seriesRepository.countByOwnerAndCartridgeBatch(user.getId(), batch) > 0
                || processedCaseRepository.countByOwnerAndSourceBatch(user.getId(), batch) > 0) {
            redirect.addFlashAttribute("error", "Mit Stufe " + number + " wurde schon gemessen oder ihre Hülsen sind "
                    + "gesammelt. Damit sich das zurückverfolgen lässt, bleibt sie.");
        } else {
            service.removeStep(ladder, number);
            redirect.addFlashAttribute("success", "Stufe " + number + " wurde entfernt.");
        }
        return back;
    }

    /** The value one step above the highest: as far above it as it is above the one below. */
    private static BigDecimal nextStep(Ladder ladder, List<LadderService.Stored> steps) {
        BigDecimal last = LadderService.valueOf(ladder, steps.getLast().load());
        return last.add(last.subtract(LadderService.valueOf(ladder, steps.get(steps.size() - 2).load())));
    }

    /** Corrects the day the steps were loaded on; also for a ladder that stays as it is otherwise. */
    @PostMapping("/{id}/loaded-on")
    public String loadedOn(@PathVariable UUID id,
                           @RequestParam(required = false)
                           @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE)
                           LocalDate loadedOn,
                           RedirectAttributes redirect) {
        AppUser user = access.changing(ownerOf(id));
        Ladder ladder = find(id, user);
        if (loadedOn == null) {
            redirect.addFlashAttribute("error", "Bitte das Datum angeben, an dem die Ladeleiter geladen wurde.");
        } else if (service.steps(user.getId(), id).isEmpty()) {
            redirect.addFlashAttribute("error", "Die Ladeleiter hat noch keine Stufen. Das Datum kommt mit den Stufen.");
        } else {
            service.loadedOn(ladder, loadedOn);
            redirect.addFlashAttribute("success", "Das Ladedatum wurde geändert.");
        }
        return "redirect:" + PATH + "/" + id + "/edit";
    }

    /**
     * A new ladder that goes on where this one ends: the same recipe and lots, as many steps with as many
     * cartridges each, the same distance between the steps, starting one step above the highest one. Loaded today,
     * with the dies of this one. Only of a ladder of the user's own: its lots are theirs.
     */
    @PostMapping("/{id}/continue")
    public String continueLadder(@PathVariable UUID id, RedirectAttributes redirect) {
        AppUser user = currentUser.get();
        Ladder ladder = find(id, user);
        List<LadderService.Stored> steps = service.steps(user.getId(), id);
        if (steps.size() < MIN_STEPS) {
            redirect.addFlashAttribute("error", "Fortsetzen lässt sich nur eine Ladeleiter mit Stufen.");
            return "redirect:" + PATH;
        }
        if (!ladder.hasLots()) {
            redirect.addFlashAttribute("error", "Im Rezept dieser Ladeleiter fehlen noch die Hülsencharge und die Lose.");
            return "redirect:" + PATH + "/" + id + "/recipe";
        }
        // the steps climb: the last one is the highest
        BigDecimal last = LadderService.valueOf(ladder, steps.getLast().load());
        BigDecimal distance = last.subtract(LadderService.valueOf(ladder, steps.get(steps.size() - 2).load()));
        List<LadderService.Step> next = new ArrayList<>();
        for (int i = 0; i < steps.size(); i++) {
            next.add(new LadderService.Step(last.add(distance.multiply(BigDecimal.valueOf(i + 1L))),
                    steps.get(i).batch().getQuantity()));
        }
        boolean charges = ladder.getVariable() == LadderVariable.POWDER_CHARGE;
        if (next.getLast().value().compareTo(charges ? MAX_CHARGE : MAX_LENGTH) > 0) {
            redirect.addFlashAttribute("error", charges ? "So viel Pulver passt in keine Hülse mehr."
                    : "Ein CBTO über 200 mm gibt es nicht.");
            return "redirect:" + PATH;
        }
        // the lots must still be there to be loaded from: completed, not used up
        LadderForm form = new LadderForm();
        form.setProcessedCase(ladder.getProcessedCase());
        form.setBulletLot(ladder.getBulletLot());
        form.setPowderLot(ladder.getPowderLot());
        form.setPrimerLot(ladder.getPrimerLot());
        form.setRifle(ladder.getRifle());
        org.springframework.validation.BindingResult checked =
                new org.springframework.validation.BeanPropertyBindingResult(form, "form");
        checks.recipe(form, null, user, checked);
        if (checked.hasErrors()) {
            redirect.addFlashAttribute("error", "Die Ladeleiter lässt sich so nicht fortsetzen: " + String.join(" ",
                    checked.getAllErrors().stream().map(error -> error.getDefaultMessage()).toList()));
            return "redirect:" + PATH;
        }

        Ladder copy = new Ladder();
        copy.setOwner(user.getId());
        copy.setVariable(ladder.getVariable());
        copy.setCasing(ladder.getCasing());
        copy.setBullet(ladder.getBullet());
        copy.setPowder(ladder.getPowder());
        copy.setPrimer(ladder.getPrimer());
        copy.setProcessedCase(ladder.getProcessedCase());
        copy.setBulletLot(ladder.getBulletLot());
        copy.setPowderLot(ladder.getPowderLot());
        copy.setPrimerLot(ladder.getPrimerLot());
        copy.setPowderCharge(ladder.getPowderCharge());
        copy.setOverallLength(ladder.getOverallLength());
        copy.setBaseToOgive(ladder.getBaseToOgive());
        copy.setRifle(ladder.getRifle());
        CartridgeBatch first = steps.getFirst().batch();
        Ladder saved = service.create(copy, new LadderService.Making(LocalDate.now(),
                ladder.getRifle() != null ? ladder.getRifle() : first.getRifle(), first.getSeatingDie(),
                first.getCrimpDie(), first.getSeatingStem()), next);
        redirect.addFlashAttribute("success", "Die neue Ladeleiter geht von " + plain(display(ladder, next.getFirst().value(), user))
                + " bis " + plain(display(ladder, next.getLast().value(), user)) + " " + symbol(ladder, user)
                + ", geladen heute. Bitte Datum und Stufen prüfen.");
        return "redirect:" + PATH + "/" + saved.getId() + "/edit";
    }

    @PostMapping("/{id}/delete")
    public String delete(@PathVariable UUID id, RedirectAttributes redirect) {
        AppUser user = access.changing(ownerOf(id));
        Ladder ladder = find(id, user);
        if (measured(ladder)) {
            redirect.addFlashAttribute("error", "Zu der Ladeleiter gibt es Messreihen, sie kann nicht gelöscht werden. "
                    + "Lösche zuerst die Messreihen.");
            return "redirect:" + PATH + "/" + id + "/edit";
        }
        // its steps go with it
        trash.discard(new TrashService.Ref(TrashService.Kind.LADDER, ladder.getId()), ladder.getOwner());
        redirect.addFlashAttribute("success", "Die Ladeleiter liegt jetzt im Papierkorb.");
        return "redirect:" + PATH;
    }

    /**
     * The steps of the form in SI units, sorted by their value; rejects the fields if they are not 2 to 20
     * different values with a number of cartridges each.
     */
    private List<LadderService.Step> steps(Ladder ladder, LadderStepsForm form, AppUser user, BindingResult result) {
        boolean charges = ladder.getVariable() == LadderVariable.POWDER_CHARGE;
        List<BigDecimal> values;
        try {
            values = NumberSeries.parse(form.getValues()).stream()
                    .map(value -> charges ? user.getWeightUnit().toSi(value) : value.multiply(MILLIMETER))
                    .toList();
        } catch (IllegalArgumentException e) {
            result.rejectValue("values", "invalid", e.getMessage().isEmpty() ? "Das sind zu viele Stufen."
                    : "Keine Zahl: " + e.getMessage() + ".");
            return List.of();
        }
        if (values.size() < MIN_STEPS || values.size() > MAX_STEPS) {
            result.rejectValue("values", "count", "Eine Ladeleiter hat " + MIN_STEPS + " bis " + MAX_STEPS + " Stufen.");
            return List.of();
        }
        BigDecimal max = charges ? MAX_CHARGE : MAX_LENGTH;
        if (values.stream().anyMatch(value -> value.signum() <= 0 || value.compareTo(max) > 0)) {
            result.rejectValue("values", "range", charges ? "Jede Pulverladung muss größer als 0 sein und in eine Hülse passen."
                    : "Jedes CBTO muss größer als 0 und höchstens 200 mm sein.");
            return List.of();
        }
        if (new HashSet<>(values.stream().map(BigDecimal::stripTrailingZeros).toList()).size() < values.size()) {
            result.rejectValue("values", "duplicate", "Jede Stufe braucht einen anderen Wert.");
            return List.of();
        }
        List<Integer> quantities;
        try {
            quantities = NumberSeries.parse(form.getQuantities()).stream().map(LadderController::count).toList();
        } catch (IllegalArgumentException | ArithmeticException e) {
            result.rejectValue("quantities", "invalid", "Die Anzahl Patronen ist eine ganze Zahl von 1 bis " + MAX_QUANTITY + ".");
            return List.of();
        }
        if (quantities.size() != 1 && quantities.size() != values.size()) {
            result.rejectValue("quantities", "count", "Bitte je Stufe eine Anzahl Patronen angeben, oder eine für alle.");
            return List.of();
        }
        List<LadderService.Step> steps = new ArrayList<>();
        for (int i = 0; i < values.size(); i++) {
            steps.add(new LadderService.Step(values.get(i), quantities.get(quantities.size() == 1 ? 0 : i)));
        }
        // the steps climb, whatever order they were typed in
        steps.sort(Comparator.comparing(LadderService.Step::value));
        return steps;
    }

    private static int count(BigDecimal value) {
        int count = value.intValueExact();
        if (count < 1 || count > MAX_QUANTITY) {
            throw new ArithmeticException();
        }
        return count;
    }

    /**
     * One step on the page of its ladder and what its cartridges did, as far as they were measured.
     *
     * @param removable whether it can go on its own: nothing was measured with it or collected from it
     */
    /**
     * A step of the table.
     *
     * @param jump     how far its bullet sits behind the lands, "1.45 mm"; null if not measured, see LandsCheck
     * @param tooClose whether that is less than the minimum jump
     */
    public record StepView(int number, String value, int quantity, String code, UUID batch, UUID load,
                           StatisticsRepository.VelocityFigures figures, String difference, List<SeriesLink> series,
                           boolean removable, String jump, boolean tooClose) {
    }

    /** A series of measurements of a step, to open it: its id and the day it was measured, "01.12.2026". */
    public record SeriesLink(UUID id, String measuredOn) {
    }

    /** @param failed whether the form comes back with errors: then its part is open */
    private String page(LadderStepsForm form, Ladder ladder, List<LadderService.Stored> steps, AppUser user,
                        Model model, boolean failed) {
        UUID id = ladder.getId();
        Map<UUID, StatisticsRepository.VelocityFigures> figures = statistics.ofBatches(user.getId(),
                steps.stream().map(step -> step.batch().getId()).toList());
        List<StepView> views = new ArrayList<>();
        List<TemperatureChart.Sample> samples = new ArrayList<>();
        BigDecimal previous = null;
        // the step closest to the lands of those too close, for the warning above the table
        LandsCheck.Result closest = null;
        LandsCheck.Result first = null;
        List<Integer> tooClose = new ArrayList<>();
        // the steps differ in their jump only if they differ in their seating depth
        boolean depths = ladder.getVariable() == LadderVariable.BASE_TO_OGIVE;
        for (LadderService.Stored step : steps) {
            LandsCheck.Result lands = landsCheck.check(step.load());
            if (first == null) {
                first = lands;
            }
            if (lands != null && lands.tooClose()) {
                tooClose.add(step.number());
                if (closest == null || lands.jump().compareTo(closest.jump()) < 0) {
                    closest = lands;
                }
            }
            StatisticsRepository.VelocityFigures measured = figures.get(step.batch().getId());
            String difference = null;
            if (measured != null) {
                if (previous != null) {
                    difference = String.format(java.util.Locale.ROOT, "%+.1f", measured.mean().subtract(previous));
                }
                previous = measured.mean();
                samples.add(new TemperatureChart.Sample(display(ladder, step, user), measured.mean(),
                        "Stufe " + step.number() + ": " + value(ladder, step, user) + " " + symbol(ladder, user)
                                + " · " + measured.mean().toPlainString() + " m/s"));
            }
            List<SeriesLink> series = seriesRepository
                    .findByOwnerAndCartridgeBatchOrderByMeasuredOnAscIdAsc(user.getId(), step.batch().getId()).stream()
                    .map(found -> new SeriesLink(found.getId(), DATE.format(found.getMeasuredOn())))
                    .toList();
            views.add(new StepView(step.number(), value(ladder, step, user), step.batch().getQuantity(),
                    ShortCode.Kind.CARTRIDGES.format(step.batch().getCode()), step.batch().getId(),
                    step.load().getId(), measured, difference, series,
                    series.isEmpty() && processedCaseRepository.countByOwnerAndSourceBatch(user.getId(), step.batch().getId()) == 0,
                    !depths || lands == null || lands.jump() == null ? null : lands.jumpText(),
                    lands != null && lands.tooClose()));
        }
        boolean charges = ladder.getVariable() == LadderVariable.POWDER_CHARGE;
        // the user's own trickler, to send it a step (TricklerController.send): with one there is nothing to choose
        List<de.tho.reloading.entity.Trickler> tricklers = ladder.getOwner().equals(currentUser.id())
                ? tricklerRepository.findByOwner(ladder.getOwner()) : List.of();
        model.addAttribute("trickler", charges && tricklers.size() == 1 ? tricklers.getFirst() : null);
        model.addAttribute("landsWarning", closest == null ? null : (tooClose.size() == 1 ? "Stufe " : "Stufen ")
                + tooClose.stream().map(String::valueOf).collect(java.util.stream.Collectors.joining(", "))
                + ": zu nah an den Feldern. " + closest.message());
        // for steps of one seating depth the jump once, above the table
        model.addAttribute("landsInfo", closest != null || depths || first == null ? null : first.message());
        model.addAttribute("landsMeasurement", closest != null ? closest.measurement()
                : first == null ? null : first.measurement());
        WeightUnit weight = user.getWeightUnit();
        model.addAttribute("form", form);
        model.addAttribute("ladder", ladder);
        model.addAttribute("recipe", userData.ladders(user, List.of(ladder)).get(id));
        model.addAttribute("variable", ladder.getVariable().getLabel());
        model.addAttribute("fixed", charges
                ? "COAL " + Measures.length(ladder.getOverallLength())
                + (ladder.getBaseToOgive() == null ? "" : ", CBTO " + Measures.length(ladder.getBaseToOgive()))
                : weight.format(ladder.getPowderCharge()) + " " + weight.getSymbol() + ", COAL "
                + Measures.length(ladder.getOverallLength()) + " bei CBTO "
                + Measures.length(ladder.getBaseToOgive()));
        model.addAttribute("rifle", ladder.getRifle() == null ? null : userData.rifles(user).get(ladder.getRifle()));
        model.addAttribute("valueLabel", (charges ? "Pulverladung (" : "CBTO (") + symbol(ladder, user) + ")");
        model.addAttribute("valueSymbol", symbol(ladder, user));
        model.addAttribute("steps", views);
        model.addAttribute("chart", TemperatureChart.of(samples, null));
        model.addAttribute("chartAxis", (charges ? "Pulverladung in " : "CBTO in ") + symbol(ladder, user));
        model.addAttribute("stepsOpen", steps.isEmpty() || failed);
        // one step more on top, see addStep; null if there can't be one
        BigDecimal next = steps.size() < MIN_STEPS || steps.size() >= MAX_STEPS ? null : nextStep(ladder, steps);
        // proposed in the form: one step on top; any other value may be typed, also one below the lowest step
        model.addAttribute("nextStep", next == null || next.compareTo(charges ? MAX_CHARGE : MAX_LENGTH) > 0
                ? (steps.size() >= MIN_STEPS && steps.size() < MAX_STEPS ? "" : null) : plain(display(ladder, next, user)));
        model.addAttribute("nextQuantity", steps.isEmpty() ? null : steps.getLast().batch().getQuantity());
        model.addAttribute("addStepAction", PATH + "/" + id + "/steps/add");
        model.addAttribute("canRemoveSteps", steps.size() > MIN_STEPS);
        model.addAttribute("locked", used(ladder));
        // what the steps are made of: the case batch and lots of the recipe
        model.addAttribute("lots", checks.describeLotsOf(ladder, user));
        model.addAttribute("noLots", !ladder.hasLots());
        checks.describeDies(ladder, form.getSeatingDie(), form.getCrimpDie(), form.getSeatingStem(), user, model);
        model.addAttribute("recipeLink", PATH + "/" + id + "/recipe");
        // a sheet with a target for each step, see TargetController; of the user's own ladders
        model.addAttribute("targetLink", !steps.isEmpty() && ladder.getOwner().equals(currentUser.id())
                ? "/targets?ladder=" + id : null);
        // the day the steps were loaded on; it can be corrected on its own, see loadedOn
        model.addAttribute("loadedOn", steps.isEmpty() ? null : steps.getFirst().batch().getLoadedOn());
        model.addAttribute("loadedOnAction", PATH + "/" + id + "/loaded-on");
        model.addAttribute("action", PATH + "/" + id + "/steps");
        model.addAttribute("deleteAction", PATH + "/" + id + "/delete");
        comments.describe(model, CommentThread.Target.LADDER, id, user);
        model.addAttribute("links", connections.ofLadder(ladder, user));
        return "ladders/form";
    }

    /** The value of a step in the unit of the form, as a plain number: "42.5", "54.25". */
    private static String value(Ladder ladder, LadderService.Stored step, AppUser user) {
        return plain(display(ladder, step, user));
    }

    private static String plain(BigDecimal value) {
        BigDecimal rounded = value.setScale(3, RoundingMode.HALF_UP).stripTrailingZeros();
        return (rounded.scale() < 0 ? rounded.setScale(0) : rounded).toPlainString();
    }

    private static BigDecimal display(Ladder ladder, LadderService.Stored step, AppUser user) {
        return display(ladder, LadderService.valueOf(ladder, step.load()), user);
    }

    /** A value of a step in SI units in the unit of the form. */
    private static BigDecimal display(Ladder ladder, BigDecimal si, AppUser user) {
        return ladder.getVariable() == LadderVariable.POWDER_CHARGE ? user.getWeightUnit().fromSi(si)
                : si.divide(MILLIMETER);
    }

    private static String symbol(Ladder ladder, AppUser user) {
        return ladder.getVariable() == LadderVariable.POWDER_CHARGE ? user.getWeightUnit().getSymbol() : "mm";
    }

    /** Whether a step was measured. */
    private boolean measured(Ladder ladder) {
        return service.steps(ladder.getOwner(), ladder.getId()).stream()
                .anyMatch(step -> seriesRepository.countByOwnerAndCartridgeBatch(ladder.getOwner(), step.batch().getId()) > 0);
    }

    /** Whether a step was measured or its fired cases were collected: then the ladder stays as it is. */
    private boolean used(Ladder ladder) {
        return measured(ladder) || service.steps(ladder.getOwner(), ladder.getId()).stream()
                .anyMatch(step -> processedCaseRepository.countByOwnerAndSourceBatch(ladder.getOwner(), step.batch().getId()) > 0);
    }

    private static java.util.Set<UUID> lotsOf(CartridgeBatch batch) {
        return java.util.Set.of(batch.getBulletLot(), batch.getPowderLot(), batch.getPrimerLot());
    }

    private Ladder find(UUID id, AppUser user) {
        return repository.findByIdAndOwner(id, user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    /** Whose entry this is; 404 if there is none with this id. */
    private UUID ownerOf(UUID id) {
        return repository.findById(id).map(Ladder::getOwner)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private static ListView.Row listRow(LadderRow row) {
        List<ListView.Action> actions = new ArrayList<>(List.of(
                ListView.Action.open(PATH + "/" + row.id() + "/edit", "Ladeleiter vom " + row.loadedOn())));
        if (row.continuable()) {
            // a new ladder from where this one ends; of one's own ladders only, the lots are one's own
            actions.add(ListView.Action.own("continue", PATH + "/" + row.id() + "/continue",
                    "Fortsetzen: neue Ladeleiter mit gleichen Stufen und Schritt, ab der höchsten Stufe weiter",
                    "Ladeleiter vom " + row.loadedOn() + " als neue Ladeleiter fortsetzen").asPost());
        }
        return ListView.Row.of(row.id(), actions,
                ListView.Cell.of(row.loadedOn()).keepTogether().sub(row.rifle()),
                ListView.Cell.of(row.recipe()).breakable(),
                ListView.Cell.of(row.variable()).sub(row.steps()));
    }
}
