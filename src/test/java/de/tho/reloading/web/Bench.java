package de.tho.reloading.web;

import de.tho.reloading.entity.BulletLot;
import de.tho.reloading.entity.CartridgeBatch;
import de.tho.reloading.entity.CasingLot;
import de.tho.reloading.entity.Die;
import de.tho.reloading.entity.DiePart;
import de.tho.reloading.entity.Load;
import de.tho.reloading.entity.PowderLot;
import de.tho.reloading.entity.PrimerLot;
import de.tho.reloading.entity.ProcessedCase;
import de.tho.reloading.entity.Rifle;
import de.tho.reloading.repository.BulletLotRepository;
import de.tho.reloading.repository.BulletRepository;
import de.tho.reloading.repository.CaliberRepository;
import de.tho.reloading.repository.CartridgeBatchRepository;
import de.tho.reloading.repository.CasingLotRepository;
import de.tho.reloading.repository.CasingRepository;
import de.tho.reloading.repository.DiePartRepository;
import de.tho.reloading.repository.DieRepository;
import de.tho.reloading.repository.LoadRepository;
import de.tho.reloading.repository.ManufacturerRepository;
import de.tho.reloading.repository.PowderLotRepository;
import de.tho.reloading.repository.PowderRepository;
import de.tho.reloading.repository.PrimerLotRepository;
import de.tho.reloading.repository.PrimerRepository;
import de.tho.reloading.repository.ProcessedCaseRepository;
import de.tho.reloading.repository.RifleRepository;
import de.tho.reloading.user.UserService;
import de.tho.reloading.utility.Calibration;
import de.tho.reloading.utility.DieKind;
import de.tho.reloading.utility.DiePartKind;
import de.tho.reloading.utility.WeightUnit;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * What a user has on the loading bench, for the tests of the pages ({@code @Import(Bench.class)}): saved straight
 * through the repositories, so a test only clicks through what it is about.
 * The products are the same for everybody and come from the seed: Lapua 6.5 Creedmoor cases, Hornady ELD Match
 * .264 140 gr, Vihtavuori N555 and CCI BR-4.
 */
public class Bench {

    /**
     * A user with a rifle "TRG subject", one lot of every component ("C-subject", "B-subject", "P-subject",
     * "Z-subject") and a completed batch of 100 new cases, begun on 01.10.2026.
     */
    public record Setup(String subject, UUID owner, UUID rifle, UUID casingLot, UUID caseBatch, UUID bulletLot,
                        UUID powderLot, UUID primerLot) {
    }

    @Autowired
    private UserService userService;
    @Autowired
    private ManufacturerRepository manufacturerRepository;
    @Autowired
    private CaliberRepository caliberRepository;
    @Autowired
    private CasingRepository casingRepository;
    @Autowired
    private BulletRepository bulletRepository;
    @Autowired
    private PowderRepository powderRepository;
    @Autowired
    private PrimerRepository primerRepository;
    @Autowired
    private RifleRepository rifleRepository;
    @Autowired
    private CasingLotRepository casingLotRepository;
    @Autowired
    private BulletLotRepository bulletLotRepository;
    @Autowired
    private PowderLotRepository powderLotRepository;
    @Autowired
    private PrimerLotRepository primerLotRepository;
    @Autowired
    private ProcessedCaseRepository processedCaseRepository;
    @Autowired
    private LoadRepository loadRepository;
    @Autowired
    private CartridgeBatchRepository cartridgeBatchRepository;
    @Autowired
    private DieRepository dieRepository;
    @Autowired
    private DiePartRepository diePartRepository;

    /** A Hornady bushing or mandrel of the owner with this diameter in millimeters, e.g. "7.34". */
    public UUID diePart(UUID owner, DiePartKind kind, String millimeters) {
        DiePart part = new DiePart();
        part.setOwner(owner);
        part.setKind(kind);
        part.setManufacturer(manufacturer("Hornady"));
        part.setDiameter(new BigDecimal(millimeters).movePointLeft(3));
        return diePartRepository.save(part).getId();
    }

