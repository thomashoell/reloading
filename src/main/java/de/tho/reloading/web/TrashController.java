package de.tho.reloading.web;

import de.tho.reloading.entity.AppUser;
import de.tho.reloading.entity.BulletLot;
import de.tho.reloading.entity.CartridgeBatch;
import de.tho.reloading.entity.CasingLot;
import de.tho.reloading.entity.Die;
import de.tho.reloading.entity.DiePart;
import de.tho.reloading.entity.Ladder;
import de.tho.reloading.entity.LandsMeasurement;
import de.tho.reloading.entity.Load;
import de.tho.reloading.entity.ProcessedCase;
import de.tho.reloading.entity.VelocitySeries;
import de.tho.reloading.repository.BulletRepository;
import de.tho.reloading.repository.PowderRepository;
import de.tho.reloading.repository.PrimerRepository;
import de.tho.reloading.service.TrashService;
import de.tho.reloading.service.TrashService.Ref;
import de.tho.reloading.user.CurrentUser;
import de.tho.reloading.utility.DateFormats;
import de.tho.reloading.utility.ShortCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The trash of the user: what they deleted, to restore or to delete for good, one by one or the ones ticked. Only
 * the own trash; what an administrator deletes of somebody else's goes to the trash of its owner.
 */
@Slf4j
@Controller
@RequestMapping("/trash")
public class TrashController {

    private static final String PATH = "/trash";
    // in the format of the user, see DateFormats
    private static final DateFormats.Formatter DATE = DateFormats.DATE;
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");

    /**
     * A row of the trash.
     *
     * @param ref       what the forms send, e.g. "LOAD:0190..."
     * @param deletedOn when it went to the trash
     * @param expiresOn when it is deleted for good
     */
    public record Row(String ref, String kind, String name, String deletedOn, String expiresOn) {
    }

    private final TrashService trash;
    private final CurrentUser currentUser;
    private final JdbcTemplate jdbc;
    private final UserDataLookup userData;
    private final MasterDataLookup lookup;
    private final CasingProducts casingProducts;
    private final BulletRepository bullets;
    private final PowderRepository powders;
    private final PrimerRepository primers;

    public TrashController(TrashService trash, CurrentUser currentUser, JdbcTemplate jdbc, UserDataLookup userData,
                           MasterDataLookup lookup, CasingProducts casingProducts, BulletRepository bullets,
                           PowderRepository powders, PrimerRepository primers) {
        this.trash = trash;
        this.currentUser = currentUser;
        this.jdbc = jdbc;
        this.userData = userData;
        this.lookup = lookup;
        this.casingProducts = casingProducts;
        this.bullets = bullets;
        this.powders = powders;
        this.primers = primers;
    }

    @GetMapping
    public String list(Model model) {
        AppUser user = currentUser.get();
        List<Row> rows = trash.list(user.getId()).stream()
                .map(entry -> new Row(entry.ref().toString(), entry.ref().kind().label(), name(entry.ref(), user),
                        DATE.format(entry.deletedAt().atZoneSameInstant(ZONE).toLocalDate()),
                        DATE.format(entry.expires().atZoneSameInstant(ZONE).toLocalDate())))
                .toList();
        model.addAttribute("rows", rows);
        model.addAttribute("keepDays", TrashService.KEEP.toDays());
        return "trash/list";
    }

    /** Restores the one of the button (ref), or else the ticked ones (refs). */
    @PostMapping("/restore")
    public String restore(@RequestParam(required = false) String ref,
                          @RequestParam(required = false) List<String> refs, RedirectAttributes redirect) {
        AppUser user = currentUser.get();
        List<Ref> chosen = chosen(ref, refs);
        report(chosen, trash.restoreAll(chosen, user.getId()), "wiederhergestellt", user, redirect);
        return "redirect:" + PATH;
    }

    /** Deletes the one of the button (ref), or else the ticked ones (refs), for good. */
    @PostMapping("/purge")
    public String purge(@RequestParam(required = false) String ref,
                        @RequestParam(required = false) List<String> refs, RedirectAttributes redirect) {
        AppUser user = currentUser.get();
        List<Ref> chosen = chosen(ref, refs);
        report(chosen, trash.purgeAll(chosen, user.getId()), "endgültig gelöscht", user, redirect);
        return "redirect:" + PATH;
    }

    /** Deletes everything in the trash for good. */
    @PostMapping("/empty")
    public String empty(RedirectAttributes redirect) {
        AppUser user = currentUser.get();
        List<Ref> all = trash.list(user.getId()).stream().map(TrashService.Entry::ref).toList();
        report(all, trash.purgeAll(all, user.getId()), "endgültig gelöscht", user, redirect);
        return "redirect:" + PATH;
    }

    private static List<Ref> chosen(String ref, List<String> refs) {
        List<String> texts = ref != null ? List.of(ref) : refs == null ? List.of() : refs;
        try {
            return texts.stream().map(Ref::parse).toList();
        } catch (IllegalArgumentException e) {
            // not sent by the page
            return List.of();
        }
    }

