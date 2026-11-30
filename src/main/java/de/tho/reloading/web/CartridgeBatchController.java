package de.tho.reloading.web;

import de.tho.reloading.entity.AppUser;
import de.tho.reloading.entity.BulletLot;
import de.tho.reloading.entity.CartridgeBatch;
import de.tho.reloading.entity.CasingLot;
import de.tho.reloading.entity.Load;
import de.tho.reloading.entity.PowderLot;
import de.tho.reloading.entity.PrimerLot;
import de.tho.reloading.entity.ProcessedCase;
import de.tho.reloading.repository.CommentThread;
import de.tho.reloading.repository.BulletLotRepository;
import de.tho.reloading.repository.CartridgeBatchRepository;
import de.tho.reloading.repository.CasingLotRepository;
import de.tho.reloading.repository.LoadRepository;
import de.tho.reloading.repository.PowderLotRepository;
import de.tho.reloading.repository.PrimerLotRepository;
import de.tho.reloading.repository.ProcessedCaseRepository;
import de.tho.reloading.repository.RifleRepository;
import de.tho.reloading.user.CurrentUser;
import de.tho.reloading.utility.Calibration;
import de.tho.reloading.repository.VelocitySeriesRepository;
import de.tho.reloading.utility.ShortCode;
import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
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

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * User data: cartridges loaded in one go with one load (recipe). The batch says which case batch and which lots
 * of bullet, powder and primer went into them. A user only sees and changes their own batches, and everything a
 * batch points to must belong to the same user; the ids from the form are looked up with the owner, and the
 * database enforces it again with its foreign keys.
 * <p>
 * The load comes first and is fixed once the batch exists: it decides which case batches and lots fit, namely
 * those of the casing, bullet, powder and primer of the recipe. Only completed case batches can be loaded.
 * <p>
 * Cases that are not sized over their full length fit the chamber they were fired in. If the case batch is
 * sized like that, the rifle of the cartridge batch is the rifle the cases were fired from and can't be another.
 * <p>
 * Batches keep growing, so the list is paged in the database.
 */
@Slf4j
@Controller
@RequestMapping("/cartridge-batches")
public class CartridgeBatchController {

