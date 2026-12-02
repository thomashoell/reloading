package de.tho.reloading.web;

import de.tho.reloading.entity.AppUser;
import de.tho.reloading.entity.Powder;
import de.tho.reloading.entity.PowderLot;
import de.tho.reloading.utility.WeightUnit;
import de.tho.reloading.repository.PowderLotRepository;
import de.tho.reloading.repository.PowderRepository;
import de.tho.reloading.user.CurrentUser;
import de.tho.reloading.repository.CartridgeBatchRepository;
import de.tho.reloading.repository.LoadRepository;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestMapping;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Controller
@RequestMapping("/powder-lots")
public class PowderLotController extends AbstractLotController<PowderLot> {

    private final PowderLotRepository repository;
    private final PowderRepository products;

    private final CartridgeBatchRepository cartridgeBatches;
    private final LoadRepository recipes;

    public PowderLotController(PowderLotRepository repository, PowderRepository products,
                             CartridgeBatchRepository cartridgeBatches, LoadRepository recipes, MasterDataLookup lookup,
                             CurrentUser currentUser, Access access, Connections connections) {
        super(lookup, currentUser, access, connections);
        this.cartridgeBatches = cartridgeBatches;
        this.recipes = recipes;
        this.repository = repository;
        this.products = products;
    }

    @Override
    protected String path() {
        return "/powder-lots";
    }

    @Override
    protected String title() {
        return "Pulver-Lose";
    }

    @Override
    protected String singular() {
        return "Pulver-Los";
    }

    @Override
    protected String productLabel() {
        return "Pulver";
    }

    @Override
    protected boolean inUse(PowderLot lot) {
        return cartridgeBatches.countByOwnerAndPowderLot(lot.getOwner(), lot.getId()) > 0
                || recipes.countRecipesMadeOf(lot.getOwner(), lot.getId()) > 0;
    }

    @Override
    protected ProductOptions.Kind searchKind() {
        return ProductOptions.Kind.POWDERS;
    }

    @Override
    protected List<ProductOption> products(AppUser user) {
        Map<UUID, String> manufacturers = lookup.manufacturerNames();
        return options(products.findAll(),
                powder -> new ProductOption(powder.getId(), manufacturers.get(powder.getManufacturer()), powder.getName()),
                Comparator.comparing(Powder::getName, String.CASE_INSENSITIVE_ORDER));
    }

    @Override
    protected List<PowderLot> findByOwner(UUID owner) {
        return repository.findByOwner(owner);
    }

    @Override
    protected Optional<PowderLot> findByIdAndOwner(UUID id, UUID owner) {
        return repository.findByIdAndOwner(id, owner);
    }

    @Override
    protected List<PowderLot> findAll() {
        return repository.findAll();
    }

    @Override
    protected Optional<PowderLot> findById(UUID id) {
        return repository.findById(id);
    }

    @Override
    protected UUID ownerOf(PowderLot lot) {
        return lot.getOwner();
    }

    @Override
    protected PowderLot newLot() {
        return new PowderLot();
    }

    @Override
    protected void save(PowderLot lot) {
        repository.save(lot);
    }

    @Override
    protected void delete(PowderLot lot) {
        repository.delete(lot);
    }

    @Override
    protected UUID idOf(PowderLot lot) {
        return lot.getId();
    }

    @Override
    protected UUID productOf(PowderLot lot) {
        return lot.getPowder();
    }

    @Override
    protected String lotNumberOf(PowderLot lot) {
        return lot.getLotNumber();
    }

    @Override
    protected void apply(PowderLot lot, UUID owner, UUID product, String lotNumber) {
        lot.setOwner(owner);
        lot.setPowder(product);
        lot.setLotNumber(lotNumber);
    }

    @Override
    protected boolean packageByWeight() {
        return true;
    }

    @Override
    protected BigDecimal packageSizeOf(PowderLot lot) {
        // grams, whatever weight unit the user prefers: powder comes in 500 g or 1 lb (453.6 g)
        return lot.getPackageWeight() == null ? null : WeightUnit.GRAM.fromSi(lot.getPackageWeight());
    }

    @Override
    protected void applyPackageSize(PowderLot lot, BigDecimal size) {
        lot.setPackageWeight(size == null ? null : WeightUnit.GRAM.toSi(size));
    }
}
