package de.tho.reloading.mcp;

import de.tho.reloading.config.TricklerProperties;
import de.tho.reloading.entity.AppUser;
import de.tho.reloading.entity.Bullet;
import de.tho.reloading.entity.CartridgeBatch;
import de.tho.reloading.entity.Ladder;
import de.tho.reloading.entity.LandsMeasurement;
import de.tho.reloading.entity.Load;
import de.tho.reloading.entity.ProcessedCase;
import de.tho.reloading.entity.Trickler;
import de.tho.reloading.entity.VelocitySeries;
import de.tho.reloading.repository.BulletLotRepository;
import de.tho.reloading.repository.BulletRepository;
import de.tho.reloading.repository.CartridgeBatchRepository;
import de.tho.reloading.repository.CasingLotRepository;
import de.tho.reloading.repository.LadderRepository;
import de.tho.reloading.repository.LandsMeasurementRepository;
import de.tho.reloading.repository.LoadRepository;
import de.tho.reloading.repository.PowderLotRepository;
import de.tho.reloading.repository.PowderRepository;
import de.tho.reloading.repository.PrimerLotRepository;
import de.tho.reloading.repository.PrimerRepository;
import de.tho.reloading.repository.ProcessedCaseRepository;
import de.tho.reloading.repository.RifleRepository;
import de.tho.reloading.repository.StatisticsRepository;
import de.tho.reloading.repository.TricklerRepository;
import de.tho.reloading.repository.VelocitySeriesRepository;
import de.tho.reloading.service.LadderService;
import de.tho.reloading.service.TricklerClient;
import de.tho.reloading.service.VelocitySeriesService;
import de.tho.reloading.utility.LadderVariable;
import de.tho.reloading.utility.LengthUnit;
import de.tho.reloading.utility.ShortCode;
import de.tho.reloading.utility.WeightUnit;
import de.tho.reloading.web.CaseSources;
import de.tho.reloading.web.CasingProducts;
import de.tho.reloading.web.LandsCheck;
import de.tho.reloading.web.MasterDataLookup;
import de.tho.reloading.web.RecipeChecks;
import de.tho.reloading.web.UserDataLookup;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiFunction;

/**
 * The tools of the MCP endpoint. All of them only read (the trickler tools read from the user's device, and
 * change nothing on it), and only the data of the user who asks: the owner is the
 * user of the token, never an argument. What other users have is not offered, unlike in the pages; so no text
 * somebody else wrote reaches the assistant of this user.
 * <p>
 * The database holds SI units. An assistant would not know, and a charge off by a unit is dangerous, so every
 * figure says its unit in the name of its field: grains, mm, m/s, °C.
 */
@Component
@ConditionalOnProperty(name = "reloading.mcp.enabled", havingValue = "true")
public class McpTools {

    /** What a tool has to complain about, e.g. an id it does not find; told to the assistant. */
    public static class Refused extends RuntimeException {
        public Refused(String message) {
            super(message);
        }
    }

    /** A tool: how it is described to the assistant, and what it does. */
    private record Tool(String name, String title, String description, Map<String, Object> schema,
                        BiFunction<AppUser, Map<?, ?>, Map<String, Object>> action) {
    }

    private static final int DEFAULT_LIMIT = 50;
    private static final int MAX_LIMIT = 200;
    private static final BigDecimal ZERO_CELSIUS = new BigDecimal("273.15");

    private final Map<String, Tool> tools = new LinkedHashMap<>();

    private final RifleRepository rifles;
    private final CasingLotRepository casingLots;
    private final BulletLotRepository bulletLots;
    private final PowderLotRepository powderLots;
    private final PrimerLotRepository primerLots;
    private final BulletRepository bullets;
    private final PowderRepository powders;
    private final PrimerRepository primers;
    private final ProcessedCaseRepository caseBatches;
    private final LoadRepository loads;
    private final LadderRepository ladders;
    private final CartridgeBatchRepository cartridgeBatches;
    private final VelocitySeriesRepository velocitySeries;
    private final LandsMeasurementRepository landsMeasurements;
    private final StatisticsRepository statistics;
    private final VelocitySeriesService velocityService;
    private final LadderService ladderService;
    private final MasterDataLookup lookup;
    private final UserDataLookup userData;
    private final CasingProducts casingProducts;
    private final LandsCheck landsCheck;
    private final RecipeChecks recipeChecks;
    private final CaseSources caseSources;
    private final TricklerRepository tricklers;
    private final TricklerClient tricklerClient;