    private void report(List<Ref> chosen, List<TrashService.Failure> failures, String done, AppUser user,
                        RedirectAttributes redirect) {
        if (chosen.isEmpty()) {
            redirect.addFlashAttribute("error", "Bitte mindestens einen Eintrag auswählen.");
            return;
        }
        int count = chosen.size() - failures.size();
        if (count > 0) {
            redirect.addFlashAttribute("success", (count == 1 ? "1 Eintrag" : count + " Einträge") + " " + done + ".");
        }
        if (!failures.isEmpty()) {
            redirect.addFlashAttribute("error", String.join(" ", failures.stream()
                    .map(failure -> name(failure.ref(), user) + ": " + failure.reason()).toList()));
        }
    }

    /** What the row is, e.g. "Waffe" "TRG 22"; just the kind if it can't be told. */
    String name(Ref ref, AppUser user) {
        try {
            // what others have is none of the user's business
            List<UUID> owners = jdbc.queryForList("SELECT owner FROM " + ref.kind().all() + " WHERE id = ?",
                    UUID.class, ref.id());
            if (!owners.contains(user.getId())) {
                return ref.kind().label();
            }
            String name = describe(ref, user);
            return name == null || name.isBlank() ? ref.kind().label() : name;
        } catch (RuntimeException e) {
            log.warn("Can't name {} in the trash", ref, e);
            return ref.kind().label();
        }
    }

    private String describe(Ref ref, AppUser user) {
        UUID id = ref.id();
        Map<UUID, String> manufacturers = lookup.manufacturerNames();
        return switch (ref.kind()) {
            case RIFLE -> text("SELECT name FROM rifle_all WHERE id = ?", id);
            case SEATING_STEM -> text("SELECT code FROM seating_stem_all WHERE id = ?", id);
            case DIE -> {
                Die die = row(ref, Die.class);
                yield die.getKind().getLabel() + " " + (die.getManufacturer() == null ? ""
                        : manufacturers.get(die.getManufacturer()) + " ") + die.getModel();
            }
            case DIE_PART -> {
                DiePart part = row(ref, DiePart.class);
                yield part.getKind().getLabel() + " " + part.getKind().format(part.getDiameter());
            }
            case CASING_LOT -> {
                CasingLot lot = row(ref, CasingLot.class);
                yield casingProducts.describe(lot) + ", Los " + lot.describe();
            }
            case BULLET_LOT -> {
                BulletLot lot = row(ref, BulletLot.class);
                yield bullets.findById(lot.getBullet()).map(bullet -> manufacturers.get(bullet.getManufacturer())
                        + " " + bullet.getName() + " " + user.getWeightUnit().formatBullet(bullet.getWeight()))
                        .orElse("") + ", Los " + lot.describe();
            }
            case POWDER_LOT -> {
                Map<String, Object> lot = jdbc.queryForMap("SELECT powder, lot_number FROM powder_lot_all WHERE id = ?", id);
                yield powders.findById((UUID) lot.get("powder")).map(powder -> manufacturers.get(powder.getManufacturer())
                        + " " + powder.getName()).orElse("") + ", Los " + lot.get("lot_number");
            }
            case PRIMER_LOT -> {
                Map<String, Object> lot = jdbc.queryForMap("SELECT primer, lot_number FROM primer_lot_all WHERE id = ?", id);
                yield primers.findById((UUID) lot.get("primer")).map(primer -> manufacturers.get(primer.getManufacturer())
                        + " " + primer.getName()).orElse("") + ", Los " + lot.get("lot_number");
            }
            case PROCESSED_CASE -> {
                ProcessedCase cases = row(ref, ProcessedCase.class);
                yield ShortCode.Kind.CASES.format(cases.getCode()) + ", begonnen " + DATE.format(cases.getProcessedOn());
            }
            case LOAD -> userData.loads(user, List.of(row(ref, Load.class))).get(id);
            case LADDER -> userData.ladders(user, List.of(row(ref, Ladder.class))).get(id);
            case CARTRIDGE_BATCH -> {
                CartridgeBatch batch = row(ref, CartridgeBatch.class);
                // its load may be in the trash as well
                Load load = row(new Ref(TrashService.Kind.LOAD, batch.getLoad()), Load.class);
                yield ShortCode.Kind.CARTRIDGES.format(batch.getCode()) + ", " + DATE.format(batch.getLoadedOn())
                        + ", " + batch.getQuantity() + " Stück, " + userData.loads(user, List.of(load)).get(load.getId());
            }
            case VELOCITY_SERIES -> {
                VelocitySeries series = row(ref, VelocitySeries.class);
                yield "vom " + DATE.format(series.getMeasuredOn());
            }
            case TRICKLER -> text("SELECT name FROM trickler_all WHERE id = ?", id);
            case LANDS_MEASUREMENT -> {
                LandsMeasurement measurement = row(ref, LandsMeasurement.class);
                yield text("SELECT name FROM rifle_all WHERE id = ?", measurement.getRifle()) + ", "
                        + bullets.findById(measurement.getBullet()).map(bullet -> manufacturers.get(bullet.getManufacturer())
                        + " " + bullet.getName()).orElse("") + ", vom " + DATE.format(measurement.getMeasuredOn());
            }
        };
    }

    private String text(String sql, UUID id) {
        return jdbc.queryForObject(sql, String.class, id);
    }

    /** The row from the table with the deleted rows, which the repositories don't see. */
    private <T> T row(Ref ref, Class<T> type) {
        return jdbc.queryForObject("SELECT * FROM " + ref.kind().all() + " WHERE id = ?",
                new BeanPropertyRowMapper<>(type), ref.id());
    }
}
