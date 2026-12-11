package de.tho.reloading.web;

import de.tho.reloading.entity.AppUser;
import de.tho.reloading.entity.Lot;
import de.tho.reloading.service.TrashService;
import de.tho.reloading.user.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.ui.Model;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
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
public abstract class AbstractLotController<L extends Lot> {

    static final String USED_UP = "Dieses Los ist verladen und bleibt, wie es ist.";
    // 100 kg of powder in grams, or a hundred thousand pieces
    private static final BigDecimal MAX_PACKAGE = new BigDecimal("100000");

    /** e.g. "100 Stück", "500 g"; empty if unknown. */
    private String packageText(L lot) {
        BigDecimal size = packageSizeOf(lot);
        if (size == null) {
            return "";
        }
        BigDecimal plain = size.stripTrailingZeros();
        return (plain.scale() < 0 ? plain.setScale(0) : plain).toPlainString() + (packageByWeight() ? " g" : " Stück");
    }

    protected final MasterDataLookup lookup;
    // set by Spring, so that the four lot controllers need not pass it on
    private TrashService trash;
    private final CurrentUser currentUser;
    private final Connections connections;
    private final Access access;

    protected AbstractLotController(MasterDataLookup lookup, CurrentUser currentUser, Access access,
                                    Connections connections) {
        this.connections = connections;
        this.lookup = lookup;
        this.currentUser = currentUser;
        this.access = access;
    }

    @org.springframework.beans.factory.annotation.Autowired
    void setTrash(TrashService trash) {
        this.trash = trash;
    }

    /** Path of the list, e.g. /casing-lots; also says which lots go to which kind of trash. */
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

    protected abstract UUID idOf(L lot);

    protected abstract UUID productOf(L lot);

    protected abstract String lotNumberOf(L lot);

    protected abstract void apply(L lot, UUID owner, UUID product, String lotNumber);

    /**
     * Whether something was made of the lot already (a case batch of a casing lot, a cartridge batch of the
     * others). Such a lot stays as it is, so that what was made of it can be traced back.
     */
    protected abstract boolean inUse(L lot);

    /**
     * What the list shows as the lot number: the number, or for a lot without one "ohne", which the subclass may
     * say more precisely (e.g. "ohne (Werksmunition)").
     */
    protected String listedNumberOf(L lot) {
        String number = lotNumberOf(lot);
        return number == null ? "ohne" : number;
    }

    /** Whether the package of a lot is weighed (powder, in grams) rather than counted. */
    protected boolean packageByWeight() {
        return false;
    }

    /** The size of the package in the unit of the form (grams or a count); null if unknown. */
    protected abstract BigDecimal packageSizeOf(L lot);

    /** Stores the size of the package given in the unit of the form; null if unknown. */
    protected abstract void applyPackageSize(L lot, BigDecimal size);

    /** The comment of a lot, shown in a column of its own; null if the kind of lot has none. */
    protected String notesOf(L lot) {
        return null;
    }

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

    /**
     * Whether the lot can do without a product of the master data, because the form names what it is otherwise
     * (casing lots of factory ammunition, see {@link #validate}).
     */
    protected boolean productOptional(LotForm form) {
        return false;
    }

    /** What the list shows as the product of the lot, given the names of all products. */
    protected String productNameOf(L lot, Map<UUID, String> names) {
        return names.get(productOf(lot));
    }

