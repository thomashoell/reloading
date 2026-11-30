package de.tho.reloading.web;

import de.tho.reloading.entity.AppUser;
import de.tho.reloading.user.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Pages of the lots of one component (casings, bullets, powders, primers): list, create, edit, delete.
 * Lots are user data: a user only sees and changes their own, and every access goes through
 * {@link #findByIdAndOwner}, so the id of another user's lot leads to "not found".
 * The four controllers only differ in the entity and in how a product is named.
 *
 * @param <L> the lot entity
 */
public abstract class AbstractLotController<L> {

    static final String LOCKED = "Aus diesem Los ist schon etwas gemacht, es bleibt, wie es ist.";

    protected final MasterDataLookup lookup;
    private final CurrentUser currentUser;
    private final Access access;

    protected AbstractLotController(MasterDataLookup lookup, CurrentUser currentUser, Access access) {
        this.lookup = lookup;
        this.currentUser = currentUser;
        this.access = access;
    }

    /** Path of the list, e.g. /casing-lots. */
    protected abstract String path();

    /** Heading of the list, e.g. "Hülsen-Lose". */
    protected abstract String title();

    /** One of them, e.g. "Hülsen-Los". */
    protected abstract String singular();

    /** What the product is called, e.g. "Hülse". */
    protected abstract String productLabel();

    /** What the product select box searches, see {@link SearchController}. */
    protected abstract ProductOptions.Kind searchKind();

    /** All products a lot can belong to, in the order they are offered. */
    protected abstract List<ProductOption> products(AppUser user);

    protected abstract List<L> findByOwner(UUID owner);

    protected abstract Optional<L> findByIdAndOwner(UUID id, UUID owner);

    /** The lots of all users. */
    protected abstract List<L> findAll();

    /** Whoever it belongs to. */
    protected abstract Optional<L> findById(UUID id);

    protected abstract UUID ownerOf(L lot);

    protected abstract L newLot();

    protected abstract void save(L lot);

    protected abstract void delete(L lot);

    protected abstract UUID idOf(L lot);

    protected abstract UUID productOf(L lot);

    protected abstract String lotNumberOf(L lot);

    protected abstract void apply(L lot, UUID owner, UUID product, String lotNumber);

    /**
     * Whether something was made of the lot already (a case batch of a casing lot, a cartridge batch of the
     * others). Such a lot stays as it is, so that what was made of it can be traced back.
     */
    protected abstract boolean inUse(L lot);

    /** What the lot is called in lists and messages. */
    protected String labelOf(L lot) {
        return lotNumberOf(lot);
    }

    /** Whether a lot can do without a lot number, see {@link LotForm.Kind}. */
    protected boolean lotNumberOptional() {
        return false;
    }

    /** Whether a lot can be made of what the user fired as factory ammunition. */
    protected boolean factoryAmmunitionPossible() {
        return false;
    }

    /** What the form has to hold beyond a product; reports on the field. */
    protected void validate(LotForm form, BindingResult result) {
        if (form.getLotNumber() == null || form.getLotNumber().isBlank()) {
            result.rejectValue("lotNumber", "required", "Bitte eine Losnummer angeben.");
        }
    }

    /** Fields of the lot beyond product and lot number, to the form. */
    protected void fill(LotForm form, L lot) {
    }

    /** Fields of the form beyond product and lot number, to the lot; called after {@link #apply}. */
    protected void applyMore(L lot, LotForm form) {
    }

    /** More for the page of an existing lot than the form, e.g. its measurements. */
    protected void describe(UUID id, AppUser owner, Model model) {
    }

    @ModelAttribute
    public void page(Model model) {
        model.addAttribute("title", title());
        model.addAttribute("singular", singular());
        model.addAttribute("productLabel", productLabel());
        model.addAttribute("path", path());
    }

    @GetMapping
    public String list(@RequestParam(required = false) String scope,
                       @RequestParam(required = false) Integer page,
                       @RequestParam(required = false) Integer size,
                       Model model) {
        AppUser user = currentUser.get();
        Map<UUID, String> names = products(user).stream()
                .collect(Collectors.toMap(ProductOption::id, ProductOption::fullName));
        boolean all = Access.ALL.equals(scope);
        List<L> lots = all ? findAll() : findByOwner(user.getId());
        access.describe(model, all, lots, this::idOf, this::ownerOf);
        List<LotRow> rows = lots.stream()
                .map(lot -> new LotRow(idOf(lot), names.get(productOf(lot)), labelOf(lot)))
                .sorted(Comparator.comparing(LotRow::product, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(LotRow::lotNumber, String.CASE_INSENSITIVE_ORDER))
                .toList();
        model.addAttribute("page", PageView.of(rows, page, size, path(), Access.filters(all)));
        return "lots/list";
    }

    @GetMapping("/new")
    public String create(Model model) {
        return form(new LotForm(), null, currentUser.get(), model);
    }

    @GetMapping("/{id}/edit")
    public String edit(@PathVariable UUID id, Model model) {
        AppUser user = access.viewing(owner(id), model);
        L lot = find(id, user);
        LotForm form = new LotForm();
        form.setProduct(productOf(lot));
        form.setLotNumber(lotNumberOf(lot));
        fill(form, lot);
        return form(form, id, user, model);
    }

    @PostMapping
    public String saveNew(@Valid @ModelAttribute("form") LotForm form, BindingResult result, Model model,
                          RedirectAttributes redirect) {
        return save(newLot(), null, currentUser.get(), form, result, model, redirect);
    }

    @PostMapping("/{id}")
    public String saveExisting(@PathVariable UUID id, @Valid @ModelAttribute("form") LotForm form,
                               BindingResult result, Model model, RedirectAttributes redirect) {
        AppUser user = access.changing(owner(id), model);
        return save(find(id, user), id, user, form, result, model, redirect);
    }

    @PostMapping("/{id}/delete")
    public String delete(@PathVariable UUID id, RedirectAttributes redirect) {
        L lot = find(id, access.changing(owner(id)));
        String name = singular() + " " + labelOf(lot);
        try {
            delete(lot);
            redirect.addFlashAttribute("success", name + " wurde gelöscht.");
        } catch (DataIntegrityViolationException e) {
            redirect.addFlashAttribute("error", name + " wird noch verwendet und kann nicht gelöscht werden.");
        }
        return "redirect:" + path();
    }

    /** @param user the owner of the lot: who creates it, or who an existing one belongs to */
    private String save(L lot, UUID id, AppUser user, LotForm form, BindingResult result, Model model,
                        RedirectAttributes redirect) {
        if (id != null && inUse(lot)) {
            result.reject("inUse", LOCKED);
        }
        if (form.getProduct() != null
                && products(user).stream().noneMatch(option -> option.id().equals(form.getProduct()))) {
            result.rejectValue("product", "unknown", "Bitte ein Produkt aus der Liste wählen.");
        }
        validate(form, result);
        if (!result.hasErrors()) {
            String lotNumber = form.getLotNumber() == null || form.getLotNumber().isBlank()
                    ? null : form.getLotNumber().strip();
            // the owner comes from the login, never from the request
            apply(lot, user.getId(), form.getProduct(), lotNumber);
            applyMore(lot, form);
            try {
                save(lot);
                redirect.addFlashAttribute("success", singular() + " " + labelOf(lot) + " wurde gespeichert.");
                return "redirect:" + path();
            } catch (DuplicateKeyException e) {
                result.reject("duplicate", "Dieses Los hast du für dieses Produkt bereits angelegt.");
            }
        }
        return form(form, id, user, model);
    }

    /** @param id null for a new lot */
    private String form(LotForm form, UUID id, AppUser user, Model model) {
        // only the chosen product; the others are searched (search-select.js)
        List<ProductOption> chosen = form.getProduct() == null ? List.of()
                : products(user).stream().filter(option -> option.id().equals(form.getProduct())).toList();
        model.addAttribute("form", form);
        model.addAttribute("productChoice", chosen);
        model.addAttribute("locked", id != null && inUse(find(id, user)));
        model.addAttribute("searchPath", "/search/" + searchKind().path());
        model.addAttribute("lotNumberOptional", lotNumberOptional());
        model.addAttribute("factoryAmmunitionPossible", factoryAmmunitionPossible());
        model.addAttribute("action", id == null ? path() : path() + "/" + id);
        model.addAttribute("deleteAction", id == null ? null : path() + "/" + id + "/delete");
        if (id != null) {
            describe(id, user, model);
        }
        return "lots/form";
    }

    /** Whose lot this is; 404 if there is none with this id. */
    private UUID owner(UUID id) {
        return findById(id).map(this::ownerOf).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private L find(UUID id, AppUser user) {
        return findByIdAndOwner(id, user.getId()).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    /** Sorts products by manufacturer first; ties keep the given order. */
    protected static <P> List<ProductOption> options(List<P> products, Function<P, ProductOption> toOption,
                                                     Comparator<P> withinManufacturer) {
        return products.stream()
                .sorted(withinManufacturer)
                .map(toOption)
                .sorted(Comparator.comparing(ProductOption::group, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }
}