    public McpTools(RifleRepository rifles, CasingLotRepository casingLots, BulletLotRepository bulletLots,
                    PowderLotRepository powderLots, PrimerLotRepository primerLots, BulletRepository bullets,
                    PowderRepository powders, PrimerRepository primers, ProcessedCaseRepository caseBatches,
                    LoadRepository loads, LadderRepository ladders, CartridgeBatchRepository cartridgeBatches,
                    VelocitySeriesRepository velocitySeries, LandsMeasurementRepository landsMeasurements,
                    StatisticsRepository statistics, VelocitySeriesService velocityService,
                    LadderService ladderService, MasterDataLookup lookup, UserDataLookup userData,
                    CasingProducts casingProducts, LandsCheck landsCheck, RecipeChecks recipeChecks,
                    CaseSources caseSources, TricklerRepository tricklers, TricklerClient tricklerClient,
                    TricklerProperties tricklerProperties) {
        this.rifles = rifles;
        this.casingLots = casingLots;
        this.bulletLots = bulletLots;
        this.powderLots = powderLots;
        this.primerLots = primerLots;
        this.bullets = bullets;
        this.powders = powders;
        this.primers = primers;
        this.caseBatches = caseBatches;
        this.loads = loads;
        this.ladders = ladders;
        this.cartridgeBatches = cartridgeBatches;
        this.velocitySeries = velocitySeries;
        this.landsMeasurements = landsMeasurements;
        this.statistics = statistics;
        this.velocityService = velocityService;
        this.ladderService = ladderService;
        this.lookup = lookup;
        this.userData = userData;
        this.casingProducts = casingProducts;
        this.landsCheck = landsCheck;
        this.recipeChecks = recipeChecks;
        this.caseSources = caseSources;
        this.tricklers = tricklers;
        this.tricklerClient = tricklerClient;

        Map<String, Object> limit = property("integer", "How many at most, 1 to " + MAX_LIMIT + "; default " + DEFAULT_LIMIT + ".");
        Map<String, Object> id = property("string", "The id (UUID) as returned by a list tool.");
        add("list_rifles", "Waffen", "The rifles of the user: name, maker, caliber, barrel length and twist in mm.",
                schema(Map.of()), this::listRifles);
        add("list_lots", "Lose", "The component lots the user has in stock: cases, bullets, powder or primers, with "
                        + "product, lot number and whether the lot is used up.",
                schema(Map.of("kind", enumeration("Which component.", "casing", "bullet", "powder", "primer")), "kind"),
                this::listLots);
        add("list_case_batches", "Hülsenchargen", "Batches of cases prepared for loading: code (H-...), what the "
                        + "cases are, how often fired and from which rifle, how they are sized, case length in mm, case "
                        + "capacity in grains of water, and whether the batch is completed.",
                schema(Map.of("limit", limit)), this::listCaseBatches);
        add("list_loads", "Ladungen", "The loads (recipes) of the user, without the steps of ladders: caliber, "
                        + "cases, bullet, powder and charge in grains, primer, cartridge overall length (COAL) and base "
                        + "to ogive (CBTO) in mm, the rifle the load was developed for, and what was measured: shots, "
                        + "median velocity and standard deviation in m/s.",
                schema(Map.of("caliber", property("string", "Only loads of calibers whose name contains this, e.g. \"6.5 Creedmoor\"."),
                        "limit", limit)), this::listLoads);
        add("get_load", "Ladung", "One load in full: the recipe as in list_loads, the lots it is made of, its "
                        + "cartridge batches with their velocities, and how far the bullet sits behind the lands of the "
                        + "rifle (jump) if the lands were measured.",
                schema(Map.of("id", id), "id"), this::getLoad);
        add("list_cartridge_batches", "Patronenchargen", "Batches of loaded cartridges: code (P-...), the load, "
                        + "when loaded, how many, for which rifle, and the velocities measured with them in m/s.",
                schema(Map.of("load", property("string", "Only the batches of this load (id)."), "limit", limit)),
                this::listCartridgeBatches);
        add("list_velocity_series", "V0-Messreihen", "Series of velocity measurements: day, temperature in °C, "
                        + "cartridge batch and load, number of shots, mean, standard deviation and extreme spread in m/s.",
                schema(Map.of("load", property("string", "Only the series of this load (id)."), "limit", limit)),
                this::listVelocitySeries);
        add("get_velocity_series", "V0-Messreihe", "One series of velocity measurements with every shot in m/s.",
                schema(Map.of("id", id), "id"), this::getVelocitySeries);
        add("list_ladders", "Ladeleitern", "The ladders (load development test series) of the user: what is varied "
                        + "(powder charge or seating depth) and the recipe all steps share.",
                schema(Map.of("limit", limit)), this::listLadders);
        add("get_ladder", "Ladeleiter", "One ladder with its steps: the value of each step (charge in grains or CBTO "
                        + "in mm), the cartridges loaded, and the velocities measured in m/s.",
                schema(Map.of("id", id), "id"), this::getLadder);
        add("list_lands_measurements", "Feldkontakt", "Where the ogive of a bullet touches the lands of a rifle, "
                        + "measured on a dummy cartridge: CBTO at the lands in mm, the minimum jump the user wants to keep, "
                        + "and the longest CBTO that keeps it.",
                schema(Map.of()), this::listLandsMeasurements);
        add("find_by_code", "Code", "Finds the case batch (H-...) or cartridge batch (P-...) with the short code "
                        + "printed on its slip or label.",
                schema(Map.of("code", property("string", "The code, e.g. \"H-7K3QF\" or \"P-4MT9X\".")), "code"),
                this::findByCode);
        // only where the operator lets the application call tricklers at all
        if (tricklerProperties.enabled()) {
            add("list_tricklers", "Trickler", "The powder tricklers (Robo-Trickler) of the user: name and the "
                            + "profile the application selects on it before it sends a charge.",
                    schema(Map.of()), this::listTricklers);
            add("get_trickler_state", "Trickler: Stand", "What a trickler of the user says right now, read from "
                            + "the device: the weight on its scale, the target weight, the unit both are in (grains or "
                            + "grams, as the scale is set), whether it is running, the active profile and the profiles "
                            + "it has. Nothing on the device is changed.",
                    schema(Map.of("id", id), "id"), this::getTricklerState);
            add("get_trickler_profile", "Trickler: Profil", "A powder profile as the trickler keeps it, read from "
                            + "the device: tolerance, alarm threshold, weight per revolution, and the trickle map "
                            + "(for which remaining weight it turns how many steps at what speed, and how many scale "
                            + "readings it waits for). Weights are in the unit of the scale, see get_trickler_state.",
                    schema(Map.of("id", id, "profile", property("string", "The name of the profile; default: the "
                            + "active one.")), "id"), this::getTricklerProfile);
        }
    }

