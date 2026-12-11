package de.tho.reloading.web;

import de.tho.reloading.service.TrashService;
import de.tho.reloading.entity.AppUser;
import de.tho.reloading.entity.Die;
import de.tho.reloading.repository.CartridgeBatchRepository;
import de.tho.reloading.repository.DieRepository;
import de.tho.reloading.repository.ProcessedCaseRepository;
import de.tho.reloading.user.CurrentUser;
import de.tho.reloading.utility.Calibration;
import de.tho.reloading.utility.DieKind;
import jakarta.validation.Valid;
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

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * User data: the dies (Matrizen) a user owns. Their kind decides where they are chosen: sizing and expander dies
 * for case batches, seating and crimp dies for cartridge batches and ladders. A die that was used keeps its kind,
 * caliber and how it sizes, so what was made with it stays true; its manufacturer and name can be corrected, and
 * whether a seating die takes exchangeable stems.
 */
@Controller
@RequestMapping("/dies")
public class DieController {

    private static final String PATH = "/dies";

    private final DieRepository repository;
    private final ProcessedCaseRepository processedCases;
    private final CartridgeBatchRepository cartridgeBatches;
    private final MasterDataLookup lookup;
    private final CurrentUser currentUser;
    private final Access access;

    private final TrashService trash;

    public DieController(DieRepository repository, ProcessedCaseRepository processedCases,
                         CartridgeBatchRepository cartridgeBatches, MasterDataLookup lookup, CurrentUser currentUser,
                         Access access, TrashService trash) {
        this.trash = trash;
        this.repository = repository;
        this.processedCases = processedCases;
        this.cartridgeBatches = cartridgeBatches;
        this.lookup = lookup;
        this.currentUser = currentUser;
        this.access = access;
    }

