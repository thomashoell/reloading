package de.tho.reloading.web;

import de.tho.reloading.service.TrashService;
import de.tho.reloading.entity.AppUser;
import de.tho.reloading.entity.Rifle;
import de.tho.reloading.repository.CartridgeBatchRepository;
import de.tho.reloading.repository.ProcessedCaseRepository;
import de.tho.reloading.repository.RifleRepository;
import de.tho.reloading.repository.VelocitySeriesRepository;
import de.tho.reloading.user.CurrentUser;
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

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * User data: a user only sees and changes the rifles they own. Every access goes through
 * {@link RifleRepository#findByIdAndOwner}, so the id of another user's rifle leads to "not found".
 * The database stores SI units. The form always sends millimeters (an inch field next to each length is
 * converted in the browser, see static/js/length-field.js); the list shows millimeters and inches.
 */
@Controller
@RequestMapping("/rifles")
public class RifleController {

    private static final String PATH = "/rifles";

    private final RifleRepository repository;
    private final CartridgeBatchRepository cartridgeBatches;
    private final VelocitySeriesRepository velocitySeries;
    private final ProcessedCaseRepository processedCases;
    private final MasterDataLookup lookup;
    private final CurrentUser currentUser;
    private final Access access;

    private final TrashService trash;

    public RifleController(RifleRepository repository, CartridgeBatchRepository cartridgeBatches,
                           VelocitySeriesRepository velocitySeries, ProcessedCaseRepository processedCases,
                           MasterDataLookup lookup, CurrentUser currentUser, Access access, TrashService trash) {
        this.trash = trash;
        this.cartridgeBatches = cartridgeBatches;
        this.velocitySeries = velocitySeries;
        this.processedCases = processedCases;
        this.repository = repository;
        this.lookup = lookup;
        this.currentUser = currentUser;
        this.access = access;
    }

    @GetMapping
    public String list(@RequestParam(required = false) String scope,
                       @RequestParam(required = false) Integer page,
                       @RequestParam(required = false) Integer size,
                       ListQuery query,
                       Model model) {
        AppUser user = currentUser.get();
        Map<UUID, String> manufacturers = lookup.manufacturerNames();
        Map<UUID, String> calibers = lookup.caliberNames();
        boolean all = Access.ALL.equals(scope);
        List<Rifle> rifles = all ? repository.findAll() : repository.findByOwner(user.getId());
        access.describe(model, all, rifles, Rifle::getId, Rifle::getOwner);
        List<RifleRow> rows = rifles.stream()
                .map(rifle -> new RifleRow(
                        rifle.getId(),
                        rifle.getName(),
                        manufacturers.get(rifle.getManufacturer()),
                        rifle.getModel() == null ? "" : rifle.getModel(),
                        calibers.get(rifle.getCaliber()),
                        LengthUnit.formatMillimetersAndInches(rifle.getBarrelLength()),
                        LengthUnit.formatMillimetersAndInches(rifle.getLengthOfTwist()),
                        rifle.getWeight() == null ? ""
                                : rifle.getWeight().stripTrailingZeros().toPlainString() + " kg"))
                .sorted(Comparator.comparing(RifleRow::name, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(RifleRow::caliber, String.CASE_INSENSITIVE_ORDER))
                .toList();
        model.addAttribute("page", Listing.rows(rows.stream().<ListView.Row>map(RifleController::listRow).toList(), query, page, size,
                PATH, Access.filters(all)));
        model.addAttribute("columns", ListView.columns(ListView.Column.of("Bezeichnung"),
                ListView.Column.of("Hersteller"), ListView.Column.of("Modell"), ListView.Column.of("Kaliber"),
                ListView.Column.end("Lauflänge"), ListView.Column.end("Dralllänge"), ListView.Column.end("Gewicht")));
        return "rifles/list";
    }

    @GetMapping("/new")
    public String create(Model model) {
        return form(new RifleForm(), null, model);
    }

    @GetMapping("/{id}/edit")
    public String edit(@PathVariable UUID id, Model model) {
        AppUser user = access.viewing(ownerOf(id), model);
        Rifle rifle = find(id, user);
        RifleForm form = new RifleForm();
        form.setName(rifle.getName());
        form.setManufacturer(rifle.getManufacturer());
        form.setModel(rifle.getModel());
        form.setCaliber(rifle.getCaliber());
        form.setBarrelLength(LengthUnit.MILLIMETER.fromSi(rifle.getBarrelLength()));
        form.setLengthOfTwist(LengthUnit.MILLIMETER.fromSi(rifle.getLengthOfTwist()));
        form.setWeight(rifle.getWeight());
        return form(form, id, model);
    }

    @PostMapping
    public String saveNew(@Valid @ModelAttribute("form") RifleForm form, BindingResult result, Model model,
                          RedirectAttributes redirect) {
        return save(new Rifle(), null, currentUser.id(), form, result, model, redirect);
    }

    @PostMapping("/{id}")
    public String saveExisting(@PathVariable UUID id, @Valid @ModelAttribute("form") RifleForm form,
                               BindingResult result, Model model, RedirectAttributes redirect) {
        AppUser user = access.changing(ownerOf(id), model);
        return save(find(id, user), id, user.getId(), form, result, model, redirect);
    }

    @PostMapping("/{id}/delete")
    public String delete(@PathVariable UUID id, RedirectAttributes redirect) {
        Rifle rifle = find(id, access.changing(ownerOf(id)));
        try {
            trash.discard(new TrashService.Ref(TrashService.Kind.RIFLE, rifle.getId()), rifle.getOwner());
            redirect.addFlashAttribute("success", "\"" + rifle.getName() + "\" liegt jetzt im Papierkorb.");
        } catch (DataIntegrityViolationException e) {
            redirect.addFlashAttribute("error",
                    "\"" + rifle.getName() + "\" wird noch verwendet und kann nicht gelöscht werden.");
        }
        return "redirect:" + PATH;
    }

    private String save(Rifle rifle, UUID id, UUID owner, RifleForm form, BindingResult result, Model model,
                        RedirectAttributes redirect) {
        // a rifle that was used keeps what shapes the results: caliber, barrel and twist; whatever the request says
        boolean fixed = id != null && used(rifle);
        if (!result.hasErrors()) {
            // never from the request: who creates the rifle, or who it belongs to already
            rifle.setOwner(owner);
            rifle.setName(form.getName().strip());
            rifle.setManufacturer(form.getManufacturer());
            rifle.setModel(form.getModel() == null || form.getModel().isBlank() ? null : form.getModel().strip());
            if (!fixed) {
                rifle.setCaliber(form.getCaliber());
                rifle.setBarrelLength(LengthUnit.MILLIMETER.toSi(form.getBarrelLength()));
                rifle.setLengthOfTwist(LengthUnit.MILLIMETER.toSi(form.getLengthOfTwist()));
            }
            rifle.setWeight(form.getWeight());
            try {
                repository.save(rifle);
                redirect.addFlashAttribute("success", "\"" + rifle.getName() + "\" wurde gespeichert.");
                return "redirect:" + PATH;
            } catch (DuplicateKeyException e) {
                result.reject("duplicate", "Diese Waffe (Hersteller, Bezeichnung, Kaliber) hast du bereits angelegt.");
            }
        }
        return form(form, id, model);
    }

    /** Whether cartridges were loaded for the rifle, velocities measured with it or cases fired from it. */
    private boolean used(Rifle rifle) {
        return cartridgeBatches.countByOwnerAndRifle(rifle.getOwner(), rifle.getId()) > 0
                || velocitySeries.countByOwnerAndRifle(rifle.getOwner(), rifle.getId()) > 0
                || processedCases.countByOwnerAndFiredFrom(rifle.getOwner(), rifle.getId()) > 0;
    }

    /** @param id null for a new rifle */
    private String form(RifleForm form, UUID id, Model model) {
        model.addAttribute("form", form);
        model.addAttribute("measuresLocked", id != null
                && repository.findById(id).map(this::used).orElse(false));
        model.addAttribute("manufacturers", lookup.manufacturers());
        // only the chosen caliber; the others are searched (search-select.js)
        model.addAttribute("caliberChoice", form.getCaliber() == null ? List.of()
                : lookup.calibers().stream().filter(caliber -> caliber.getId().equals(form.getCaliber())).toList());
        model.addAttribute("action", id == null ? PATH : PATH + "/" + id);
        model.addAttribute("deleteAction", id == null ? null : PATH + "/" + id + "/delete");
        model.addAttribute("rifleId", id);
        return "rifles/form";
    }

    private Rifle find(UUID id, AppUser user) {
        return repository.findByIdAndOwner(id, user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    /** Whose entry this is; 404 if there is none with this id. */
    private UUID ownerOf(UUID id) {
        return repository.findById(id).map(Rifle::getOwner)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private static ListView.Row listRow(RifleRow row) {
        return ListView.Row.of(row.id(), List.of(ListView.Action.open(PATH + "/" + row.id() + "/edit", row.name())),
                ListView.Cell.of(row.name()), ListView.Cell.of(row.manufacturer()), ListView.Cell.of(row.model()),
                ListView.Cell.of(row.caliber()), ListView.Cell.of(row.barrelLength()).number(),
                ListView.Cell.of(row.lengthOfTwist()).number(), ListView.Cell.of(row.weight()).number());
    }
}