    /** The tools as tools/list tells them. */
    public List<Map<String, Object>> list() {
        return tools.values().stream().map(tool -> {
            Map<String, Object> described = new LinkedHashMap<>();
            described.put("name", tool.name());
            described.put("title", tool.title());
            described.put("description", tool.description());
            described.put("inputSchema", tool.schema());
            described.put("annotations", Map.of("readOnlyHint", true, "openWorldHint", false));
            return described;
        }).toList();
    }

    public boolean has(String name) {
        return tools.containsKey(name);
    }

    /** @throws Refused if the arguments are no good */
    public Map<String, Object> call(String name, AppUser user, Map<?, ?> arguments) {
        return tools.get(name).action().apply(user, arguments);
    }

    // ---- the tools

    private Map<String, Object> listRifles(AppUser user, Map<?, ?> arguments) {
        Map<UUID, String> manufacturers = lookup.manufacturerNames();
        Map<UUID, String> calibers = lookup.caliberNames();
        return Map.of("rifles", rifles.findByOwner(user.getId()).stream()
                .sorted(Comparator.comparing(rifle -> rifle.getName(), String.CASE_INSENSITIVE_ORDER))
                .map(rifle -> row("id", rifle.getId(), "name", rifle.getName(),
                        "manufacturer", manufacturers.get(rifle.getManufacturer()), "model", rifle.getModel(),
                        "caliber", calibers.get(rifle.getCaliber()),
                        "barrel_length_mm", mm(rifle.getBarrelLength()), "twist_length_mm", mm(rifle.getLengthOfTwist())))
                .toList());
    }

