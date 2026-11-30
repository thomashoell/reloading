package de.tho.reloading.web;

import de.tho.reloading.entity.AppUser;
import de.tho.reloading.entity.Bullet;
import de.tho.reloading.entity.Casing;
import de.tho.reloading.entity.Powder;
import de.tho.reloading.entity.Primer;
import de.tho.reloading.repository.BulletRepository;
import de.tho.reloading.repository.CaliberCatalog;
import de.tho.reloading.repository.CasingRepository;
import de.tho.reloading.repository.PowderRepository;
import de.tho.reloading.repository.PrimerRepository;
import de.tho.reloading.utility.LengthUnit;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The master data a form can choose from, named the way select boxes show it: group is the manufacturer, label
 * what tells the product apart within it. Lists are sorted by manufacturer, then by what matters for the kind
 * (bullets: name, diameter, weight).
 * <p>
 * Forms do not get these lists: they get the chosen entry only and search the rest, see {@link SearchController}.
 */
@Component
public class ProductOptions {

    /** What can be searched: the path segment of {@link SearchController}. */
    public enum Kind {
        CALIBERS, CASINGS, BULLETS, POWDERS, PRIMERS;

        /** e.g. "bullets"; null for anything else. */
        public static Kind of(String path) {
            return Arrays.stream(values()).filter(kind -> kind.path().equals(path)).findFirst().orElse(null);
        }

        public String path() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    private final CasingRepository casingRepository;
    private final BulletRepository bulletRepository;
    private final PowderRepository powderRepository;
    private final PrimerRepository primerRepository;
    private final CaliberCatalog caliberCatalog;
    private final MasterDataLookup lookup;

    public ProductOptions(CasingRepository casingRepository, BulletRepository bulletRepository,
                          PowderRepository powderRepository, PrimerRepository primerRepository,
                          CaliberCatalog caliberCatalog, MasterDataLookup lookup) {
        this.casingRepository = casingRepository;
        this.bulletRepository = bulletRepository;
        this.powderRepository = powderRepository;
        this.primerRepository = primerRepository;
        this.caliberCatalog = caliberCatalog;
        this.lookup = lookup;
    }

    /**
     * @param caliber only what fits this caliber, and casings are then named without it ("Lapua Match"); null for
     *                all, casings with their caliber ("Lapua", "Match 6.5 Creedmoor")
     * @param user    whose units the weights are in
     */
    public List<ProductOption> of(Kind kind, UUID caliber, AppUser user) {
        return switch (kind) {
            case CALIBERS -> calibers();
            case CASINGS -> casings(caliber);
            case BULLETS -> bullets(caliber, user);
            case POWDERS -> powders();
            case PRIMERS -> primers();
        };
    }

    /** The entry with this id as a list of one, for the select box of a form; empty for null or an unknown id. */
    public List<ProductOption> chosen(Kind kind, UUID id, UUID caliber, AppUser user) {
        if (id == null) {
            return List.of();
        }
        return of(kind, caliber, user).stream().filter(option -> option.id().equals(id)).findFirst()
                .map(List::of).orElse(List.of());
    }

    public List<ProductOption> calibers() {
        return lookup.calibers().stream().map(caliber -> new ProductOption(caliber.getId(), "", caliber.getName())).toList();
    }

    public List<ProductOption> casings(UUID caliber) {
        Map<UUID, String> manufacturers = lookup.manufacturerNames();
        Map<UUID, String> calibers = lookup.caliberNames();
        return casingRepository.findAll().stream()
                .filter(casing -> caliber == null || casing.getCaliber().equals(caliber))
                .sorted(Comparator.comparing((Casing casing) -> calibers.get(casing.getCaliber()), String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(casing -> casing.getModel() == null ? "" : casing.getModel(), String.CASE_INSENSITIVE_ORDER))
                .map(casing -> new ProductOption(casing.getId(), manufacturers.get(casing.getManufacturer()),
                        casing.describe(null, caliber == null ? calibers.get(casing.getCaliber()) : null)))
                .sorted(Comparator.comparing(ProductOption::group, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    public List<ProductOption> bullets(UUID caliber, AppUser user) {
        Map<UUID, String> manufacturers = lookup.manufacturerNames();
        BigDecimal diameter = caliber == null ? null : caliberCatalog.bulletDiameters().get(caliber);
        return bulletRepository.findAll().stream()
                .filter(bullet -> caliber == null || LoadController.fits(bullet, diameter))
                .sorted(Comparator.comparing(Bullet::getName, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(Bullet::getDiameter)
                        .thenComparing(Bullet::getWeight))
                .map(bullet -> new ProductOption(bullet.getId(), manufacturers.get(bullet.getManufacturer()),
                        bullet.getName() + ", " + LengthUnit.formatDiameter(bullet.getDiameter()) + ", "
                                + user.getWeightUnit().formatBullet(bullet.getWeight())))
                .sorted(Comparator.comparing(ProductOption::group, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    public List<ProductOption> powders() {
        Map<UUID, String> manufacturers = lookup.manufacturerNames();
        return powderRepository.findAll().stream()
                .sorted(Comparator.comparing(Powder::getName, String.CASE_INSENSITIVE_ORDER))
                .map(powder -> new ProductOption(powder.getId(), manufacturers.get(powder.getManufacturer()), powder.getName()))
                .sorted(Comparator.comparing(ProductOption::group, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    public List<ProductOption> primers() {
        Map<UUID, String> manufacturers = lookup.manufacturerNames();
        return primerRepository.findAll().stream()
                .sorted(Comparator.comparing(Primer::getName, String.CASE_INSENSITIVE_ORDER))
                .map(primer -> new ProductOption(primer.getId(), manufacturers.get(primer.getManufacturer()),
                        primer.getName() + " (" + primer.getSize().getLabel() + ")"))
                .sorted(Comparator.comparing(ProductOption::group, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    /**
     * The options whose full name contains every word of the query, case does not matter: "eld 264 140" finds
     * "Hornady ELD Match, .264 in (6.71 mm), 140 gr (9.1 g)". Calibers also match their other names
     * ("308 Win." finds ".308 Winchester"). All options for a blank query.
     */
    public List<ProductOption> search(Kind kind, String query, UUID caliber, AppUser user) {
        String[] words = query == null || query.isBlank() ? new String[0]
                : query.strip().toLowerCase(Locale.ROOT).split("\\s+");
        List<ProductOption> all = of(kind, caliber, user);
        if (words.length == 0) {
            return all;
        }
        if (kind == Kind.CALIBERS) {
            // other names are only known to the catalog; one search per word, a caliber has to match each
            List<java.util.Set<UUID>> hits = Arrays.stream(words)
                    .map(word -> caliberCatalog.page(word, null, Integer.MAX_VALUE, 0).stream()
                            .map(CaliberCatalog.Summary::id).collect(java.util.stream.Collectors.toSet()))
                    .toList();
            return all.stream().filter(option -> hits.stream().allMatch(set -> set.contains(option.id()))).toList();
        }
        return all.stream().filter(option -> {
            String text = option.fullName().toLowerCase(Locale.ROOT);
            return Arrays.stream(words).allMatch(text::contains);
        }).toList();
    }

    /** For the select box of a form: the full name of the option with this id; empty if there is none. */
    public Optional<String> name(Kind kind, UUID id, UUID caliber, AppUser user) {
        return chosen(kind, id, caliber, user).stream().findFirst().map(ProductOption::fullName);
    }
}