    /** More choices for the form beyond the products, e.g. manufacturers and calibers. */
    protected void describeForm(LotForm form, Model model) {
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
                       ListQuery query,
                       Model model) {
        AppUser user = currentUser.get();
        Map<UUID, String> names = products(user).stream()
                .collect(Collectors.toMap(ProductOption::id, ProductOption::fullName));
        boolean all = Access.ALL.equals(scope);
        List<L> lots = all ? findAll() : findByOwner(user.getId());
        access.describe(model, all, lots, this::idOf, this::ownerOf);
        List<LotRow> rows = lots.stream()
                .map(lot -> new LotRow(idOf(lot), productNameOf(lot, names), listedNumberOf(lot),
                        notesOf(lot) == null ? "" : notesOf(lot), lot.isUsedUp(), packageText(lot)))
                // what is still in stock first
                .sorted(Comparator.comparing(LotRow::usedUp)
                        .thenComparing(LotRow::product, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(LotRow::lotNumber, String.CASE_INSENSITIVE_ORDER))
                .toList();
        model.addAttribute("page", Listing.rows(rows.stream().<ListView.Row>map(this::listRow).toList(), query, page, size,
                path(), Access.filters(all)));
        java.util.List<ListView.Column> columns = new java.util.ArrayList<>(List.of(ListView.Column.of(productLabel()),
                ListView.Column.of("Losnummer"), ListView.Column.end("Gebinde")));
        if (lotNumberOptional()) {
            columns.add(ListView.Column.of("Kommentar"));
        }
        model.addAttribute("columns", columns);
        // only casing and bullet lots have comments
        model.addAttribute("withNotes", lotNumberOptional());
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
        form.setPackageSize(packageSizeOf(lot));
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

    /** Used up ("verladen"): no more changes, no longer offered. */
    @PostMapping("/{id}/used-up")
    public String usedUp(@PathVariable UUID id, RedirectAttributes redirect) {
        return markUsedUp(id, true, redirect);
    }

    /** Back in stock, e.g. if it was marked used up by mistake. */
    @PostMapping("/{id}/in-stock")
    public String inStock(@PathVariable UUID id, RedirectAttributes redirect) {
        return markUsedUp(id, false, redirect);
    }

    private String markUsedUp(UUID id, boolean usedUp, RedirectAttributes redirect) {
        L lot = find(id, access.changing(owner(id)));
        lot.setUsedUp(usedUp);
        save(lot);
        redirect.addFlashAttribute("success", singular() + " " + labelOf(lot)
                + (usedUp ? " ist verladen. Es wird nicht mehr angeboten." : " ist wieder vorrätig."));
        return "redirect:" + path() + "/" + id + "/edit";
    }

    @PostMapping("/{id}/delete")
    public String delete(@PathVariable UUID id, RedirectAttributes redirect) {
        L lot = find(id, access.changing(owner(id)));
        String name = singular() + " " + labelOf(lot);
        try {
            trash.discard(new TrashService.Ref(TrashService.Kind.ofPath(path()), idOf(lot)), ownerOf(lot));
            redirect.addFlashAttribute("success", name + " liegt jetzt im Papierkorb.");
        } catch (DataIntegrityViolationException e) {
            redirect.addFlashAttribute("error", name + " wird noch verwendet und kann nicht gelöscht werden.");
        }
        return "redirect:" + path();
    }

    /** @param user the owner of the lot: who creates it, or who an existing one belongs to */
    private String save(L lot, UUID id, AppUser user, LotForm form, BindingResult result, Model model,
                        RedirectAttributes redirect) {
        if (id != null && lot.isUsedUp()) {
            result.reject("usedUp", USED_UP);
            return form(form, id, user, model);
        }
        // something was made of it: it stays as it is, only the size of its package can still be told
        boolean fixed = id != null && inUse(lot);
        if (fixed) {
            // what was sent for product and number does not count: keep only what concerns the package
            BindingResult sent = result;
            result = new BeanPropertyBindingResult(form, "form");
            sent.getFieldErrors("packageSize").forEach(result::addError);
            model.addAttribute(BindingResult.MODEL_KEY_PREFIX + "form", result);
            form.setProduct(productOf(lot));
            form.setLotNumber(lotNumberOf(lot));
            fill(form, lot);
        }
        if (!fixed && form.getProduct() == null && !productOptional(form)) {
            result.rejectValue("product", "required", "Bitte ein Produkt wählen.");
        }
        if (!fixed && form.getProduct() != null
                && products(user).stream().noneMatch(option -> option.id().equals(form.getProduct()))) {
            result.rejectValue("product", "unknown", "Bitte ein Produkt aus der Liste wählen.");
        }
        if (!fixed) {
            validate(form, result);
        }
        if (form.getPackageSize() != null && !packageByWeight()
                && form.getPackageSize().stripTrailingZeros().scale() > 0) {
            result.rejectValue("packageSize", "fraction", "Die Anzahl ist eine ganze Zahl.");
        }
        if (form.getPackageSize() != null && form.getPackageSize().compareTo(MAX_PACKAGE) > 0) {
            result.rejectValue("packageSize", "tooBig", "Das ist eine sehr große Gebindegröße. Höchstens "
                    + MAX_PACKAGE.toPlainString() + ".");
        }
        if (!result.hasErrors()) {
            String lotNumber = form.getLotNumber() == null || form.getLotNumber().isBlank()
                    ? null : form.getLotNumber().strip();
            if (!fixed) {
                // the owner comes from the login, never from the request
                apply(lot, user.getId(), form.getProduct(), lotNumber);
                applyMore(lot, form);
            }
            applyPackageSize(lot, form.getPackageSize());
            try {
                save(lot);
                redirect.addFlashAttribute("success", singular() + " " + labelOf(lot) + " wurde gespeichert.");
                return "redirect:" + path();
            } catch (DuplicateKeyException e) {
                result.reject("duplicate", "Dieses Los hast du für dieses Produkt bereits angelegt, vielleicht liegt es im Papierkorb.");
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
        L stored = id == null ? null : find(id, user);
        model.addAttribute("locked", stored != null && (inUse(stored) || stored.isUsedUp()));
        model.addAttribute("usedUp", stored != null && stored.isUsedUp());
        model.addAttribute("usedUpAction", stored == null ? null
                : path() + "/" + id + (stored.isUsedUp() ? "/in-stock" : "/used-up"));
        model.addAttribute("searchPath", "/search/" + searchKind().path());
        model.addAttribute("lotNumberOptional", lotNumberOptional());
        model.addAttribute("packageByWeight", packageByWeight());
        model.addAttribute("factoryAmmunitionPossible", factoryAmmunitionPossible());
        describeForm(form, model);
        model.addAttribute("action", id == null ? path() : path() + "/" + id);
        model.addAttribute("deleteAction", id == null ? null : path() + "/" + id + "/delete");
        if (id != null) {
            describe(id, user, model);
        }
        model.addAttribute("links", stored == null ? null : connections.ofLot(stored, user));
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

    /** A row of the list; a lot without number is shown muted, a used up one says so. */
    private ListView.Row listRow(LotRow row) {
        ListView.Cell number = ListView.Cell.of(row.lotNumber())
                .withBadge(row.usedUp() ? "verladen" : null, "secondary");
        java.util.List<ListView.Cell> cells = new java.util.ArrayList<>(List.of(ListView.Cell.of(row.product()),
                row.lotNumber().startsWith("ohne") ? number.asMuted() : number,
                ListView.Cell.of(row.packageSize()).number()));
        if (lotNumberOptional()) {
            cells.add(ListView.Cell.of(row.notes()));
        }
        return ListView.Row.of(row.id(), List.of(ListView.Action.open(path() + "/" + row.id() + "/edit",
                "Los " + row.lotNumber())), cells);
    }
}