    private Map<String, Object> listLots(AppUser user, Map<?, ?> arguments) {
        UUID owner = user.getId();
        Map<UUID, String> manufacturers = lookup.manufacturerNames();
        String kind = text(arguments, "kind");
        List<Map<String, Object>> lots = switch (kind == null ? "" : kind) {
            case "casing" -> casingLots.findByOwner(owner).stream()
                    .map(lot -> row("id", lot.getId(), "product", casingProducts.describe(lot),
                            "lot", lot.describe(), "from_factory_ammunition", lot.isFactoryAmmunition(),
                            "used_up", lot.isUsedUp(), "package_quantity", lot.getPackageQuantity())).toList();
            case "bullet" -> bulletLots.findByOwner(owner).stream()
                    .map(lot -> row("id", lot.getId(),
                            "product", bullets.findById(lot.getBullet()).map(bullet -> name(bullet, manufacturers)).orElse(null),
                            "bullet_weight_grains", bullets.findById(lot.getBullet()).map(bullet -> grains(bullet.getWeight())).orElse(null),
                            "lot", lot.describe(), "used_up", lot.isUsedUp(),
                            "package_quantity", lot.getPackageQuantity())).toList();
            case "powder" -> powderLots.findByOwner(owner).stream()
                    .map(lot -> row("id", lot.getId(),
                            "product", powders.findById(lot.getPowder()).map(powder -> manufacturers.get(powder.getManufacturer())
                                    + " " + powder.getName()).orElse(null),
                            "lot", lot.getLotNumber(), "used_up", lot.isUsedUp(),
                            "package_weight_grams", lot.getPackageWeight() == null ? null
                                    : lot.getPackageWeight().movePointRight(3).setScale(1, RoundingMode.HALF_UP))).toList();
            case "primer" -> primerLots.findByOwner(owner).stream()
                    .map(lot -> row("id", lot.getId(),
                            "product", primers.findById(lot.getPrimer()).map(primer -> manufacturers.get(primer.getManufacturer())
                                    + " " + primer.getName()).orElse(null),
                            "lot", lot.getLotNumber(), "used_up", lot.isUsedUp(),
                            "package_quantity", lot.getPackageQuantity())).toList();
            default -> throw new Refused("kind must be one of casing, bullet, powder, primer");
        };
        return Map.of("kind", kind, "lots", lots);
    }

    private Map<String, Object> listCaseBatches(AppUser user, Map<?, ?> arguments) {
        Map<UUID, String> rifleNames = userData.rifles(user);
        return Map.of("case_batches", caseBatches.findByOwner(user.getId()).stream()
                .sorted(Comparator.comparing(ProcessedCase::getProcessedOn).thenComparing(ProcessedCase::getId).reversed())
                .limit(limit(arguments))
                .map(batch -> caseBatch(batch, rifleNames))
                .toList());
    }

    private Map<String, Object> caseBatch(ProcessedCase batch, Map<UUID, String> rifleNames) {
        BigDecimal capacity = statistics.caseCapacity(batch.getOwner(), batch.getId());
        return row("id", batch.getId(), "code", ShortCode.Kind.CASES.format(batch.getCode()),
                "cases", casingLots.findById(batch.getCasingLot()).map(casingProducts::describe).orElse(null),
                "lot", casingLots.findById(batch.getCasingLot()).map(lot -> lot.describe()).orElse(null),
                "quantity", batch.getQuantity(), "times_fired", batch.getTimesFired(),
                "fired_from_rifle", batch.getFiredFrom() == null ? null : rifleNames.get(batch.getFiredFrom()),
                "sizing", batch.getCalibrationMethod() == null ? null : batch.getCalibrationMethod().getLabel(),
                "case_length_mm", mm(batch.getCaseLength()),
                "case_capacity_grains_of_water", grains(capacity),
                "begun_on", batch.getProcessedOn(), "completed_on", batch.getCompletedOn(),
                "completed", batch.getCompletedOn() != null);
    }

    private Map<String, Object> listLoads(AppUser user, Map<?, ?> arguments) {
        String caliber = text(arguments, "caliber");
        Map<UUID, String> rifleNames = userData.rifles(user);
        return Map.of("loads", loads.findByOwnerAndLadderIsNull(user.getId()).stream()
                .map(load -> load(load, user, rifleNames))
                .filter(load -> caliber == null || String.valueOf(load.get("caliber")).toLowerCase()
                        .contains(caliber.strip().toLowerCase()))
                .sorted(Comparator.comparing((Map<String, Object> load) -> String.valueOf(load.get("caliber")))
                        .thenComparing(load -> (BigDecimal) load.get("powder_charge_grains")))
                .limit(limit(arguments))
                .toList());
    }