    /**
     * The dies in tabs, one per kind in the order of the work: sizing, expanding, seating, crimping.
     *
     * @param kind the tab; without one the first kind that has dies
     */
    @GetMapping
    public String list(@RequestParam(required = false) String scope,
                       @RequestParam(required = false) DieKind kind,
                       @RequestParam(required = false) Integer page,
                       @RequestParam(required = false) Integer size,
                       ListQuery query,
                       Model model) {
        Map<UUID, String> manufacturers = lookup.manufacturerNames();
        Map<UUID, String> calibers = lookup.caliberNames();
        boolean all = Access.ALL.equals(scope);
        List<Die> every = all ? repository.findAll() : repository.findByOwner(currentUser.id());
        Map<DieKind, Long> counts = new java.util.EnumMap<>(DieKind.class);
        for (DieKind each : DieKind.values()) {
            counts.put(each, every.stream().filter(die -> die.getKind() == each).count());
        }
        DieKind tab = kind != null ? kind : java.util.Arrays.stream(DieKind.values())
                .filter(each -> counts.get(each) > 0).findFirst().orElse(DieKind.SIZING);
        List<Die> dies = every.stream().filter(die -> die.getKind() == tab).toList();
        access.describe(model, all, dies, Die::getId, Die::getOwner);
        List<DieRow> rows = dies.stream()
                .map(die -> new DieRow(die.getId(), die.getManufacturer() == null ? "" : manufacturers.get(die.getManufacturer()),
                        die.getModel(), die.getCaliber() == null ? "" : calibers.get(die.getCaliber()),
                        die.getKind() == DieKind.SIZING
                                ? die.getCalibration().getLabel() + (die.isBushing() ? ", Bushing" : "")
                                : die.isInterchangeableStem() ? "Wechselstempel" : ""))
                .sorted(Comparator.comparing(DieRow::manufacturer, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(DieRow::model, String.CASE_INSENSITIVE_ORDER))
                .toList();
        Map<String, Object> filters = Access.filters(all);
        filters.put("kind", tab.name());
        boolean detail = tab == DieKind.SIZING || tab == DieKind.SEATING;
        model.addAttribute("page", Listing.rows(rows.stream().<ListView.Row>map(row -> listRow(row, detail)).toList(), query, page, size,
                PATH, filters));
        java.util.List<ListView.Column> columns = new java.util.ArrayList<>(List.of(ListView.Column.of("Hersteller"),
                ListView.Column.of("Bezeichnung"), ListView.Column.of("Kaliber")));
        if (detail) {
            columns.add(ListView.Column.of(tab == DieKind.SIZING ? "Kalibriert" : "Stempel"));
        }
        model.addAttribute("columns", columns);
        model.addAttribute("kinds", DieKind.values());
        model.addAttribute("kind", tab);
        // by name: SpEL in the template looks a map up by text
        Map<String, Long> byName = new java.util.HashMap<>();
        counts.forEach((each, count) -> byName.put(each.name(), count));
        model.addAttribute("counts", byName);
        return "dies/list";
    }

    /** @param kind optional: the kind the form starts with */
    @GetMapping("/new")
    public String create(@RequestParam(required = false) DieKind kind, Model model) {
        DieForm form = new DieForm();
        form.setKind(kind == null ? DieKind.SIZING : kind);
        return form(form, null, model);
    }

    @GetMapping("/{id}/edit")
    public String edit(@PathVariable UUID id, Model model) {
        AppUser user = access.viewing(ownerOf(id), model);
        Die die = find(id, user);
        DieForm form = new DieForm();
        form.setKind(die.getKind());
        form.setManufacturer(die.getManufacturer());
        form.setModel(die.getModel());
        form.setCaliber(die.getCaliber());
        form.setCalibration(die.getCalibration());
        form.setBushing(die.isBushing());
        form.setInterchangeableStem(die.isInterchangeableStem());
        return form(form, id, model);
    }

    @PostMapping
    public String saveNew(@Valid @ModelAttribute("form") DieForm form, BindingResult result, Model model,
                          RedirectAttributes redirect) {
        return save(new Die(), null, currentUser.id(), form, result, model, redirect);
    }

    @PostMapping("/{id}")
    public String saveExisting(@PathVariable UUID id, @Valid @ModelAttribute("form") DieForm form,
                               BindingResult result, Model model, RedirectAttributes redirect) {
        AppUser user = access.changing(ownerOf(id), model);
        return save(find(id, user), id, user.getId(), form, result, model, redirect);
    }

    @PostMapping("/{id}/delete")
    public String delete(@PathVariable UUID id, RedirectAttributes redirect) {
        Die die = find(id, access.changing(ownerOf(id)));
        try {
            trash.discard(new TrashService.Ref(TrashService.Kind.DIE, die.getId()), die.getOwner());
            redirect.addFlashAttribute("success", "\"" + die.getModel() + "\" liegt jetzt im Papierkorb.");
        } catch (DataIntegrityViolationException e) {
            redirect.addFlashAttribute("error",
                    "\"" + die.getModel() + "\" wird noch verwendet und kann nicht gelöscht werden.");
        }
        return "redirect:" + PATH;
    }

    private String save(Die die, UUID id, UUID owner, DieForm form, BindingResult result, Model model,
                        RedirectAttributes redirect) {
        boolean fixed = id != null && used(die);
        if (fixed) {
            // what was made with the die stays true, whatever the request says
            form.setKind(die.getKind());
            form.setCaliber(die.getCaliber());
            form.setCalibration(die.getCalibration());
            form.setBushing(die.isBushing());
        }
        if (form.getKind() != null) {
            if (form.getKind().isCaliberSpecific() && form.getCaliber() == null) {
                result.rejectValue("caliber", "required", "Bitte ein Kaliber wählen.");
            }
            if (form.getKind() == DieKind.SIZING && form.getCalibration() == null) {
                result.rejectValue("calibration", "required", "Bitte wählen, wie die Matrize kalibriert.");
            }
        }
        if (form.getManufacturer() != null && !lookup.manufacturerNames().containsKey(form.getManufacturer())) {
            result.rejectValue("manufacturer", "unknown", "Bitte einen Hersteller aus der Liste wählen.");
        }
        if (form.getCaliber() != null && !lookup.caliberNames().containsKey(form.getCaliber())) {
            result.rejectValue("caliber", "unknown", "Bitte ein Kaliber aus der Liste wählen.");
        }
        if (!result.hasErrors()) {
            boolean sizing = form.getKind() == DieKind.SIZING;
            // never from the request: who creates the die, or who it belongs to already
            die.setOwner(owner);
            die.setKind(form.getKind());
            die.setManufacturer(form.getManufacturer());
            die.setModel(form.getModel().strip());
            die.setCaliber(form.getCaliber());
            // only a sizing die sizes
            die.setCalibration(sizing ? form.getCalibration() : null);
            die.setBushing(sizing && form.isBushing());
            die.setInterchangeableStem(form.getKind() == DieKind.SEATING && form.isInterchangeableStem());
            try {
                repository.save(die);
                redirect.addFlashAttribute("success", "\"" + die.getModel() + "\" wurde gespeichert.");
                return "redirect:" + PATH;
            } catch (DuplicateKeyException e) {
                result.reject("duplicate", "Diese Matrize (Art, Hersteller, Bezeichnung, Kaliber) hast du bereits angelegt.");
            }
        }
        return form(form, id, model);
    }

    /** Whether cases were prepared or cartridges loaded with the die. */
    private boolean used(Die die) {
        UUID owner = die.getOwner();
        return switch (die.getKind()) {
            case SIZING -> processedCases.countByOwnerAndSizingDie(owner, die.getId()) > 0;
            case EXPANDER -> processedCases.countByOwnerAndExpanderDie(owner, die.getId()) > 0;
            case SEATING -> cartridgeBatches.countByOwnerAndSeatingDie(owner, die.getId()) > 0;
            case CRIMP -> cartridgeBatches.countByOwnerAndCrimpDie(owner, die.getId()) > 0;
        };
    }

    /** @param id null for a new die */
    private String form(DieForm form, UUID id, Model model) {
        model.addAttribute("form", form);
        model.addAttribute("locked", id != null && repository.findById(id).map(this::used).orElse(false));
        model.addAttribute("kinds", DieKind.values());
        model.addAttribute("calibrations", Calibration.values());
        model.addAttribute("manufacturers", lookup.manufacturers());
        // only the chosen caliber; the others are searched (search-select.js)
        model.addAttribute("caliberChoice", form.getCaliber() == null ? List.of()
                : lookup.calibers().stream().filter(caliber -> caliber.getId().equals(form.getCaliber())).toList());
        model.addAttribute("action", id == null ? PATH : PATH + "/" + id);
        model.addAttribute("deleteAction", id == null ? null : PATH + "/" + id + "/delete");
        return "dies/form";
    }

    private Die find(UUID id, AppUser user) {
        return repository.findByIdAndOwner(id, user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    /** Whose entry this is; 404 if there is none with this id. */
    private UUID ownerOf(UUID id) {
        return repository.findById(id).map(Die::getOwner)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    /** @param detail whether the tab has a column for how a die sizes or which stems it takes */
    private static ListView.Row listRow(DieRow row, boolean detail) {
        java.util.List<ListView.Cell> cells = new java.util.ArrayList<>(List.of(ListView.Cell.of(row.manufacturer()),
                ListView.Cell.of(row.model()), ListView.Cell.of(row.caliber())));
        if (detail) {
            cells.add(ListView.Cell.of(row.sizing()));
        }
        return ListView.Row.of(row.id(), List.of(ListView.Action.open(PATH + "/" + row.id() + "/edit", row.model())),
                cells);
    }
}
