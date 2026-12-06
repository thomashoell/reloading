package de.tho.reloading.web;

import de.tho.reloading.entity.AppUser;
import de.tho.reloading.utility.DateFormats;
import de.tho.reloading.utility.Measures;
import de.tho.reloading.entity.Bullet;
import de.tho.reloading.entity.CartridgeBatch;
import de.tho.reloading.entity.CasingLot;
import de.tho.reloading.entity.Load;
import de.tho.reloading.entity.Powder;
import de.tho.reloading.entity.Primer;
import de.tho.reloading.entity.ProcessedCase;
import de.tho.reloading.entity.SeatingStem;
import de.tho.reloading.repository.SeatingStemRepository;
import de.tho.reloading.repository.CommentThread;
import de.tho.reloading.repository.BulletLotRepository;
import de.tho.reloading.repository.BulletRepository;
import de.tho.reloading.repository.CartridgeBatchRepository;
import de.tho.reloading.repository.CasingLotRepository;
import de.tho.reloading.repository.LoadRepository;
import de.tho.reloading.repository.PowderLotRepository;
import de.tho.reloading.repository.PowderRepository;
import de.tho.reloading.repository.PrimerLotRepository;
import de.tho.reloading.repository.PrimerRepository;
import de.tho.reloading.repository.ProcessedCaseRepository;
import de.tho.reloading.repository.StatisticsRepository;
import de.tho.reloading.service.ProcessedCaseService;
import de.tho.reloading.user.CurrentUser;
import de.tho.reloading.utility.Calibration;
import de.tho.reloading.utility.CaseStep;
import de.tho.reloading.utility.LengthUnit;
import de.tho.reloading.utility.ShortCode;
import de.tho.reloading.utility.WeightUnit;
import de.tho.reloading.web.Slip.Line;
import de.tho.reloading.web.Slip.Section;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Slips to print, four of the same on an A4 page to cut apart. Each carries the short code that opens what it
 * belongs to, see {@link CodeController}.
 * <p>
 * The slip of a case batch travels with the cases: what is known is printed, the working steps still to do and
 * the measures still to take are boxes and lines to fill in by hand, to be typed in later.
 * The label of a cartridge batch goes on the box: everything that tells what is in the cartridges.
 * <p>
 * User data: a user only gets the slips of their own batches.
 */
@Controller
public class SlipController {

    // in the format of the user, see DateFormats
    private static final DateFormats.Formatter DATE = DateFormats.DATE;
    // a value that is not empty and shows nothing: a no-break space
    private static final String NOTHING_TO_WRITE = "\u00a0";

    private final ProcessedCaseRepository processedCaseRepository;
    private final ProcessedCaseService processedCaseService;
    private final StatisticsRepository statistics;
    private final CartridgeBatchRepository cartridgeBatchRepository;
    private final LoadRepository loadRepository;
    private final CasingLotRepository casingLotRepository;
    private final BulletLotRepository bulletLotRepository;
    private final PowderLotRepository powderLotRepository;
    private final PrimerLotRepository primerLotRepository;
    private final CasingProducts casingProducts;
    private final CommentThread commentThread;
    private final BulletRepository bulletRepository;
    private final PowderRepository powderRepository;
    private final PrimerRepository primerRepository;
    private final MasterDataLookup lookup;
    private final UserDataLookup userData;
    private final SeatingStemRepository seatingStemRepository;
    private final CurrentUser currentUser;
    private final Access access;

    private final CaseSources caseSources;

    public SlipController(ProcessedCaseRepository processedCaseRepository, ProcessedCaseService processedCaseService,
                          StatisticsRepository statistics, CartridgeBatchRepository cartridgeBatchRepository,
                          LoadRepository loadRepository,
                          CasingLotRepository casingLotRepository, BulletLotRepository bulletLotRepository,
                          PowderLotRepository powderLotRepository, PrimerLotRepository primerLotRepository,
                          CasingProducts casingProducts, CommentThread commentThread, BulletRepository bulletRepository,
                          PowderRepository powderRepository, PrimerRepository primerRepository,
                          MasterDataLookup lookup, UserDataLookup userData, CurrentUser currentUser, Access access,
                          SeatingStemRepository seatingStemRepository, CaseSources caseSources) {
        this.caseSources = caseSources;
        this.seatingStemRepository = seatingStemRepository;
        this.commentThread = commentThread;
        this.processedCaseRepository = processedCaseRepository;
        this.processedCaseService = processedCaseService;
        this.statistics = statistics;
        this.cartridgeBatchRepository = cartridgeBatchRepository;
        this.loadRepository = loadRepository;
        this.casingLotRepository = casingLotRepository;
        this.bulletLotRepository = bulletLotRepository;
        this.powderLotRepository = powderLotRepository;
        this.primerLotRepository = primerLotRepository;
        this.casingProducts = casingProducts;
        this.bulletRepository = bulletRepository;
        this.powderRepository = powderRepository;
        this.primerRepository = primerRepository;
        this.lookup = lookup;
        this.userData = userData;
        this.currentUser = currentUser;
        this.access = access;
    }