    /** The recipe of a load and what was measured with it. */
    private Map<String, Object> load(Load load, AppUser user, Map<UUID, String> rifleNames) {
        Map<UUID, String> manufacturers = lookup.manufacturerNames();
        CasingProducts.Product cases = casingProducts.of(load);
        Bullet bullet = bullets.findById(load.getBullet()).orElse(null);
        StatisticsRepository.LoadFigures figures = statistics.ofLoad(user.getId(), load.getId());
        return row("id", load.getId(),
                "caliber", cases == null ? null : lookup.caliberNames().get(cases.caliber()),
                "cases", casingProducts.describeWithoutCaliber(cases),
                "bullet", bullet == null ? null : name(bullet, manufacturers),
                "bullet_weight_grains", bullet == null ? null : grains(bullet.getWeight()),
                "powder", powders.findById(load.getPowder()).map(powder -> manufacturers.get(powder.getManufacturer())
                        + " " + powder.getName()).orElse(null),
                "powder_charge_grains", grains(load.getPowderCharge()),
                "primer", primers.findById(load.getPrimer()).map(primer -> manufacturers.get(primer.getManufacturer())
                        + " " + primer.getName()).orElse(null),
                "overall_length_coal_mm", mm(load.getOverallLength()),
                "base_to_ogive_cbto_mm", mm(load.getBaseToOgive()),
                "rifle", load.getRifle() == null ? null : rifleNames.get(load.getRifle()),
                "shots_measured", figures == null ? null : figures.shots(),
                "velocity_median_m_per_s", figures == null ? null : figures.median(),
                "velocity_standard_deviation_m_per_s", figures == null ? null : figures.standardDeviation());
    }

    private Map<String, Object> getLoad(AppUser user, Map<?, ?> arguments) {
        UUID owner = user.getId();
        Load load = loads.findByIdAndOwner(id(arguments, "id"), owner)
                .orElseThrow(() -> new Refused("There is no load with this id."));
        Map<UUID, String> rifleNames = userData.rifles(user);
        Map<String, Object> found = load(load, user, rifleNames);
        if (load.getLadder() != null) {
            found.put("ladder", load.getLadder());
            found.put("ladder_step", load.getLadderStep());
        }
        found.put("made_of", recipeChecks.describeLotsOf(load, user));
        found.put("cartridge_batches", cartridgeBatches(cartridgeBatches.findByOwnerAndLoad(owner, load.getId()), user,
                rifleNames));
        LandsCheck.Result lands = landsCheck.check(load);
        if (lands != null) {
            found.put("lands", row("measured_on", lands.measuredOn(),
                    "jump_mm", mm(lands.jump()), "minimum_jump_mm", mm(lands.minJump()),
                    "longest_length_keeping_the_minimum_jump_mm", mm(lands.limit()),
                    "compared_by", lands.byOverallLength() ? "overall length (COAL)" : "base to ogive (CBTO)",
                    "too_close_to_the_lands", lands.tooClose(), "bullet_in_the_lands", lands.jammed(),
                    "hints", lands.hints().isEmpty() ? null : lands.hints()));
        }
        return found;
    }

    private Map<String, Object> listCartridgeBatches(AppUser user, Map<?, ?> arguments) {
        UUID owner = user.getId();
        UUID load = optionalId(arguments, "load");
        List<CartridgeBatch> batches = (load != null ? cartridgeBatches.findByOwnerAndLoad(owner, load)
                : cartridgeBatches.findByOwner(owner)).stream()
                .sorted(Comparator.comparing(CartridgeBatch::getLoadedOn).thenComparing(CartridgeBatch::getId).reversed())
                .limit(limit(arguments))
                .toList();
        return Map.of("cartridge_batches", cartridgeBatches(batches, user, userData.rifles(user)));
    }

    private List<Map<String, Object>> cartridgeBatches(List<CartridgeBatch> batches, AppUser user,
                                                       Map<UUID, String> rifleNames) {
        UUID owner = user.getId();
        Map<UUID, StatisticsRepository.VelocityFigures> figures = statistics.ofBatches(owner,
                batches.stream().map(CartridgeBatch::getId).toList());
        Map<UUID, String> loadNames = userData.loads(user, loads.findByOwnerAndIdIn(owner,
                batches.stream().map(CartridgeBatch::getLoad).distinct().toList()));
        return batches.stream().map(batch -> {
            Map<String, Object> found = row("id", batch.getId(),
                    "code", ShortCode.Kind.CARTRIDGES.format(batch.getCode()),
                    "load", batch.getLoad(), "load_name", loadNames.get(batch.getLoad()),
                    "ladder", batch.getLadder(), "loaded_on", batch.getLoadedOn(), "quantity", batch.getQuantity(),
                    "rifle", batch.getRifle() == null ? null : rifleNames.get(batch.getRifle()),
                    "case_batch", batch.getProcessedCase(),
                    "fired_cases_collected_in", caseSources.collectedFrom(batch).stream()
                            .map(collected -> ShortCode.Kind.CASES.format(collected.getCode())).toList());
            found.putAll(velocities(figures.get(batch.getId())));
            return found;
        }).toList();
    }