    /**
     * A Hornady die of the owner in 6.5 Creedmoor, an expander die for any caliber; made the first time it is asked
     * for, one per kind and calibration.
     *
     * @param calibration for a sizing die; null for the other kinds
     */
    public UUID die(UUID owner, DieKind kind, Calibration calibration, boolean bushing) {
        String model = kind + (calibration == null ? "" : " " + calibration) + (bushing ? " Bushing" : "");
        return dieRepository.findByOwnerAndKind(owner, kind).stream()
                .filter(die -> die.getModel().equals(model)).findFirst()
                .orElseGet(() -> {
                    Die die = new Die();
                    die.setOwner(owner);
                    die.setKind(kind);
                    die.setManufacturer(manufacturer("Hornady"));
                    die.setModel(model);
                    die.setCaliber(kind == DieKind.EXPANDER ? null : creedmoor());
                    die.setCalibration(calibration);
                    die.setBushing(bushing);
                    return dieRepository.save(die);
                }).getId();
    }

    public UUID manufacturer(String name) {
        return manufacturerRepository.findByName(name).orElseThrow().getId();
    }

    public UUID caliber(String name) {
        return caliberRepository.findByName(name).orElseThrow().getId();
    }

    public UUID creedmoor() {
        return caliberRepository.findByName("6.5 Creedmoor").orElseThrow().getId();
    }

    /** A casing of this manufacturer in 6.5 Creedmoor. */
    public UUID casing(String manufacturer) {
        return casing(manufacturer, "6.5 Creedmoor");
    }

    /** A casing of this manufacturer in this caliber. */
    public UUID casing(String manufacturer, String caliberName) {
        UUID caliber = caliberRepository.findByName(caliberName).orElseThrow().getId();
        return casingRepository.findByManufacturer(manufacturer(manufacturer)).stream()
                .filter(casing -> casing.getCaliber().equals(caliber))
                .findFirst().orElseThrow().getId();
    }

    /** Lapua Match 6.5 Creedmoor. */
    public UUID casing() {
        return casing("Lapua");
    }

    /** Hornady ELD Match with this weight in grains, e.g. "140" (.264) or "73" (.224). */
    public UUID bullet(String grains) {
        UUID hornady = manufacturer("Hornady");
        BigDecimal weight = WeightUnit.GRAIN.toSi(new BigDecimal(grains));
        return bulletRepository.findByName("ELD Match").stream()
                .filter(bullet -> bullet.getManufacturer().equals(hornady))
                .filter(bullet -> bullet.getWeight().subtract(weight).abs().compareTo(new BigDecimal("0.000001")) < 0)
                .findFirst().orElseThrow().getId();
    }

    /** Hornady ELD Match .264, 140 gr. */
    public UUID bullet() {
        return bullet("140");
    }

    /** Vihtavuori N555. */
    public UUID powder() {
        return powderRepository.findByName("N555").getFirst().getId();
    }

    /** CCI BR-4. */
    public UUID primer() {
        return primerRepository.findByName("BR-4").getFirst().getId();
    }

    public UUID register(String subject) {
        return userService.register(subject, subject).getId();
    }

    public UUID rifle(UUID owner, String name) {
        Rifle rifle = new Rifle();
        rifle.setOwner(owner);
        rifle.setName(name);
        rifle.setManufacturer(manufacturer("Sako"));
        rifle.setCaliber(creedmoor());
        return rifleRepository.save(rifle).getId();
    }

    public UUID casingLot(UUID owner, UUID casing, String lotNumber) {
        CasingLot lot = new CasingLot();
        lot.setOwner(owner);
        lot.setCasing(casing);
        lot.setLotNumber(lotNumber);
        return casingLotRepository.save(lot).getId();
    }

    /**
     * Cases of fired factory ammunition without a casing of the master data: the manufacturer of the ammunition,
     * its caliber and what it is called.
     */
    public UUID factoryLot(UUID owner, String manufacturer, String caliberName, String designation) {
        CasingLot lot = new CasingLot();
        lot.setOwner(owner);
        lot.setFactoryAmmunition(true);
        lot.setManufacturer(manufacturer(manufacturer));
        lot.setCaliber(caliber(caliberName));
        lot.setDesignation(designation);
        return casingLotRepository.save(lot).getId();
    }

    public UUID bulletLot(UUID owner, UUID bullet, String lotNumber) {
        BulletLot lot = new BulletLot();
        lot.setOwner(owner);
        lot.setBullet(bullet);
        lot.setLotNumber(lotNumber);
        return bulletLotRepository.save(lot).getId();
    }