    @GetMapping("/processed-cases/{id}/slip")
    public String caseSlip(@PathVariable UUID id, Model model) {
        // everybody may read it; what it points to is looked up among the data of its owner
        ProcessedCase cases = processedCaseRepository.findById(id).orElseThrow(SlipController::notFound);
        AppUser user = access.scope(cases.getOwner());
        UUID owner = user.getId();
        CasingLot lot = casingLotRepository.findByIdAndOwner(cases.getCasingLot(), owner).orElseThrow(SlipController::notFound);
        Map<CaseStep, LocalDate> done = processedCaseService.steps(owner, id);

        List<Line> batch = List.of(
                Line.of("Hülse", casingProducts.describe(lot)),
                Line.of("Los", lot.describe()),
                // not counted: left blank to be written in
                Line.of("Stück", cases.getQuantity() == null ? "" : cases.getQuantity().toString()),
                Line.of("Verschossen", cases.getTimesFired() + "×"),
                Line.of("Waffe", rifle(user, cases.getFiredFrom())),
                Line.of("Begonnen am", DATE.format(cases.getProcessedOn())));

        List<Line> steps = new ArrayList<>();
        for (CaseStep step : CaseStep.values()) {
            LocalDate on = done.get(step);
            steps.add(Line.box(step.getLabel(), on != null, on == null ? null : DATE.format(on)));
        }

        List<Line> methods = new ArrayList<>();
        for (Calibration method : Calibration.values()) {
            // a box to tick, nothing to write next to it
            methods.add(Line.box(method.getLabel(), method == cases.getCalibrationMethod(), NOTHING_TO_WRITE));
        }
        List<Line> tools = List.of(
                Line.of("Matrize", blankToNull(userData.die(user, cases.getSizingDie()))),
                Line.of("Bushing", blankToNull(userData.diePart(user, cases.getBushing()))),
                Line.of("Dornmatrize", blankToNull(userData.die(user, cases.getExpanderDie()))),
                Line.of("Aufweitdorn", blankToNull(userData.diePart(user, cases.getMandrel()))));

        // the median of the measurements
        BigDecimal capacity = statistics.caseCapacity(owner, cases.getId());
        List<Line> measures = List.of(
                Line.of("Länge L3", millimeters(cases.getCaseLength())),
                Line.of("Volumen", capacity == null ? null : Measures.weight(capacity, WeightUnit.GRAIN) + " gr H₂O"),
                Line.of("Fertig am", cases.getCompletedOn() == null ? null : DATE.format(cases.getCompletedOn())),
                Line.of("Notiz", null));

        // several rifles, or several makes or lots of cases: on the bench is where it matters
        List<Section> sections = new ArrayList<>();
        List<String> warnings = caseSources.warnings(cases, user);
        if (!warnings.isEmpty()) {
            sections.add(new Section("Achtung", warnings.stream().map(warning -> Line.of("Hinweis", warning)).toList()));
        }
        sections.addAll(List.of(
                new Section("Hülsen", batch),
                new Section("Vorbereitung", steps),
                new Section("Kalibrierung", 3, methods),
                new Section("Matrize und Dorn", tools),
                new Section("Maße und Abschluss", 2, measures)));
        model.addAttribute("slip", new Slip("Hülsencharge", ShortCode.Kind.CASES.format(cases.getCode()),
                "/processed-cases/" + id + "/edit", sections));
        return "slips/slip";
    }