    private Map<String, Object> listVelocitySeries(AppUser user, Map<?, ?> arguments) {
        UUID owner = user.getId();
        UUID load = optionalId(arguments, "load");
        List<VelocitySeries> series = (load != null ? velocitySeries.findByOwnerAndLoad(owner, load)
                : velocitySeries.findByOwner(owner)).stream()
                .sorted(Comparator.comparing(VelocitySeries::getMeasuredOn).thenComparing(VelocitySeries::getId).reversed())
                .limit(limit(arguments))
                .toList();
        Map<UUID, StatisticsRepository.VelocityFigures> figures = statistics.ofSeries(owner,
                series.stream().map(VelocitySeries::getId).toList());
        Map<UUID, String> rifleNames = userData.rifles(user);
        return Map.of("velocity_series", series.stream()
                .map(found -> series(found, figures.get(found.getId()), rifleNames)).toList());
    }

    private Map<String, Object> series(VelocitySeries series, StatisticsRepository.VelocityFigures figures,
                                       Map<UUID, String> rifleNames) {
        Map<String, Object> found = row("id", series.getId(), "measured_on", series.getMeasuredOn(),
                "temperature_celsius", series.getTemperature() == null ? null
                        : series.getTemperature().subtract(ZERO_CELSIUS).setScale(1, RoundingMode.HALF_UP),
                "load", series.getLoad(), "cartridge_batch", series.getCartridgeBatch(),
                "rifle", series.getRifle() == null ? null : rifleNames.get(series.getRifle()));
        found.putAll(velocities(figures));
        return found;
    }

    private Map<String, Object> getVelocitySeries(AppUser user, Map<?, ?> arguments) {
        UUID owner = user.getId();
        VelocitySeries series = velocitySeries.findByIdAndOwner(id(arguments, "id"), owner)
                .orElseThrow(() -> new Refused("There is no velocity series with this id."));
        Map<String, Object> found = series(series, statistics.ofSeries(owner, series.getId()), userData.rifles(user));
        found.put("shots_m_per_s", velocityService.velocities(owner, series.getId()));
        return found;
    }

    private Map<String, Object> listLadders(AppUser user, Map<?, ?> arguments) {
        List<Ladder> found = ladders.findByOwner(user.getId()).stream()
                .sorted(Comparator.comparing(Ladder::getId).reversed())
                .limit(limit(arguments))
                .toList();
        Map<UUID, String> names = userData.ladders(user, found);
        Map<UUID, String> rifleNames = userData.rifles(user);
        return Map.of("ladders", found.stream().map(ladder -> ladder(ladder, names, rifleNames)).toList());
    }

    private Map<String, Object> ladder(Ladder ladder, Map<UUID, String> names, Map<UUID, String> rifleNames) {
        boolean charges = ladder.getVariable() == LadderVariable.POWDER_CHARGE;
        return row("id", ladder.getId(), "recipe", names.get(ladder.getId()),
                "varies", charges ? "powder charge" : "seating depth (CBTO)",
                // what the steps share
                "powder_charge_grains", charges ? null : grains(ladder.getPowderCharge()),
                "overall_length_coal_mm", mm(ladder.getOverallLength()),
                "base_to_ogive_cbto_mm", charges ? mm(ladder.getBaseToOgive()) : null,
                "rifle", ladder.getRifle() == null ? null : rifleNames.get(ladder.getRifle()));
    }

    private Map<String, Object> getLadder(AppUser user, Map<?, ?> arguments) {
        UUID owner = user.getId();
        Ladder ladder = ladders.findByIdAndOwner(id(arguments, "id"), owner)
                .orElseThrow(() -> new Refused("There is no ladder with this id."));
        Map<String, Object> found = ladder(ladder, userData.ladders(user, List.of(ladder)), userData.rifles(user));
        List<LadderService.Stored> steps = ladderService.steps(owner, ladder.getId());
        Map<UUID, StatisticsRepository.VelocityFigures> figures = statistics.ofBatches(owner,
                steps.stream().map(step -> step.batch().getId()).toList());
        boolean charges = ladder.getVariable() == LadderVariable.POWDER_CHARGE;
        found.put("steps", steps.stream().map(step -> {
            Map<String, Object> described = row("step", step.number(),
                    "powder_charge_grains", grains(step.load().getPowderCharge()),
                    "base_to_ogive_cbto_mm", mm(step.load().getBaseToOgive()),
                    "overall_length_coal_mm", charges ? null : mm(step.load().getOverallLength()),
                    "code", ShortCode.Kind.CARTRIDGES.format(step.batch().getCode()),
                    "cartridges", step.batch().getQuantity(), "loaded_on", step.batch().getLoadedOn(),
                    "load", step.load().getId(), "cartridge_batch", step.batch().getId());
            described.putAll(velocities(figures.get(step.batch().getId())));
            LandsCheck.Result lands = landsCheck.check(step.load());
            if (lands != null && lands.jump() != null) {
                described.put("jump_mm", mm(lands.jump()));
                described.put("too_close_to_the_lands", lands.tooClose());
            }
            return described;
        }).toList());
        return found;
    }

