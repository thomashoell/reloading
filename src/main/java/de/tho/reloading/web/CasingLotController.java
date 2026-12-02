package de.tho.reloading.web;

import de.tho.reloading.entity.AppUser;
import de.tho.reloading.entity.Casing;
import de.tho.reloading.entity.CasingLot;
import de.tho.reloading.repository.CasingLotRepository;
import de.tho.reloading.repository.CasingRepository;
import de.tho.reloading.user.CurrentUser;
import de.tho.reloading.repository.CartridgeBatchRepository;
import de.tho.reloading.repository.LoadRepository;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.RequestMapping;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Controller
@RequestMapping("/casing-lots")
public class CasingLotController extends AbstractLotController<CasingLot> {

    private final CasingLotRepository repository;
    private final CasingRepository products;
    private final CasingProducts casingProducts;

    private final CartridgeBatchRepository cartridgeBatches;
    private final LoadRepository recipes;

    public CasingLotController(CasingLotRepository repository, CasingRepository products,
                             CartridgeBatchRepository cartridgeBatches, LoadRepository recipes, MasterDataLookup lookup,
                             CurrentUser currentUser, Access access, Connections connections,
                             CasingProducts casingProducts) {
        super(lookup, currentUser, access, connections);
        this.casingProducts = casingProducts;
        this.cartridgeBatches = cartridgeBatches;
        this.recipes = recipes;
        this.repository = repository;
        this.products = products;
    }

    @Override
    protected String path() {
        return "/casing-lots";
    }

    @Override
    protected String title() {
        return "Hülsen-Lose";
    }

    @Override
    protected String singular() {
        return "Hülsen-Los";
    }

    @Override
    protected String productLabel() {
        return "Hülse";
    }

    @Override
    protected boolean inUse(CasingLot lot) {
        return cartridgeBatches.countByOwnerAndCasingLot(lot.getOwner(), lot.getId()) > 0
                || recipes.countRecipesMadeOfCasingLot(lot.getOwner(), lot.getId()) > 0;
    }

    @Override
    protected ProductOptions.Kind searchKind() {
        return ProductOptions.Kind.CASINGS;
    }

    @Override
    protected List<ProductOption> products(AppUser user) {
        Map<UUID, String> manufacturers = lookup.manufacturerNames();
        Map<UUID, String> calibers = lookup.caliberNames();
        return options(products.findAll(),
                casing -> new ProductOption(casing.getId(), manufacturers.get(casing.getManufacturer()),
                        casing.describe(null, calibers.get(casing.getCaliber()))),
                Comparator.comparing((Casing casing) -> calibers.get(casing.getCaliber()), String.CASE_INSENSITIVE_ORDER));
    }

    @Override
    protected List<CasingLot> findByOwner(UUID owner) {
        return repository.findByOwner(owner);
    }

    @Override
    protected Optional<CasingLot> findByIdAndOwner(UUID id, UUID owner) {
        return repository.findByIdAndOwner(id, owner);
    }

    @Override
    protected List<CasingLot> findAll() {
        return repository.findAll();
    }

    @Override
    protected Optional<CasingLot> findById(UUID id) {
        return repository.findById(id);
    }

    @Override
    protected UUID ownerOf(CasingLot lot) {
        return lot.getOwner();
    }

    @Override
    protected CasingLot newLot() {
        return new CasingLot();
    }

    @Override
    protected void save(CasingLot lot) {
        repository.save(lot);
    }

    @Override
    protected void delete(CasingLot lot) {
        repository.delete(lot);
    }

    @Override
    protected UUID idOf(CasingLot lot) {
        return lot.getId();
    }

    @Override
    protected UUID productOf(CasingLot lot) {
        return lot.getCasing();
    }

    @Override
    protected String lotNumberOf(CasingLot lot) {
        return lot.getLotNumber();
    }

    @Override
    protected void apply(CasingLot lot, UUID owner, UUID product, String lotNumber) {
        lot.setOwner(owner);
        lot.setCasing(product);
        lot.setLotNumber(lotNumber);
    }

    @Override
    protected String labelOf(CasingLot lot) {
        return lot.describe();
    }

    @Override
    protected String listedNumberOf(CasingLot lot) {
        if (lot.getLotNumber() != null) {
            return lot.getLotNumber();
        }
        return lot.isFactoryAmmunition() ? "ohne (Werksmunition)" : "ohne";
    }

    @Override
    protected String notesOf(CasingLot lot) {
        return lot.getNotes();
    }

    @Override
    protected boolean lotNumberOptional() {
        return true;
    }

