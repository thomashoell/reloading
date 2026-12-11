package de.tho.reloading.web;

import de.tho.reloading.service.TrashService;
import de.tho.reloading.entity.AppUser;
import de.tho.reloading.entity.DiePart;
import de.tho.reloading.repository.DiePartRepository;
import de.tho.reloading.repository.ProcessedCaseRepository;
import de.tho.reloading.user.CurrentUser;
import de.tho.reloading.utility.DiePartKind;
import de.tho.reloading.utility.LengthUnit;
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

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * User data: the bushings of sizing dies and the mandrels (Aufweitdorne) of expander dies a user owns, in a tab
 * each. They are made for the dies of their manufacturer and chosen with a case batch. One that was used keeps its
 * kind and diameter; manufacturer and name can be corrected.
 */
@Controller
@RequestMapping("/die-parts")
public class DiePartController {

    private static final String PATH = "/die-parts";
    // wider than any neck: 0.1 m
    private static final BigDecimal MAX_DIAMETER_MM = new BigDecimal("100");

    private final DiePartRepository repository;
    private final ProcessedCaseRepository processedCases;
    private final MasterDataLookup lookup;
    private final CurrentUser currentUser;
    private final Access access;

    private final TrashService trash;

    public DiePartController(DiePartRepository repository, ProcessedCaseRepository processedCases,
                             MasterDataLookup lookup, CurrentUser currentUser, Access access, TrashService trash) {
        this.trash = trash;
        this.repository = repository;
        this.processedCases = processedCases;
        this.lookup = lookup;
        this.currentUser = currentUser;
        this.access = access;
    }

    /** @param kind the tab; without one the first kind that has parts */
    @GetMapping
    public String list(@RequestParam(required = false) String scope,
                       @RequestParam(required = false) DiePartKind kind,
                       @RequestParam(required = false) Integer page,
                       @RequestParam(required = false) Integer size,
                       ListQuery query,
                       Model model) {
        Map<UUID, String> manufacturers = lookup.manufacturerNames();
        boolean all = Access.ALL.equals(scope);
        List<DiePart> every = all ? repository.findAll() : repository.findByOwner(currentUser.id());
        Map<String, Long> counts = new HashMap<>();
        for (DiePartKind each : DiePartKind.values()) {
            counts.put(each.name(), every.stream().filter(part -> part.getKind() == each).count());
        }
        DiePartKind tab = kind != null ? kind : Arrays.stream(DiePartKind.values())
                .filter(each -> counts.get(each.name()) > 0).findFirst().orElse(DiePartKind.BUSHING);
        List<DiePart> parts = every.stream().filter(part -> part.getKind() == tab)
                .sorted(Comparator.comparing(DiePart::getDiameter)).toList();
        access.describe(model, all, parts, DiePart::getId, DiePart::getOwner);
        List<DiePartRow> rows = parts.stream()
                .map(part -> new DiePartRow(part.getId(),
                        part.getManufacturer() == null ? "" : manufacturers.get(part.getManufacturer()),
                        part.getKind().format(part.getDiameter()),
                        part.getName() == null ? "" : part.getName()))
                .toList();
        Map<String, Object> filters = Access.filters(all);
        filters.put("kind", tab.name());
        model.addAttribute("page", Listing.rows(rows.stream().<ListView.Row>map(DiePartController::listRow).toList(), query, page, size,
                PATH, filters));
        model.addAttribute("columns", ListView.columns(ListView.Column.of("Hersteller"),
                ListView.Column.end("Durchmesser"), ListView.Column.of("Bezeichnung")));
        model.addAttribute("kinds", DiePartKind.values());
        model.addAttribute("kind", tab);
        model.addAttribute("counts", counts);
        return "die-parts/list";
    }

    @GetMapping("/new")
    public String create(@RequestParam(required = false) DiePartKind kind, Model model) {
        DiePartForm form = new DiePartForm();
        form.setKind(kind == null ? DiePartKind.BUSHING : kind);
        return form(form, null, model);
    }

    @GetMapping("/{id}/edit")
    public String edit(@PathVariable UUID id, Model model) {
        AppUser user = access.viewing(ownerOf(id), model);
        DiePart part = find(id, user);
        DiePartForm form = new DiePartForm();
        form.setKind(part.getKind());
        form.setManufacturer(part.getManufacturer());
        form.setDiameter(LengthUnit.MILLIMETER.fromSi(part.getDiameter()));
        form.setName(part.getName());
        return form(form, id, model);
    }

