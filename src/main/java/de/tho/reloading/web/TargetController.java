package de.tho.reloading.web;

import de.tho.reloading.entity.AppUser;
import de.tho.reloading.entity.CartridgeBatch;
import de.tho.reloading.entity.Ladder;
import de.tho.reloading.entity.Load;
import de.tho.reloading.entity.Rifle;
import de.tho.reloading.repository.CartridgeBatchRepository;
import de.tho.reloading.repository.LadderRepository;
import de.tho.reloading.repository.RifleRepository;
import de.tho.reloading.service.LadderService;
import de.tho.reloading.user.CurrentUser;
import de.tho.reloading.utility.LadderVariable;
import de.tho.reloading.utility.Measures;
import de.tho.reloading.utility.ShortCode;
import de.tho.reloading.utility.WeightUnit;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Sighting-in targets (Anschussscheiben) to print, see {@link TargetSheet}: a form that says what the target is
 * for, and the sheet. Rifle, caliber and the code of the cartridges can be taken from a cartridge batch, a rifle or a ladder of the
 * user; coming from one of their pages they are filled in already. Nothing is stored.
 */
@Controller
@RequestMapping("/targets")
public class TargetController {

    private static final String PATH = "/targets";
    // as many of the latest cartridge batches as a select box can show
    private static final int BATCHES_OFFERED = 30;
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("loadedOn"), Sort.Order.desc("id"));
    // a line of the box on the sheet takes no more
    private static final int MAX_TEXT = 120;

    private final CurrentUser currentUser;
    private final CartridgeBatchRepository batches;
    private final RifleRepository rifles;
    private final LadderRepository ladders;
    private final LadderService ladderService;
    private final CaseSources caseSources;
    private final MasterDataLookup lookup;
    private final UserDataLookup userData;

    public TargetController(CurrentUser currentUser, CartridgeBatchRepository batches,
                            RifleRepository rifles, LadderRepository ladders, LadderService ladderService,
                            CaseSources caseSources, MasterDataLookup lookup, UserDataLookup userData) {
        this.currentUser = currentUser;
        this.batches = batches;
        this.rifles = rifles;
        this.ladders = ladders;
        this.ladderService = ladderService;
        this.caseSources = caseSources;
        this.lookup = lookup;
        this.userData = userData;
    }

    /**
     * The form. An id of somebody else is ignored.
     *
     * @param batch  optional: a cartridge batch to take rifle, caliber and its code from
     * @param rifle  optional: a rifle to take its name and caliber from
     * @param ladder optional: a ladder; the sheet then has a target for each of its steps
     */
    @GetMapping
    public String form(@RequestParam(required = false) UUID batch, @RequestParam(required = false) UUID rifle,
                       @RequestParam(required = false) UUID ladder, Model model) {
        AppUser user = currentUser.get();
        UUID owner = user.getId();
        TargetForm form = new TargetForm();
        if (ladder != null) {
            ladders.findByIdAndOwner(ladder, owner).ifPresent(found -> fill(form, found, user));
        } else if (batch != null) {
            batches.findByIdAndOwner(batch, owner).ifPresent(found -> fill(form, found, user));
        } else if (rifle != null) {
            rifles.findByIdAndOwner(rifle, owner).ifPresent(found -> fill(form, found));
        }
        model.addAttribute("form", form);
        model.addAttribute("rasters", TargetSheet.Raster.values());
        model.addAttribute("distances", TargetSheet.distances());
        // what the texts can be taken from
        List<CartridgeBatch> latest = batches.findByOwner(owner, PageRequest.of(0, BATCHES_OFFERED, NEWEST_FIRST));
        Map<UUID, String> batchNames = new LinkedHashMap<>();
        latest.stream().filter(found -> found.getLadder() == null)
                .forEach(found -> batchNames.put(found.getId(), caseSources.name(found, user)));
        model.addAttribute("batches", batchNames);
        model.addAttribute("rifles", userData.rifles(user));
        List<Ladder> own = ladders.findByOwner(owner).stream()
                .sorted(Comparator.comparing(Ladder::getId).reversed()).toList();
        Map<UUID, String> ladderNames = new LinkedHashMap<>();
        Map<UUID, String> named = userData.ladders(user, own);
        own.forEach(found -> ladderNames.put(found.getId(), named.get(found.getId())));
        model.addAttribute("ladders", ladderNames);
        model.addAttribute("ladderName", form.getLadder() == null ? null : ladderNames.get(form.getLadder()));
        model.addAttribute("chosenBatch", batch);
        model.addAttribute("chosenRifle", rifle);
        return "targets/form";
    }

    /** The sheet to print: one page, or for a ladder as many as its steps need. */
    @GetMapping("/sheet")
    public String sheet(@ModelAttribute("form") TargetForm form, Model model) {
        AppUser user = currentUser.get();
        TargetSheet.Raster raster = form.getRaster() == null ? TargetSheet.Raster.MIL : form.getRaster();
        int distance = TargetSheet.distance(form.getDistance());
        Ladder ladder = form.getLadder() == null ? null
                : ladders.findByIdAndOwner(form.getLadder(), user.getId()).orElse(null);
        List<String> steps = ladder == null ? List.of() : steps(ladder, user);

        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("Datum", "");
        fields.put("Waffe", text(form.getRifle()));
        fields.put("Kaliber", text(form.getCaliber()));
        fields.put("Patronencharge", text(form.getCartridges()));
        fields.put("Entfernung", distance + " m");
        fields.put("Schütze", text(form.getShooter()));
        model.addAttribute("fields", fields);
        model.addAttribute("pages", steps.isEmpty() ? List.of(TargetSheet.single(raster, distance))
                : TargetSheet.ladder(raster, distance, steps));
        model.addAttribute("title", steps.isEmpty() ? "Anschussscheibe" : "Anschussscheibe Ladeleiter");
        model.addAttribute("legend", TargetSheet.legend(raster, distance));
        model.addAttribute("subLegend", TargetSheet.subLegend(raster, distance));
        model.addAttribute("sheetWidth", TargetSheet.WIDTH);
        model.addAttribute("sheetHeight", TargetSheet.HEIGHT);
        model.addAttribute("back", PATH);
        return "targets/sheet";
    }

    private void fill(TargetForm form, Rifle rifle) {
        form.setRifle(rifle.getName());
        form.setCaliber(lookup.caliberNames().get(rifle.getCaliber()));
    }

    private void fill(TargetForm form, CartridgeBatch batch, AppUser user) {
        if (batch.getRifle() != null) {
            rifles.findByIdAndOwner(batch.getRifle(), user.getId()).ifPresent(rifle -> fill(form, rifle));
        }
        // the caliber of the cartridges, whatever the rifle says
        UUID caliber = caseSources.caliberOf(batch);
        if (caliber != null) {
            form.setCaliber(lookup.caliberNames().get(caliber));
        }
        // only its code: that is what is printed on its label, and what finds it again
        form.setCartridges(ShortCode.Kind.CARTRIDGES.format(batch.getCode()));
    }

    private void fill(TargetForm form, Ladder ladder, AppUser user) {
        form.setLadder(ladder.getId());
        List<LadderService.Stored> steps = ladderService.steps(user.getId(), ladder.getId());
        UUID rifle = ladder.getRifle() != null ? ladder.getRifle()
                : steps.stream().map(step -> step.batch().getRifle()).filter(java.util.Objects::nonNull).findFirst()
                .orElse(null);
        if (rifle != null) {
            rifles.findByIdAndOwner(rifle, user.getId()).ifPresent(found -> fill(form, found));
        }
        if (!steps.isEmpty()) {
            UUID caliber = caseSources.caliberOf(steps.getFirst().batch());
            if (caliber != null) {
                form.setCaliber(lookup.caliberNames().get(caliber));
            }
        }
    }

    /** What is written above the target of each step: "Stufe 3 · 42.5 gr". */
    private List<String> steps(Ladder ladder, AppUser user) {
        WeightUnit unit = user.getWeightUnit();
        return ladderService.steps(user.getId(), ladder.getId()).stream().map(step -> {
            Load load = step.load();
            String value = ladder.getVariable() == LadderVariable.POWDER_CHARGE
                    ? unit.format(load.getPowderCharge()) + " " + unit.getSymbol()
                    : load.getBaseToOgive() == null ? "" : "CBTO " + Measures.length(load.getBaseToOgive());
            return "Stufe " + step.number() + (value.isEmpty() ? "" : " · " + value);
        }).toList();
    }

    private static String text(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        String stripped = value.strip();
        return stripped.length() > MAX_TEXT ? stripped.substring(0, MAX_TEXT) : stripped;
    }
}