    @Override
    protected boolean factoryAmmunitionPossible() {
        return true;
    }

    /** Cases of factory ammunition can do without a casing of the master data, see {@link #validate}. */
    @Override
    protected boolean productOptional(LotForm form) {
        return form.getKind() == LotForm.Kind.FACTORY_AMMUNITION;
    }

    @Override
    protected String productNameOf(CasingLot lot, Map<UUID, String> names) {
        return lot.getCasing() == null ? casingProducts.describe(lot) : names.get(lot.getCasing());
    }

    /** All manufacturers, and the caliber chosen so far; the others are searched (search-select.js). */
    @Override
    protected void describeForm(LotForm form, Model model) {
        model.addAttribute("manufacturers", lookup.manufacturers());
        Map<UUID, String> calibers = lookup.caliberNames();
        model.addAttribute("caliberChoice", form.getCaliber() == null || !calibers.containsKey(form.getCaliber())
                ? Map.of() : Map.of(form.getCaliber(), calibers.get(form.getCaliber())));
    }

    /**
     * Bought cases have a lot number. Cases of fired factory ammunition have none; they are a casing of the
     * master data, or the manufacturer of the ammunition and its caliber, and maybe what the ammunition is
     * called. If the lot number is not known, the notes have to say what the cases are.
     */
    @Override
    protected void validate(LotForm form, BindingResult result) {
        if (form.getKind() == LotForm.Kind.FACTORY_AMMUNITION) {
            if (form.getProduct() == null) {
                if (form.getManufacturer() == null) {
                    result.rejectValue("manufacturer", "required",
                            "Bitte eine Hülse wählen oder den Hersteller der Munition angeben.");
                } else if (!lookup.manufacturerNames().containsKey(form.getManufacturer())) {
                    result.rejectValue("manufacturer", "unknown", "Bitte einen Hersteller aus der Liste wählen.");
                }
                if (form.getCaliber() == null) {
                    result.rejectValue("caliber", "required",
                            "Bitte eine Hülse wählen oder das Kaliber der Munition angeben.");
                } else if (!lookup.caliberNames().containsKey(form.getCaliber())) {
                    result.rejectValue("caliber", "unknown", "Bitte ein Kaliber aus der Liste wählen.");
                }
            }
            return;
        }
        if (form.getKind() == LotForm.Kind.UNKNOWN) {
            if (form.getNotes() == null || form.getNotes().isBlank()) {
                result.rejectValue("notes", "required",
                        "Ohne Losnummer bitte im Kommentar festhalten, was das für Hülsen sind.");
            }
            return;
        }
        super.validate(form, result);
    }

    @Override
    protected void fill(LotForm form, CasingLot lot) {
        form.setKind(lot.isFactoryAmmunition() ? LotForm.Kind.FACTORY_AMMUNITION
                : lot.getLotNumber() == null ? LotForm.Kind.UNKNOWN : LotForm.Kind.KNOWN);
        form.setNotes(lot.getNotes());
        form.setManufacturer(lot.getManufacturer());
        form.setCaliber(lot.getCaliber());
        form.setDesignation(lot.getDesignation());
    }

    @Override
    protected void applyMore(CasingLot lot, LotForm form) {
        LotForm.Kind kind = form.getKind() == null ? LotForm.Kind.KNOWN : form.getKind();
        if (kind != LotForm.Kind.KNOWN) {
            // whatever was typed into the field
            lot.setLotNumber(null);
        }
        lot.setFactoryAmmunition(kind == LotForm.Kind.FACTORY_AMMUNITION);
        // without a casing: what the ammunition was; with one, the casing says it all
        boolean free = kind == LotForm.Kind.FACTORY_AMMUNITION && lot.getCasing() == null;
        lot.setManufacturer(free ? form.getManufacturer() : null);
        lot.setCaliber(free ? form.getCaliber() : null);
        lot.setDesignation(free && form.getDesignation() != null && !form.getDesignation().isBlank()
                ? form.getDesignation().strip() : null);
        lot.setNotes(form.getNotes() == null || form.getNotes().isBlank() ? null : form.getNotes().strip());
    }

    @Override
    protected BigDecimal packageSizeOf(CasingLot lot) {
        return lot.getPackageQuantity() == null ? null : BigDecimal.valueOf(lot.getPackageQuantity());
    }

    @Override
    protected void applyPackageSize(CasingLot lot, BigDecimal size) {
        lot.setPackageQuantity(size == null ? null : size.intValueExact());
    }
}
