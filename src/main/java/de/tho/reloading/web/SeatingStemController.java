package de.tho.reloading.web;

import de.tho.reloading.service.TrashService;
import de.tho.reloading.entity.AppUser;
import de.tho.reloading.entity.SeatingStem;
import de.tho.reloading.entity.SeatingStemBullet;
import de.tho.reloading.repository.SeatingStemRepository;
import de.tho.reloading.user.CurrentUser;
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

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * User data: the exchangeable stems of seating dies a user owns (Setzstempel), each with the bullets it is made
 * for, as in the catalog of its manufacturer. They are chosen when cartridges are seated with a die that takes
 * stems. The bullets can always be changed: they are only a hint whether a stem fits.
 */
@Controller
@RequestMapping("/seating-stems")
public class SeatingStemController {

    private static final String PATH = "/seating-stems";
    // empty search fields of the form to add bullets with
    private static final int NEW_BULLET_FIELDS = 3;

    private final SeatingStemRepository repository;
    private final ProductOptions options;
    private final MasterDataLookup lookup;
    private final CurrentUser currentUser;
    private final Access access;

    private final TrashService trash;

    public SeatingStemController(SeatingStemRepository repository, ProductOptions options, MasterDataLookup lookup,
                                 CurrentUser currentUser, Access access, TrashService trash) {
        this.trash = trash;
        this.repository = repository;
        this.options = options;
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
        Map<UUID, String> bullets = bulletNames(user);
        boolean all = Access.ALL.equals(scope);
        List<SeatingStem> stems = all ? repository.findAll() : repository.findByOwner(user.getId());
        access.describe(model, all, stems, SeatingStem::getId, SeatingStem::getOwner);
        List<SeatingStemRow> rows = stems.stream()
                .map(stem -> new SeatingStemRow(stem.getId(),
                        stem.getManufacturer() == null ? "" : manufacturers.get(stem.getManufacturer()), stem.getCode(),
                        stem.getBullets().stream().map(bullet -> bullets.get(bullet.bullet())).filter(Objects::nonNull)
                                .sorted(String.CASE_INSENSITIVE_ORDER).toList()))
                .sorted(Comparator.comparing(SeatingStemRow::manufacturer, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(SeatingStemRow::code, String.CASE_INSENSITIVE_ORDER))
                .toList();
        model.addAttribute("page", Listing.rows(rows.stream().<ListView.Row>map(SeatingStemController::listRow).toList(), query, page, size,
                PATH, Access.filters(all)));
        model.addAttribute("columns", ListView.columns(ListView.Column.of("Hersteller"), ListView.Column.of("Code"),
                ListView.Column.of("Für Geschosse")));
        return "seating-stems/list";
    }

    @GetMapping("/new")
    public String create(Model model) {
        return form(new SeatingStemForm(), null, currentUser.get(), model);
    }

    @GetMapping("/{id}/edit")
    public String edit(@PathVariable UUID id, Model model) {
        AppUser user = access.viewing(ownerOf(id), model);
        SeatingStem stem = find(id, user);
        SeatingStemForm form = new SeatingStemForm();
        form.setManufacturer(stem.getManufacturer());
        form.setCode(stem.getCode());
        form.setBullets(new ArrayList<>(stem.getBullets().stream().map(SeatingStemBullet::bullet).toList()));
        return form(form, id, user, model);
    }

    @PostMapping
    public String saveNew(@Valid @ModelAttribute("form") SeatingStemForm form, BindingResult result, Model model,
                          RedirectAttributes redirect) {
        return save(new SeatingStem(), null, currentUser.get(), form, result, model, redirect);
    }

    @PostMapping("/{id}")
    public String saveExisting(@PathVariable UUID id, @Valid @ModelAttribute("form") SeatingStemForm form,
                               BindingResult result, Model model, RedirectAttributes redirect) {
        AppUser user = access.changing(ownerOf(id), model);
        return save(find(id, user), id, user, form, result, model, redirect);
    }

    @PostMapping("/{id}/delete")
    public String delete(@PathVariable UUID id, RedirectAttributes redirect) {
        SeatingStem stem = find(id, access.changing(ownerOf(id)));
        try {
            trash.discard(new TrashService.Ref(TrashService.Kind.SEATING_STEM, stem.getId()), stem.getOwner());
            redirect.addFlashAttribute("success", "\"" + stem.getCode() + "\" liegt jetzt im Papierkorb.");
        } catch (DataIntegrityViolationException e) {
            redirect.addFlashAttribute("error",
                    "\"" + stem.getCode() + "\" wird noch verwendet und kann nicht gelöscht werden.");
        }
        return "redirect:" + PATH;
    }

    private String save(SeatingStem stem, UUID id, AppUser user, SeatingStemForm form, BindingResult result,
                        Model model, RedirectAttributes redirect) {
        if (form.getManufacturer() != null && !lookup.manufacturerNames().containsKey(form.getManufacturer())) {
            result.rejectValue("manufacturer", "unknown", "Bitte einen Hersteller aus der Liste wählen.");
        }
        Set<UUID> chosen = form.getBullets().stream().filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        Map<UUID, String> known = bulletNames(user);
        if (!known.keySet().containsAll(chosen)) {
            result.rejectValue("bullets", "unknown", "Bitte Geschosse aus der Liste wählen.");
        }
        form.setBullets(new ArrayList<>(chosen));
        if (!result.hasErrors()) {
            // never from the request: who creates the stem, or who it belongs to already
            stem.setOwner(user.getId());
            stem.setManufacturer(form.getManufacturer());
            stem.setCode(form.getCode().strip());
            stem.setBullets(chosen.stream().map(SeatingStemBullet::new).collect(Collectors.toSet()));
            try {
                repository.save(stem);
                redirect.addFlashAttribute("success", "\"" + stem.getCode() + "\" wurde gespeichert.");
                return "redirect:" + PATH;
            } catch (DuplicateKeyException e) {
                result.reject("duplicate", "Diesen Setzstempel (Hersteller, Code) hast du bereits angelegt.");
            }
        }
        return form(form, id, user, model);
    }

    /** @param id null for a new stem */
    private String form(SeatingStemForm form, UUID id, AppUser user, Model model) {
        Map<UUID, String> bullets = bulletNames(user);
        List<ProductOption> chosen = form.getBullets().stream().filter(bullets::containsKey)
                .map(bullet -> new ProductOption(bullet, "", bullets.get(bullet)))
                .sorted(Comparator.comparing(ProductOption::label, String.CASE_INSENSITIVE_ORDER))
                .toList();
        model.addAttribute("form", form);
        model.addAttribute("chosenBullets", chosen);
        model.addAttribute("newBulletFields", java.util.stream.IntStream.range(0, NEW_BULLET_FIELDS).boxed().toList());
        model.addAttribute("manufacturers", lookup.manufacturers());
        model.addAttribute("action", id == null ? PATH : PATH + "/" + id);
        model.addAttribute("deleteAction", id == null ? null : PATH + "/" + id + "/delete");
        return "seating-stems/form";
    }

    /** All bullets of the master data: id to "Hornady ELD Match, .264 in (6.71 mm), 140 gr (9.1 g)". */
    private Map<UUID, String> bulletNames(AppUser user) {
        return options.of(ProductOptions.Kind.BULLETS, null, user).stream()
                .collect(Collectors.toMap(ProductOption::id, ProductOption::fullName, (a, b) -> a));
    }

    private SeatingStem find(UUID id, AppUser user) {
        return repository.findByIdAndOwner(id, user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    /** Whose entry this is; 404 if there is none with this id. */
    private UUID ownerOf(UUID id) {
        return repository.findById(id).map(SeatingStem::getOwner)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private static ListView.Row listRow(SeatingStemRow row) {
        return ListView.Row.of(row.id(), List.of(ListView.Action.open(PATH + "/" + row.id() + "/edit", row.code())),
                ListView.Cell.of(row.manufacturer()), ListView.Cell.code(row.code()),
                ListView.Cell.lines(row.bullets(), "keine eingetragen"));
    }
}
