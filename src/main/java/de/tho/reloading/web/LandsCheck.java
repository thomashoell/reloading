package de.tho.reloading.web;

import de.tho.reloading.entity.LandsMeasurement;
import de.tho.reloading.entity.Load;
import de.tho.reloading.entity.ProcessedCase;
import de.tho.reloading.repository.CasingLotRepository;
import de.tho.reloading.repository.LandsMeasurementRepository;
import de.tho.reloading.repository.ProcessedCaseRepository;
import de.tho.reloading.utility.DateFormats;
import de.tho.reloading.utility.LengthUnit;
import de.tho.reloading.utility.Measures;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * How far the bullet of a load sits behind the lands of its rifle (the jump), by the latest
 * {@link LandsMeasurement} of the rifle and the bullet: by the length to the ogive (CBTO) if the load has one,
 * otherwise, less exact, by the overall length. A load closer than the minimum jump of the measurement gets a
 * warning; nothing keeps it from being saved.
 */
@Component
public class LandsCheck {

    // in the format of the user, see DateFormats
    private static final DateFormats.Formatter DATE = DateFormats.DATE;
    /** Monolithic bullets shoot best 1 to 2 mm behind the lands. */
    public static final BigDecimal BEST_FROM = new BigDecimal("0.001");
    public static final BigDecimal BEST_TO = new BigDecimal("0.002");

    /**
     * The jump of a load.
     *
     * @param jump            how far behind the lands, in m; negative if the bullet is pressed into them; null if the
     *                        load has no length to compare
     * @param byOverallLength whether it was told by the overall length, as the load has no CBTO
     * @param hints           why the result may be off, e.g. the dummy had other cases
     */
    public record Result(UUID measurement, LocalDate measuredOn, BigDecimal jump, BigDecimal minJump,
                         BigDecimal limit, boolean byOverallLength, List<String> hints) {

        /** Whether the bullet is pressed into the lands. */
        public boolean jammed() {
            return jump != null && jump.signum() < 0;
        }

        /** Whether the load keeps less than the minimum jump, or is pressed into the lands. */
        public boolean tooClose() {
            return jump != null && jump.compareTo(minJump) < 0;
        }

        /** "danger", "warning" or "secondary", for the colour of an alert. */
        public String level() {
            return jammed() ? "danger" : tooClose() ? "warning" : "secondary";
        }

        /** e.g. "Achtung: nur 0,80 mm Abstand zu den Feldern, mindestens 1,20 mm (CBTO höchstens 56,30 mm)." */
        public String message() {
            String measured = " Feldkontakt gemessen am " + DATE.format(measuredOn) + ".";
            String length = byOverallLength ? "Patronenlänge" : "CBTO";
            if (jump == null) {
                return "Für den Abstand zu den Feldern fehlt die CBTO der Ladung." + measured;
            }
            String bound = " (" + length + " höchstens " + mm(limit) + ")";
            if (jammed()) {
                return "Achtung: Das Geschoss sitzt " + mm(jump.negate()) + " in den Feldern. Mindestens "
                        + mm(minJump) + " Abstand halten" + bound + "." + measured;
            }
            if (tooClose()) {
                return "Achtung: nur " + mm(jump) + " Abstand zu den Feldern, mindestens " + mm(minJump) + bound + "."
                        + measured;
            }
            return mm(jump) + " Abstand zu den Feldern" + bound + "." + measured;
        }

        /** "1.45 mm" */
        public String jumpText() {
            return jump == null ? "" : mm(jump);
        }
    }

    private final LandsMeasurementRepository measurements;
    private final CasingLotRepository casingLots;
    private final ProcessedCaseRepository processedCases;
    private final CasingProducts casingProducts;

    public LandsCheck(LandsMeasurementRepository measurements, CasingLotRepository casingLots,
                      ProcessedCaseRepository processedCases, CasingProducts casingProducts) {
        this.measurements = measurements;
        this.casingLots = casingLots;
        this.processedCases = processedCases;
        this.casingProducts = casingProducts;
    }

    /** The jump of a load (or a step of a ladder); null if it has no rifle or nothing was measured for it. */
    public Result check(Load load) {
        ProcessedCase cases = load.getProcessedCase() == null ? null
                : processedCases.findById(load.getProcessedCase()).orElse(null);
        return check(load.getOwner(), load.getRifle(), load.getBullet(), casingProducts.of(load),
                cases == null ? null : cases.getTimesFired(), load.getBaseToOgive(), load.getOverallLength());
    }

    /**
     * The jump of cartridges of these lengths; null if there is no rifle or nothing was measured for rifle and
     * bullet.
     *
     * @param cases      what the cases are; null if not known
     * @param timesFired how often the cases were fired; null if not known
     */
    public Result check(UUID owner, UUID rifle, UUID bullet, CasingProducts.Product cases, Integer timesFired,
                        BigDecimal baseToOgive, BigDecimal overallLength) {
        if (rifle == null || bullet == null) {
            return null;
        }
        List<LandsMeasurement> found = measurements.findByOwnerAndRifleAndBulletOrderByMeasuredOnDescIdDesc(owner,
                rifle, bullet);
        if (found.isEmpty()) {
            return null;
        }
        List<String> hints = new ArrayList<>();
        // the latest with the same cases, otherwise the latest
        LandsMeasurement measurement = found.stream()
                .filter(candidate -> cases != null && cases.equals(productOf(candidate)))
                .findFirst().orElse(null);
        if (measurement == null) {
            measurement = found.getFirst();
            if (cases != null) {
                hints.add("Gemessen mit anderen Hülsen (" + casingProducts.describe(productOf(measurement))
                        + "). Genauer wird es mit einer Messung mit diesen Hülsen.");
            }
        }
        if (measurement.getTimesFired() != null && timesFired != null
                && (measurement.getTimesFired() == 0) != (timesFired == 0)) {
            hints.add(measurement.getTimesFired() == 0
                    ? "Gemessen mit einer neuen Hülse, die Ladung hat schon verschossene: Das Geschoss kann anders sitzen."
                    : "Gemessen mit einer verschossenen Hülse, die Ladung hat neue: Das Geschoss kann anders sitzen.");
        }
        BigDecimal jump = null;
        BigDecimal limit = null;
        boolean byOverallLength = false;
        if (baseToOgive != null) {
            jump = measurement.getBaseToOgive().subtract(baseToOgive);
            limit = measurement.getBaseToOgive().subtract(measurement.getMinJump());
        } else if (overallLength != null && measurement.getOverallLength() != null) {
            jump = measurement.getOverallLength().subtract(overallLength);
            limit = measurement.getOverallLength().subtract(measurement.getMinJump());
            byOverallLength = true;
            hints.add("Über die Patronenlänge verglichen, weil die Ladung keine CBTO hat. Geschossspitzen streuen, "
                    + "das ist ungenauer.");
        }
        return new Result(measurement.getId(), measurement.getMeasuredOn(), jump, measurement.getMinJump(), limit,
                byOverallLength, hints);
    }

    private CasingProducts.Product productOf(LandsMeasurement measurement) {
        return casingLots.findById(measurement.getCasingLot()).map(casingProducts::of).orElse(null);
    }

    /** "1.45 mm" */
    static String mm(BigDecimal si) {
        return Measures.length(si, LengthUnit.MILLIMETER) + " " + LengthUnit.MILLIMETER.getSymbol();
    }
}