    @GetMapping("/cartridge-batches/{id}/label")
    public String cartridgeLabel(@PathVariable UUID id, Model model) {
        CartridgeBatch batch = cartridgeBatchRepository.findById(id).orElseThrow(SlipController::notFound);
        AppUser user = access.scope(batch.getOwner());
        UUID owner = user.getId();
        WeightUnit unit = user.getWeightUnit();
        Load load = loadRepository.findByIdAndOwner(batch.getLoad(), owner).orElseThrow(SlipController::notFound);
        ProcessedCase cases = processedCaseRepository.findByIdAndOwner(batch.getProcessedCase(), owner)
                .orElseThrow(SlipController::notFound);
        CasingLot casingLot = casingLotRepository.findByIdAndOwner(cases.getCasingLot(), owner)
                .orElseThrow(SlipController::notFound);
        Map<UUID, String> manufacturers = lookup.manufacturerNames();
        // what the cartridges were loaded into
        CasingProducts.Product casing = casingProducts.of(casingLot);
        Bullet bullet = bulletRepository.findById(load.getBullet()).orElseThrow(SlipController::notFound);
        Powder powder = powderRepository.findById(load.getPowder()).orElseThrow(SlipController::notFound);
        Primer primer = primerRepository.findById(load.getPrimer()).orElseThrow(SlipController::notFound);

        List<Line> cartridge = List.of(
                Line.of("Kaliber", casing == null ? null : lookup.caliberNames().get(casing.caliber())),
                Line.of("Geschoss", manufacturers.get(bullet.getManufacturer()) + " " + bullet.getName() + ", "
                        + unit.format(bullet.getWeight()) + " " + unit.getSymbol()),
                Line.of("Pulver", manufacturers.get(powder.getManufacturer()) + " " + powder.getName()),
                Line.of("Ladung", unit.format(load.getPowderCharge()) + " " + unit.getSymbol()),
                Line.of("Zündhütchen", manufacturers.get(primer.getManufacturer()) + " " + primer.getName()),
                Line.of("Hülse", casingProducts.describeWithoutCaliber(casing) + ", " + cases.getTimesFired()
                        + "× verschossen"),
                Line.of("Länge L6", Measures.length(load.getOverallLength())),
                Line.of("Boden bis Ogive", load.getBaseToOgive() == null
                        ? "–" : Measures.length(load.getBaseToOgive())));

        List<Line> loaded = new ArrayList<>(List.of(
                Line.of("Stück", batch.getQuantity().toString()),
                Line.of("Geladen am", DATE.format(batch.getLoadedOn())),
                Line.of("Waffe", batch.getRifle() == null ? "–" : rifle(user, batch.getRifle()))));
        // the dies only where they were noted, the label is small
        if (batch.getSeatingDie() != null) {
            loaded.add(Line.of("Setzmatrize", userData.die(user, batch.getSeatingDie())));
        }
        if (batch.getSeatingStem() != null) {
            loaded.add(Line.of("Setzstempel", seatingStemRepository.findByIdAndOwner(batch.getSeatingStem(), owner)
                    .map(SeatingStem::getCode).orElse(null)));
        }
        if (batch.getCrimpDie() != null) {
            loaded.add(Line.of("Crimpmatrize", userData.die(user, batch.getCrimpDie())));
        }

        List<Line> lots = List.of(
                Line.of("Geschoss", bulletLotRepository.findByIdAndOwner(batch.getBulletLot(), owner)
                        .orElseThrow(SlipController::notFound).describe()),
                Line.of("Pulver", powderLotRepository.findByIdAndOwner(batch.getPowderLot(), owner)
                        .orElseThrow(SlipController::notFound).getLotNumber()),
                Line.of("Zündhütchen", primerLotRepository.findByIdAndOwner(batch.getPrimerLot(), owner)
                        .orElseThrow(SlipController::notFound).getLotNumber()),
                Line.of("Hülse", casingLot.describe() + ", Charge "
                        + ShortCode.Kind.CASES.format(cases.getCode())));

        List<Line> notes = List.of(
                // what was said when it was loaded: the first comment
                Line.of("Notiz", commentThread.of(CommentThread.Target.CARTRIDGE_BATCH, batch.getId()).stream()
                        .findFirst().map(CommentThread.Entry::text).orElse(null)),
                Line.of("Verschossen am", null));

        model.addAttribute("slip", new Slip("Patronencharge", ShortCode.Kind.CARTRIDGES.format(batch.getCode()),
                "/cartridge-batches/" + id + "/edit", List.of(
                new Section("Patrone", cartridge),
                new Section("Charge", loaded),
                new Section("Lose", lots),
                new Section("Vermerke", notes))));
        return "slips/slip";
    }


    /** The name of the rifle; null, i.e. room to write, for no rifle. */
    private String rifle(AppUser user, UUID rifle) {
        return rifle == null ? null : userData.rifles(user).get(rifle);
    }

    /** E.g. "48.51 mm"; null, i.e. room to write, for no value. */
    private static String millimeters(BigDecimal si) {
        return si == null ? null : Measures.length(si, LengthUnit.MILLIMETER) + " mm";
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND);
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text;
    }
}