    private Map<String, Object> listLandsMeasurements(AppUser user, Map<?, ?> arguments) {
        Map<UUID, String> rifleNames = userData.rifles(user);
        Map<UUID, String> manufacturers = lookup.manufacturerNames();
        return Map.of("lands_measurements", landsMeasurements.findByOwner(user.getId()).stream()
                .sorted(Comparator.comparing(LandsMeasurement::getMeasuredOn).reversed())
                .map(measurement -> row("id", measurement.getId(), "measured_on", measurement.getMeasuredOn(),
                        "rifle", rifleNames.get(measurement.getRifle()),
                        "bullet", bullets.findById(measurement.getBullet()).map(bullet -> name(bullet, manufacturers)).orElse(null),
                        "cases_of_the_dummy", casingLots.findById(measurement.getCasingLot()).map(casingProducts::describe).orElse(null),
                        "case_of_the_dummy_times_fired", measurement.getTimesFired(),
                        "base_to_ogive_cbto_at_the_lands_mm", mm(measurement.getBaseToOgive()),
                        "overall_length_coal_at_the_lands_mm", mm(measurement.getOverallLength()),
                        "minimum_jump_mm", mm(measurement.getMinJump()),
                        "longest_cbto_keeping_the_minimum_jump_mm", mm(measurement.getBaseToOgive().subtract(measurement.getMinJump())),
                        "case_length_mm", mm(measurement.getCaseLength()),
                        "base_to_shoulder_mm", mm(measurement.getBaseToShoulder()),
                        "bullet_length_mm", mm(measurement.getBulletLength()),
                        "notes", measurement.getNotes()))
                .toList());
    }

    private Map<String, Object> findByCode(AppUser user, Map<?, ?> arguments) {
        UUID owner = user.getId();
        ShortCode code = ShortCode.parse(text(arguments, "code"));
        if (code == null) {
            throw new Refused("That is no code. A code looks like H-7K3QF or P-4MT9X.");
        }
        Map<UUID, String> rifleNames = userData.rifles(user);
        // without the letter for the kind both are tried, case batches first; only what belongs to the user
        if (code.kind() != ShortCode.Kind.CARTRIDGES) {
            var cases = caseBatches.findByCode(code.value()).filter(batch -> batch.getOwner().equals(owner));
            if (cases.isPresent()) {
                return Map.of("kind", "case batch", "case_batch", caseBatch(cases.get(), rifleNames));
            }
        }
        if (code.kind() != ShortCode.Kind.CASES) {
            var cartridges = cartridgeBatches.findByCode(code.value()).filter(batch -> batch.getOwner().equals(owner));
            if (cartridges.isPresent()) {
                return Map.of("kind", "cartridge batch",
                        "cartridge_batch", cartridgeBatches(List.of(cartridges.get()), user, rifleNames).getFirst());
            }
        }
        throw new Refused("There is no batch with this code.");
    }

    private Map<String, Object> listTricklers(AppUser user, Map<?, ?> arguments) {
        return Map.of("tricklers", tricklers.findByOwner(user.getId()).stream()
                .sorted(Comparator.comparing(Trickler::getName, String.CASE_INSENSITIVE_ORDER))
                .map(trickler -> row("id", trickler.getId(), "name", trickler.getName(),
                        "selected_profile", trickler.getProfile()))
                .toList());
    }

    private Map<String, Object> getTricklerState(AppUser user, Map<?, ?> arguments) {
        Trickler trickler = trickler(user, arguments);
        try {
            TricklerClient.State state = tricklerClient.state(trickler);
            WeightUnit unit = state.weightUnit();
            return row("id", trickler.getId(), "name", trickler.getName(), "reachable", true,
                    "weight", state.weight(), "target", tricklerClient.target(trickler),
                    // a firmware that does not say is taken to be in grains, as when a charge is sent
                    "unit", unit == null ? "unknown" : unit == WeightUnit.GRAM ? "grams" : "grains",
                    "unit_reported_by_device", state.unit() != null,
                    "running", state.running(),
                    "active_profile", tricklerClient.profile(trickler),
                    "profiles", tricklerClient.profiles(trickler));
        } catch (TricklerClient.Unreachable e) {
            return row("id", trickler.getId(), "name", trickler.getName(), "reachable", false);
        }
    }

