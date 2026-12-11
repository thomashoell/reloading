package de.tho.reloading.web;

import de.tho.reloading.repository.CaliberCatalog;
import de.tho.reloading.utility.CaliberCategory;
import de.tho.reloading.utility.LengthUnit;
import de.tho.reloading.utility.Pressure;
import de.tho.reloading.utility.WeightUnit;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Master data is immutable (it comes with changesets), so there is only a list and a page per caliber.
 * The list is filtered and paged by the database and only gets the columns it shows; the rest of a caliber is
 * read for its own page.
 */
@Controller
@RequestMapping("/calibers")
public class CaliberController {

    private static final String PATH = "/calibers";

    private final CaliberCatalog catalog;

    public CaliberController(CaliberCatalog catalog) {
        this.catalog = catalog;
    }

    @GetMapping
    public String list(@RequestParam(required = false) String q,
                       @RequestParam(required = false) String category,
                       @RequestParam(required = false) Integer page,
                       @RequestParam(required = false) Integer size,
                       ListQuery query,
                       Model model) {
        String search = q == null ? "" : q.strip();
        CaliberCategory selected = category(category);

        // all that the catalog finds (it knows more names of a caliber than the list shows), for the sort
        List<CaliberRow> rows = catalog.page(search, selected, Integer.MAX_VALUE, 0).stream()
                .map(caliber -> new CaliberRow(caliber.id(), caliber.name(),
                        caliber.category() == null ? "" : caliber.category().getLabel(),
                        LengthUnit.formatDiameter(caliber.bulletDiameter()),
                        LengthUnit.formatMillimetersAndInches(caliber.caseLength(), 3),
                        Pressure.formatBar(caliber.maxPressure())))
                .toList();

        Map<String, Object> filters = new LinkedHashMap<>();
        filters.put("q", search);
        filters.put("category", selected == null ? null : selected.name());
        model.addAttribute("q", search);
        model.addAttribute("categories", CaliberCategory.values());
        model.addAttribute("selectedCategory", selected);
        // the search is the one of the catalog, so only the sort is left to Listing
        ListQuery sortOnly = new ListQuery(null, query.sort(), query.dir());
        model.addAttribute("page", Listing.items(rows, sortOnly, page, size, PATH, filters,
                CaliberRow::name, CaliberRow::category, CaliberRow::bulletDiameter, CaliberRow::caseLength,
                CaliberRow::maxPressure));
        return "masterdata/caliber-list";
    }

    @GetMapping("/{id}")
    public String detail(@PathVariable UUID id, Model model) {
        CaliberCatalog.Details caliber = catalog.find(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));

        List<CaliberDetail.Fact> facts = new ArrayList<>();
        add(facts, "Art", caliber.category() == null ? "" : caliber.category().getLabel(), null);
        add(facts, "Geschossdurchmesser", LengthUnit.formatDiameter(caliber.bulletDiameter()), null);
        add(facts, "Hülsenlänge", length(caliber.caseLength()), null);
        add(facts, "Rand", caliber.rimType() == null ? "" : caliber.rimType().getLabel(), null);
        add(facts, "Randdurchmesser", length(caliber.rimDiameter()), null);
        add(facts, "Bodendurchmesser", length(caliber.baseDiameter()), null);
        add(facts, "Schulterdurchmesser", length(caliber.shoulderDiameter()), null);
        add(facts, "Halsdurchmesser", length(caliber.neckDiameter()), null);
        // without a pressure of either body, the plain one is all there is
        if (caliber.maxPressureCip() == null && caliber.maxPressureSaami() == null) {
            add(facts, "Maximaler Gasdruck", Pressure.formatBarAndPsi(caliber.maxPressure()), null);
        }
        add(facts, "Maximaler Gasdruck C.I.P.", Pressure.formatBarAndPsi(caliber.maxPressureCip()), null);
        add(facts, "Maximaler Gasdruck SAAMI", Pressure.formatBarAndPsi(caliber.maxPressureSaami()), null);
        add(facts, "Hülsenvolumen", capacity(caliber.waterCapacity()),
                caliber.waterCapacityEstimated() ? "geschätzt, ohne Quelle" : null);
        add(facts, "Zündhütchen", caliber.primerType(), null);
        add(facts, "Eingeführt", caliber.introduced() == null ? "" : caliber.introduced().toString(), null);

        model.addAttribute("caliber", new CaliberDetail(caliber.name(), caliber.aliases(), facts));
        return "masterdata/caliber-detail";
    }

    /** An unknown category is no filter, like an unknown value of any other filter. */
    private static CaliberCategory category(String name) {
        for (CaliberCategory category : CaliberCategory.values()) {
            if (category.name().equals(name)) {
                return category;
            }
        }
        return null;
    }

    private static void add(List<CaliberDetail.Fact> facts, String label, String value, String note) {
        if (value != null && !value.isBlank()) {
            facts.add(new CaliberDetail.Fact(label, value, note));
        }
    }

    private static String length(BigDecimal si) {
        return LengthUnit.formatMillimetersAndInches(si, 3);
    }

    /** E.g. "45.79 gr H₂O (2.967 cm³)"; a kilogram of water is 1000 cm³. */
    private static String capacity(BigDecimal kilograms) {
        if (kilograms == null) {
            return "";
        }
        return WeightUnit.GRAIN.format(kilograms) + " gr H₂O ("
                + kilograms.movePointRight(3).stripTrailingZeros().toPlainString() + " cm³)";
    }
}