    @PostMapping
    public String saveNew(@Valid @ModelAttribute("form") DiePartForm form, BindingResult result, Model model,
                          RedirectAttributes redirect) {
        return save(new DiePart(), null, currentUser.id(), form, result, model, redirect);
    }

    @PostMapping("/{id}")
    public String saveExisting(@PathVariable UUID id, @Valid @ModelAttribute("form") DiePartForm form,
                               BindingResult result, Model model, RedirectAttributes redirect) {
        AppUser user = access.changing(ownerOf(id), model);
        return save(find(id, user), id, user.getId(), form, result, model, redirect);
    }

    @PostMapping("/{id}/delete")
    public String delete(@PathVariable UUID id, RedirectAttributes redirect) {
        DiePart part = find(id, access.changing(ownerOf(id)));
        String name = part.getKind().getLabel() + " " + part.getKind().format(part.getDiameter());
        try {
            trash.discard(new TrashService.Ref(TrashService.Kind.DIE_PART, part.getId()), part.getOwner());
            redirect.addFlashAttribute("success", name + " liegt jetzt im Papierkorb.");
        } catch (DataIntegrityViolationException e) {
            redirect.addFlashAttribute("error", name + " wird noch verwendet und kann nicht gelöscht werden.");
        }
        return "redirect:" + PATH + "?kind=" + part.getKind();
    }

    private String save(DiePart part, UUID id, UUID owner, DiePartForm form, BindingResult result, Model model,
                        RedirectAttributes redirect) {
        if (id != null && used(part)) {
            // what was made with it stays true, whatever the request says
            form.setKind(part.getKind());
            form.setDiameter(LengthUnit.MILLIMETER.fromSi(part.getDiameter()));
        }
        if (form.getManufacturer() != null && !lookup.manufacturerNames().containsKey(form.getManufacturer())) {
            result.rejectValue("manufacturer", "unknown", "Bitte einen Hersteller aus der Liste wählen.");
        }
        if (form.getDiameter() != null && form.getDiameter().compareTo(MAX_DIAMETER_MM) >= 0) {
            result.rejectValue("diameter", "tooBig", "Der Durchmesser muss kleiner als 100 mm sein.");
        }
        if (!result.hasErrors()) {
            // never from the request: who creates it, or who it belongs to already
            part.setOwner(owner);
            part.setKind(form.getKind());
            part.setManufacturer(form.getManufacturer());
            part.setDiameter(LengthUnit.MILLIMETER.toSi(form.getDiameter()));
            part.setName(form.getName() == null || form.getName().isBlank() ? null : form.getName().strip());
            try {
                repository.save(part);
                redirect.addFlashAttribute("success", part.getKind().getLabel() + " "
                        + part.getKind().format(part.getDiameter()) + " wurde gespeichert.");
                return "redirect:" + PATH + "?kind=" + part.getKind();
            } catch (DuplicateKeyException e) {
                result.reject("duplicate", "Das hast du mit diesem Hersteller, Durchmesser und dieser Bezeichnung bereits angelegt.");
            }
        }
        return form(form, id, model);
    }

    /** Whether a case batch was prepared with it. */
    private boolean used(DiePart part) {
        return switch (part.getKind()) {
            case BUSHING -> processedCases.countByOwnerAndBushing(part.getOwner(), part.getId()) > 0;
            case MANDREL -> processedCases.countByOwnerAndMandrel(part.getOwner(), part.getId()) > 0;
        };
    }

    /** @param id null for a new part */
    private String form(DiePartForm form, UUID id, Model model) {
        model.addAttribute("form", form);
        model.addAttribute("locked", id != null && repository.findById(id).map(this::used).orElse(false));
        model.addAttribute("kinds", DiePartKind.values());
        model.addAttribute("manufacturers", lookup.manufacturers());
        model.addAttribute("action", id == null ? PATH : PATH + "/" + id);
        model.addAttribute("deleteAction", id == null ? null : PATH + "/" + id + "/delete");
        return "die-parts/form";
    }

    private DiePart find(UUID id, AppUser user) {
        return repository.findByIdAndOwner(id, user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    /** Whose entry this is; 404 if there is none with this id. */
    private UUID ownerOf(UUID id) {
        return repository.findById(id).map(DiePart::getOwner)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private static ListView.Row listRow(DiePartRow row) {
        return ListView.Row.of(row.id(), List.of(ListView.Action.open(PATH + "/" + row.id() + "/edit", row.diameter())),
                ListView.Cell.of(row.manufacturer()), ListView.Cell.of(row.diameter()).number(),
                ListView.Cell.of(row.name()));
    }
}