    /**
     * A batch of 100 cases begun on 01.10.2026.
     *
     * @param completed whether the batch is ready for loading
     * @param sizing    how the cases are sized; null for not at all
     * @param firedFrom the rifle the cases were fired from once; null for new cases
     */
    public UUID caseBatch(UUID owner, UUID casingLot, boolean completed, Calibration sizing, UUID firedFrom) {
        ProcessedCase batch = new ProcessedCase();
        batch.setOwner(owner);
        batch.setCasingLot(casingLot);
        batch.setQuantity(100);
        batch.setProcessedOn(LocalDate.of(2026, 10, 1));
        batch.setCompletedOn(completed ? LocalDate.of(2026, 10, 2) : null);
        batch.setTimesFired(firedFrom == null ? 0 : 1);
        batch.setFiredFrom(firedFrom);
        batch.setCaseLength(new BigDecimal("0.04851"));
        batch.setCalibrationMethod(sizing);
        batch.setSizingDie(sizing == null ? null : die(owner, DieKind.SIZING, sizing, false));
        return processedCaseRepository.save(batch).getId();
    }

    public Setup setup(String subject) {
        UUID owner = register(subject);
        UUID rifle = rifle(owner, "TRG " + subject);
        UUID casingLot = casingLot(owner, casing(), "C-" + subject);
        UUID caseBatch = caseBatch(owner, casingLot, true, null, null);
        UUID bulletLot = bulletLot(owner, bullet(), "B-" + subject);
        return new Setup(subject, owner, rifle, casingLot, caseBatch, bulletLot,
                powderLot(owner, "P-" + subject), primerLot(owner, "Z-" + subject));
    }

    /** A lot of N555. */
    public UUID powderLot(UUID owner, String lotNumber) {
        PowderLot lot = new PowderLot();
        lot.setOwner(owner);
        lot.setPowder(powder());
        lot.setLotNumber(lotNumber);
        return powderLotRepository.save(lot).getId();
    }

    /** A lot of BR-4. */
    public UUID primerLot(UUID owner, String lotNumber) {
        PrimerLot lot = new PrimerLot();
        lot.setOwner(owner);
        lot.setPrimer(primer());
        lot.setLotNumber(lotNumber);
        return primerLotRepository.save(lot).getId();
    }

    /**
     * The recipe: this charge of N555 behind the 140 gr ELD Match in a Lapua case with a BR-4, 71.12 mm long,
     * for no rifle in particular.
     *
     * @param grains the powder charge, e.g. "42.5"
     */
    public Load load(Setup setup, String grains) {
        Load load = new Load();
        load.setOwner(setup.owner());
        load.setCasing(casing());
        load.setBullet(bullet());
        load.setPowder(powder());
        load.setPrimer(primer());
        load.setPowderCharge(WeightUnit.GRAIN.toSi(new BigDecimal(grains)));
        load.setOverallLength(new BigDecimal("0.07112"));
        return loadRepository.save(load);
    }

    /** Like {@link #load(Setup, String)}, but made of the case batch and the lots of the setup. */
    public Load loadOfLots(Setup setup, String grains) {
        Load load = load(setup, grains);
        load.setProcessedCase(setup.caseBatch());
        load.setBulletLot(setup.bulletLot());
        load.setPowderLot(setup.powderLot());
        load.setPrimerLot(setup.primerLot());
        return loadRepository.save(load);
    }

    /** 20 cartridges of the load, made of the case batch and the lots of the setup, for its rifle. */
    public CartridgeBatch batch(Setup setup, Load load, LocalDate loadedOn) {
        CartridgeBatch batch = new CartridgeBatch();
        batch.setOwner(setup.owner());
        batch.setLoad(load.getId());
        batch.setProcessedCase(setup.caseBatch());
        batch.setBulletLot(setup.bulletLot());
        batch.setPowderLot(setup.powderLot());
        batch.setPrimerLot(setup.primerLot());
        batch.setQuantity(20);
        batch.setLoadedOn(loadedOn);
        batch.setRifle(setup.rifle());
        return cartridgeBatchRepository.save(batch);
    }
}