    private static final String PATH = "/cartridge-batches";
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    // newest first; the id is a UUIDv7 and so keeps the order of creation within a day
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("loadedOn"), Sort.Order.desc("id"));

    private final CartridgeBatchRepository repository;
    private final LoadRepository loadRepository;
    private final ProcessedCaseRepository processedCaseRepository;
    private final CasingLotRepository casingLotRepository;
    private final BulletLotRepository bulletLotRepository;
    private final PowderLotRepository powderLotRepository;
    private final PrimerLotRepository primerLotRepository;
    private final RifleRepository rifleRepository;
    private final VelocitySeriesRepository velocitySeriesRepository;
    private final UserDataLookup userData;
    private final CurrentUser currentUser;
    private final Access access;
    private final Comments comments;

    public CartridgeBatchController(CartridgeBatchRepository repository, LoadRepository loadRepository,
                                    ProcessedCaseRepository processedCaseRepository,
                                    CasingLotRepository casingLotRepository, BulletLotRepository bulletLotRepository,
                                    PowderLotRepository powderLotRepository, PrimerLotRepository primerLotRepository,
                                    RifleRepository rifleRepository,
                                    VelocitySeriesRepository velocitySeriesRepository, UserDataLookup userData,
                                    CurrentUser currentUser, Access access,
                                    Comments comments) {
        this.repository = repository;
        this.loadRepository = loadRepository;
        this.processedCaseRepository = processedCaseRepository;
        this.casingLotRepository = casingLotRepository;
        this.bulletLotRepository = bulletLotRepository;
        this.powderLotRepository = powderLotRepository;
        this.primerLotRepository = primerLotRepository;
        this.rifleRepository = rifleRepository;
        this.velocitySeriesRepository = velocitySeriesRepository;
        this.userData = userData;
        this.currentUser = currentUser;
        this.access = access;
        this.comments = comments;
    }

    @GetMapping
    public String list(@RequestParam(required = false) String scope,
                       @RequestParam(required = false) Integer page,
                       @RequestParam(required = false) Integer size,
                       Model model) {
        UUID owner = currentUser.id();
        boolean all = Access.ALL.equals(scope);
        int pageSize = PageView.sizeOf(size);
        long total = all ? repository.count() : repository.countByOwner(owner);
        int number = PageView.numberOf(page, pageSize, total);
        PageRequest request = PageRequest.of(number - 1, pageSize, NEWEST_FIRST);
        List<CartridgeBatch> batches = all ? repository.findAllBy(request) : repository.findByOwner(owner, request);

        List<CartridgeBatchRow> rows = access.rows(batches, CartridgeBatch::getOwner, CartridgeBatch::getId,
                CartridgeBatchRow::id, this::rows);
        access.describe(model, all, batches, CartridgeBatch::getId, CartridgeBatch::getOwner);
        model.addAttribute("page", PageView.ofPage(rows, number, pageSize, total, PATH, Access.filters(all)));
        return "cartridge-batches/list";
    }

    /** The rows of batches of one owner; what they point to is looked up among the data of that owner. */
    private List<CartridgeBatchRow> rows(List<CartridgeBatch> batches, AppUser user) {
        UUID owner = user.getId();
        List<UUID> loadIds = batches.stream().map(CartridgeBatch::getLoad).distinct().toList();
        Map<UUID, String> loads = loadIds.isEmpty()
                ? Map.of()
                : userData.loads(user, loadRepository.findByOwnerAndIdIn(owner, loadIds));
        Map<UUID, String> bulletLots = bulletLotRepository.findByOwner(owner).stream()
                .collect(Collectors.toMap(BulletLot::getId, BulletLot::describe));
        Map<UUID, String> powderLots = powderLotRepository.findByOwner(owner).stream()
                .collect(Collectors.toMap(PowderLot::getId, PowderLot::getLotNumber));
        Map<UUID, String> primerLots = primerLotRepository.findByOwner(owner).stream()
                .collect(Collectors.toMap(PrimerLot::getId, PrimerLot::getLotNumber));
        Map<UUID, String> rifles = userData.rifles(user);

        return batches.stream()
                .map(batch -> new CartridgeBatchRow(
                        batch.getId(),
                        ShortCode.Kind.CARTRIDGES.format(batch.getCode()),
                        DATE.format(batch.getLoadedOn()),
                        loads.get(batch.getLoad()),
                        batch.getQuantity(),
                        "Geschoss " + bulletLots.get(batch.getBulletLot()) + ", Pulver "
                                + powderLots.get(batch.getPowderLot()) + ", Zündhütchen "
                                + primerLots.get(batch.getPrimerLot()),
                        batch.getRifle() == null ? "" : rifles.get(batch.getRifle())))
                .toList();
    }

    /** @param load the load to make cartridges of; without it, or with one of another user, the user picks one */
    @GetMapping("/new")
    public String create(@RequestParam(required = false) UUID load, Model model) {
        AppUser user = currentUser.get();
        Optional<Load> recipe = load == null ? Optional.empty() : loadRepository.findByIdAndOwner(load, user.getId());
        if (recipe.isEmpty()) {
            model.addAttribute("loads", userData.loads(user));
            return "cartridge-batches/choose";
        }
        CartridgeBatchForm form = new CartridgeBatchForm();
        form.setLoad(recipe.get().getId());
        form.setLoadedOn(LocalDate.now());
        form.setRifle(recipe.get().getRifle());
        return form(form, null, recipe.get(), user, model);
    }

    @GetMapping("/{id}/edit")
    public String edit(@PathVariable UUID id, Model model) {
        AppUser user = access.viewing(ownerOf(id), model);
        CartridgeBatch batch = find(id, user);
        CartridgeBatchForm form = new CartridgeBatchForm();
        form.setLoad(batch.getLoad());
        form.setProcessedCase(batch.getProcessedCase());
        form.setBulletLot(batch.getBulletLot());
        form.setPowderLot(batch.getPowderLot());
        form.setPrimerLot(batch.getPrimerLot());
        form.setQuantity(batch.getQuantity());
        form.setLoadedOn(batch.getLoadedOn());
        form.setRifle(batch.getRifle());
        return form(form, id, load(batch.getLoad(), user), user, model);
    }

    @PostMapping
    public String saveNew(@Valid @ModelAttribute("form") CartridgeBatchForm form, BindingResult result, Model model,
                          RedirectAttributes redirect) {
        AppUser user = currentUser.get();
        // without a load of the user there is nothing to show a form for; a load of somebody else is
        // "not found", like everything else that belongs to another user
        Load recipe = form.getLoad() == null ? null : loadRepository.findByIdAndOwner(form.getLoad(), user.getId()).orElse(null);
        if (recipe == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        return save(new CartridgeBatch(), null, recipe, user, form, result, model, redirect);
    }

    @PostMapping("/{id}")
    public String saveExisting(@PathVariable UUID id, @Valid @ModelAttribute("form") CartridgeBatchForm form,
                               BindingResult result, Model model, RedirectAttributes redirect) {
        AppUser user = access.changing(ownerOf(id), model);
        CartridgeBatch batch = find(id, user);
        // the load of a batch is fixed, whatever the request says
        form.setLoad(batch.getLoad());
        return save(batch, id, load(batch.getLoad(), user), user, form, result, model, redirect);
    }

    @PostMapping("/{id}/delete")
    public String delete(@PathVariable UUID id, RedirectAttributes redirect) {
        AppUser user = access.changing(ownerOf(id));
        CartridgeBatch batch = find(id, user);
        // the series belong to the batch; the foreign key refuses it as well
        if (velocitySeriesRepository.countByOwnerAndCartridgeBatch(user.getId(), batch.getId()) > 0) {
            redirect.addFlashAttribute("error", "Die Patronencharge hat Messreihen und kann nicht gelöscht werden. "
                    + "Lösche zuerst die Messreihen.");
            return "redirect:" + PATH + "/" + id + "/edit";
        }
        if (processedCaseRepository.countByOwnerAndSourceBatch(user.getId(), batch.getId()) > 0) {
            redirect.addFlashAttribute("error", "Die Hülsen der Patronencharge sind schon gesammelt, sie kann nicht "
                    + "gelöscht werden.");
            return "redirect:" + PATH + "/" + id + "/edit";
        }
        repository.delete(batch);
        redirect.addFlashAttribute("success", "Die Patronencharge wurde gelöscht.");
        return "redirect:" + PATH;
    }

    private String save(CartridgeBatch batch, UUID id, Load recipe, AppUser user, CartridgeBatchForm form,
                        BindingResult result, Model model, RedirectAttributes redirect) {
        if (id != null && used(batch)) {
            result.reject("used", "Zu dieser Patronencharge gibt es Messreihen oder gesammelte Hülsen. Damit sich das "
                    + "zurückverfolgen lässt, bleibt sie, wie sie ist.");
        }
        validate(form, batch, recipe, user, result);
        if (!result.hasErrors()) {
            // the owner comes from the login, never from the request
            batch.setOwner(user.getId());
            batch.setLoad(recipe.getId());
            batch.setProcessedCase(form.getProcessedCase());
            batch.setBulletLot(form.getBulletLot());
            batch.setPowderLot(form.getPowderLot());
            batch.setPrimerLot(form.getPrimerLot());
            batch.setQuantity(form.getQuantity());
            batch.setLoadedOn(form.getLoadedOn());
            batch.setRifle(form.getRifle());
            try {
                repository.save(batch);
                redirect.addFlashAttribute("success", "Die Patronencharge wurde gespeichert.");
                return "redirect:" + PATH;
            } catch (DataIntegrityViolationException e) {
                // the checks above mirror the constraints of the table; this is the safety net
                log.warn("Cartridge batch of user {} was rejected by the database: {}", user.getId(), e.getMessage());
                result.reject("invalid", "Die Patronencharge konnte nicht gespeichert werden. Bitte die Angaben prüfen.");
            }
        }
        return form(form, id, recipe, user, model);
    }

    /**
     * Everything the batch points to must belong to the user and fit the recipe; the case batch must be completed.
     * Sets the rifle of the form if the cases fix it.
     *
     * @param batch the batch as it is stored; a new one for a new batch
     */
    private void validate(CartridgeBatchForm form, CartridgeBatch batch, Load recipe, AppUser user,
                          BindingResult result) {
        UUID owner = user.getId();
        ProcessedCase cases = null;
        if (form.getProcessedCase() != null) {
            cases = processedCaseRepository.findByIdAndOwner(form.getProcessedCase(), owner).orElse(null);
            if (cases == null) {
                result.rejectValue("processedCase", "unknown", "Bitte eine Hülsencharge aus der Liste wählen.");
            } else if (!recipe.getCasing().equals(casingOf(cases, owner))) {
                result.rejectValue("processedCase", "wrongProduct", "Diese Hülsencharge hat nicht die Hülse der Ladung.");
            } else if (cases.getCompletedOn() == null && !cases.getId().equals(batch.getProcessedCase())) {
                result.rejectValue("processedCase", "inProgress",
                        "Diese Hülsencharge ist noch in Bearbeitung. Geladen werden nur fertige Chargen.");
            }
        }
        if (form.getBulletLot() != null) {
            Optional<BulletLot> lot = bulletLotRepository.findByIdAndOwner(form.getBulletLot(), owner);
            if (lot.isEmpty()) {
                result.rejectValue("bulletLot", "unknown", "Bitte ein Geschoss-Los aus der Liste wählen.");
            } else if (!recipe.getBullet().equals(lot.get().getBullet())) {
                result.rejectValue("bulletLot", "wrongProduct", "Dieses Los hat nicht das Geschoss der Ladung.");
            }
        }
        if (form.getPowderLot() != null) {
            Optional<PowderLot> lot = powderLotRepository.findByIdAndOwner(form.getPowderLot(), owner);
            if (lot.isEmpty()) {
                result.rejectValue("powderLot", "unknown", "Bitte ein Pulver-Los aus der Liste wählen.");
            } else if (!recipe.getPowder().equals(lot.get().getPowder())) {
                result.rejectValue("powderLot", "wrongProduct", "Dieses Los hat nicht das Pulver der Ladung.");
            }
        }
        if (form.getPrimerLot() != null) {
            Optional<PrimerLot> lot = primerLotRepository.findByIdAndOwner(form.getPrimerLot(), owner);
            if (lot.isEmpty()) {
                result.rejectValue("primerLot", "unknown", "Bitte ein Zündhütchen-Los aus der Liste wählen.");
            } else if (!recipe.getPrimer().equals(lot.get().getPrimer())) {
                result.rejectValue("primerLot", "wrongProduct", "Dieses Los hat nicht das Zündhütchen der Ladung.");
            }
        }
        if (form.getRifle() != null && rifleRepository.findByIdAndOwner(form.getRifle(), owner).isEmpty()) {
            result.rejectValue("rifle", "unknown", "Bitte eine Waffe aus der Liste wählen.");
        }
        UUID fixed = cases == null ? null : fixedRifle(cases);
        if (fixed != null) {
            if (form.getRifle() == null) {
                form.setRifle(fixed);
            } else if (!fixed.equals(form.getRifle())) {
                result.rejectValue("rifle", "fixed", "Diese Hülsen sind teilkalibriert und gehören zu "
                        + userData.rifles(user).get(fixed) + ". Die Waffe lässt sich nicht ändern.");
            }
        }
    }

    /**
     * The rifle cases belong to because they are not sized over their full length; null if they are sized fully,
     * not at all, or were never assigned a rifle.
     */
    private static UUID fixedRifle(ProcessedCase cases) {
        Calibration method = cases.getCalibrationMethod();
        return method == null || method == Calibration.FULL ? null : cases.getFiredFrom();
    }

    private UUID casingOf(ProcessedCase cases, UUID owner) {
        return casingLotRepository.findByIdAndOwner(cases.getCasingLot(), owner).map(CasingLot::getCasing).orElse(null);
    }

    /** @param id null for a new batch */
    /** Whether velocities were measured with the cartridges of the batch or its fired cases were collected. */
    private boolean used(CartridgeBatch batch) {
        return velocitySeriesRepository.countByOwnerAndCartridgeBatch(batch.getOwner(), batch.getId()) > 0
                || processedCaseRepository.countByOwnerAndSourceBatch(batch.getOwner(), batch.getId()) > 0;
    }

    private String form(CartridgeBatchForm form, UUID id, Load recipe, AppUser user, Model model) {
        UUID owner = user.getId();
        Map<UUID, String> rifles = userData.rifles(user);
        Map<UUID, CasingLot> casingLots = casingLotRepository.findByOwner(owner).stream()
                .collect(Collectors.toMap(CasingLot::getId, Function.identity()));
        // completed batches of the casing of the recipe, newest first; the batch in use stays whatever it is
        Map<UUID, String> caseBatches = new LinkedHashMap<>();
        processedCaseRepository.findByOwner(owner).stream()
                .filter(cases -> recipe.getCasing().equals(casingLots.get(cases.getCasingLot()).getCasing()))
                .filter(cases -> cases.getCompletedOn() != null || cases.getId().equals(form.getProcessedCase()))
                .sorted(Comparator.comparing(ProcessedCase::getProcessedOn).thenComparing(ProcessedCase::getId).reversed())
                .forEach(cases -> {
                    UUID fixed = fixedRifle(cases);
                    caseBatches.put(cases.getId(), "Los " + casingLots.get(cases.getCasingLot()).describe()
                            + ", " + DATE.format(cases.getProcessedOn()) + ", " + cases.getQuantity() + " Stück, "
                            + cases.getTimesFired() + "× verschossen"
                            + (fixed == null ? "" : ", teilkalibriert für " + rifles.get(fixed)));
                });

        model.addAttribute("form", form);
        model.addAttribute("locked", id != null && used(find(id, user)));
        model.addAttribute("loadName", userData.loads(user, List.of(recipe)).get(recipe.getId()));
        model.addAttribute("caseBatches", caseBatches);
        model.addAttribute("bulletLots", lots(bulletLotRepository.findByOwnerAndBullet(owner, recipe.getBullet()),
                BulletLot::getId, BulletLot::describe));
        model.addAttribute("powderLots", lots(powderLotRepository.findByOwnerAndPowder(owner, recipe.getPowder()),
                PowderLot::getId, PowderLot::getLotNumber));
        model.addAttribute("primerLots", lots(primerLotRepository.findByOwnerAndPrimer(owner, recipe.getPrimer()),
                PrimerLot::getId, PrimerLot::getLotNumber));
        model.addAttribute("rifles", rifles);
        model.addAttribute("action", id == null ? PATH : PATH + "/" + id);
        model.addAttribute("deleteAction", id == null ? null : PATH + "/" + id + "/delete");
        model.addAttribute("labelLink", id == null ? null : PATH + "/" + id + "/label");
        model.addAttribute("code", id == null ? null : ShortCode.Kind.CARTRIDGES.format(find(id, user).getCode()));
        if (id != null) {
            comments.describe(model, CommentThread.Target.CARTRIDGE_BATCH, id, user);
        }
        return "cartridge-batches/form";
    }

    /** Lots for a select box, sorted by lot number: id to lot number. */
    private static <L> Map<UUID, String> lots(List<L> lots, Function<L, UUID> id, Function<L, String> lotNumber) {
        Map<UUID, String> options = new LinkedHashMap<>();
        lots.stream()
                .sorted(Comparator.comparing(lotNumber, String.CASE_INSENSITIVE_ORDER))
                .forEach(lot -> options.put(id.apply(lot), lotNumber.apply(lot)));
        return options;
    }

    private Load load(UUID id, AppUser user) {
        return loadRepository.findByIdAndOwner(id, user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private CartridgeBatch find(UUID id, AppUser user) {
        return repository.findByIdAndOwner(id, user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    /** Whose entry this is; 404 if there is none with this id. */
    private UUID ownerOf(UUID id) {
        return repository.findById(id).map(CartridgeBatch::getOwner)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
}