    private Map<String, Object> getTricklerProfile(AppUser user, Map<?, ?> arguments) {
        Trickler trickler = trickler(user, arguments);
        try {
            String name = text(arguments, "profile");
            if (name == null) {
                name = tricklerClient.profile(trickler);
            }
            Object content = tricklerClient.profileContent(trickler, name.strip());
            if (content == null) {
                throw new Refused("The trickler has no profile of this name. It has: "
                        + String.join(", ", tricklerClient.profiles(trickler)));
            }
            return row("id", trickler.getId(), "profile", name.strip(), "content", content);
        } catch (TricklerClient.Unreachable e) {
            throw new Refused("The trickler can't be reached right now.");
        }
    }

    /** The trickler of this user with the id of the arguments. */
    private Trickler trickler(AppUser user, Map<?, ?> arguments) {
        return tricklers.findByIdAndOwner(id(arguments, "id"), user.getId())
                .orElseThrow(() -> new Refused("No trickler of yours has this id."));
    }

    // ---- helpers

    private void add(String name, String title, String description, Map<String, Object> schema,
                     BiFunction<AppUser, Map<?, ?>, Map<String, Object>> action) {
        tools.put(name, new Tool(name, title, description, schema, action));
    }

    private static Map<String, Object> schema(Map<String, Object> properties, String... required) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", new java.util.TreeMap<>(properties));
        if (required.length > 0) {
            schema.put("required", List.of(required));
        }
        schema.put("additionalProperties", false);
        return schema;
    }

    private static Map<String, Object> property(String type, String description) {
        return Map.of("type", type, "description", description);
    }

    private static Map<String, Object> enumeration(String description, String... values) {
        return Map.of("type", "string", "description", description, "enum", List.of(values));
    }

    /** A JSON object of these names and values, in this order; what is null is left out. */
    private static Map<String, Object> row(Object... namesAndValues) {
        Map<String, Object> row = new LinkedHashMap<>();
        for (int i = 0; i < namesAndValues.length; i += 2) {
            Object value = namesAndValues[i + 1];
            if (value != null) {
                // ids and days as text
                row.put((String) namesAndValues[i], value instanceof UUID || value instanceof java.time.LocalDate
                        ? value.toString() : value);
            }
        }
        return row;
    }

    private static Map<String, Object> velocities(StatisticsRepository.VelocityFigures figures) {
        return figures == null || figures.count() == 0 ? row("shots_measured", 0)
                : row("shots_measured", figures.count(), "velocity_mean_m_per_s", figures.mean(),
                "velocity_standard_deviation_m_per_s", figures.standardDeviation(),
                "velocity_extreme_spread_m_per_s", figures.extremeSpread());
    }

    private static String name(Bullet bullet, Map<UUID, String> manufacturers) {
        return manufacturers.get(bullet.getManufacturer()) + " " + bullet.getName();
    }

    /** A mass of the database (kg) in grains, two decimals. */
    private static BigDecimal grains(BigDecimal si) {
        return si == null ? null : WeightUnit.GRAIN.fromSi(si).setScale(2, RoundingMode.HALF_UP);
    }

    /** A length of the database (m) in millimeters, three decimals. */
    private static BigDecimal mm(BigDecimal si) {
        return si == null ? null : LengthUnit.MILLIMETER.fromSi(si).setScale(3, RoundingMode.HALF_UP);
    }

    private static String text(Map<?, ?> arguments, String name) {
        return arguments.get(name) instanceof String text && !text.isBlank() ? text : null;
    }

    private static UUID id(Map<?, ?> arguments, String name) {
        UUID id = optionalId(arguments, name);
        if (id == null) {
            throw new Refused(name + " is required: an id (UUID) as returned by a list tool.");
        }
        return id;
    }

    private static UUID optionalId(Map<?, ?> arguments, String name) {
        String text = text(arguments, name);
        try {
            return text == null ? null : UUID.fromString(text.strip());
        } catch (IllegalArgumentException e) {
            throw new Refused(name + " is no id (UUID): " + text);
        }
    }

    private static int limit(Map<?, ?> arguments) {
        return arguments.get("limit") instanceof Number number
                ? Math.max(1, Math.min(MAX_LIMIT, number.intValue())) : DEFAULT_LIMIT;
    }
}
