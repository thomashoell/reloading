package de.tho.reloading.web;

import de.tho.reloading.entity.Casing;
import de.tho.reloading.entity.CasingLot;
import de.tho.reloading.entity.ProcessedCase;
import de.tho.reloading.entity.Recipe;
import de.tho.reloading.repository.CasingLotRepository;
import de.tho.reloading.repository.CasingRepository;
import de.tho.reloading.repository.ProcessedCaseRepository;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;

/**
 * What the cases of a casing lot are: a casing of the master data, or, for cases of fired factory ammunition, the
 * manufacturer of the ammunition, its caliber and optionally what the ammunition is called. Everything that needs
 * the caliber or the name of cases asks here, not the casing of a lot or recipe, which is missing for the latter.
 */
@Component
public class CasingProducts {

    /**
     * What cases are. Two lots hold the same cases if their products are equal.
     *
     * @param casing       the casing of the master data; null for factory ammunition named by the lot
     * @param manufacturer of the casing or of the ammunition
     * @param caliber      of the casing or of the ammunition
     * @param designation  what the ammunition is called, e.g. "HIT Short Rifle"; null for a casing
     */
    public record Product(UUID casing, UUID manufacturer, UUID caliber, String designation) {
    }

    private final CasingRepository casings;
    private final CasingLotRepository lots;
    private final ProcessedCaseRepository processedCases;
    private final MasterDataLookup lookup;

    public CasingProducts(CasingRepository casings, CasingLotRepository lots, ProcessedCaseRepository processedCases,
                          MasterDataLookup lookup) {
        this.casings = casings;
        this.lots = lots;
        this.processedCases = processedCases;
        this.lookup = lookup;
    }

    /** What the cases of the lot are; null if its casing is gone. */
    public Product of(CasingLot lot) {
        if (lot == null) {
            return null;
        }
        if (lot.getCasing() == null) {
            return new Product(null, lot.getManufacturer(), lot.getCaliber(), lot.getDesignation());
        }
        return ofCasing(lot.getCasing());
    }

    /** A casing of the master data as a product; null if there is no such casing. */
    public Product ofCasing(UUID casing) {
        return casing == null ? null : casings.findById(casing)
                .map(found -> new Product(found.getId(), found.getManufacturer(), found.getCaliber(), null))
                .orElse(null);
    }

    /** What the cases of the batch are; null if its lot is gone. */
    public Product of(ProcessedCase cases) {
        return cases == null ? null : lots.findById(cases.getCasingLot()).map(this::of).orElse(null);
    }

    /**
     * What a recipe is loaded into: the cases of its case batch, or, for a recipe from before that only names
     * products, its casing.
     */
    public Product of(Recipe recipe) {
        if (recipe.getProcessedCase() != null) {
            return processedCases.findById(recipe.getProcessedCase()).map(this::of).orElse(null);
        }
        return ofCasing(recipe.getCasing());
    }

    public UUID caliberOf(CasingLot lot) {
        Product product = of(lot);
        return product == null ? null : product.caliber();
    }

    public UUID caliberOf(Recipe recipe) {
        Product product = of(recipe);
        return product == null ? null : product.caliber();
    }

    /** "Lapua Match 6.5 Creedmoor", "RWS HIT Short Rifle .308 Winchester"; empty for null. */
    public String describe(Product product) {
        return describe(product, true);
    }

    /** Without the caliber, for a list that shows it in a column of its own: "Lapua Match", "RWS HIT Short Rifle". */
    public String describeWithoutCaliber(Product product) {
        return describe(product, false);
    }

    public String describe(CasingLot lot) {
        return describe(of(lot));
    }

    private String describe(Product product, boolean withCaliber) {
        if (product == null) {
            return "";
        }
        Map<UUID, String> manufacturers = lookup.manufacturerNames();
        String caliber = withCaliber ? lookup.caliberNames().get(product.caliber()) : null;
        if (product.casing() != null) {
            return casings.findById(product.casing())
                    .map((Casing casing) -> casing.describe(manufacturers.get(casing.getManufacturer()), caliber))
                    .orElse("");
        }
        StringBuilder text = new StringBuilder(String.valueOf(manufacturers.get(product.manufacturer())));
        for (String part : new String[]{product.designation(), caliber}) {
            if (part != null) {
                text.append(' ').append(part);
            }
        }
        return text.toString();
    }
}
