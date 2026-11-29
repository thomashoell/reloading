package de.tho.reloading.web;

import de.tho.reloading.entity.Rifle;
import de.tho.reloading.utility.GyroscopicStability;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The gyroscopic stability of a load in its rifle (see {@link GyroscopicStability}), ready for the template:
 * the factor, what it means and where the marker sits on a scale from 0 to 3. The scale is drawn
 * {@link #SCALE_WIDTH} wide and starts at {@link #SCALE_LEFT}; a factor beyond its end sits at the end.
 * <p>
 * The factor needs the length of the bullet and the twist of the rifle. Without them there is no factor, but
 * the list of what is missing. Weight and length of the bullet are what was measured in its lots, where there
 * are measurements, and the master data otherwise; the caller decides and says so in {@code bullet}.
 *
 * @param value   the factor with two decimal places; null if something is missing
 * @param level   "unstable", "marginal" or "stable" (also the CSS class of the verdict); null if something is missing
 * @param verdict what the factor means, in a sentence
 * @param basis   the velocity the factor is calculated for and where it comes from
 * @param bullet  weight and length of the bullet the factor is calculated for and where they come from
 * @param marker  position of the marker in the drawing
 * @param missing what has to be known before there is a factor; empty if there is one
 */
public record StabilityGauge(String value, String level, String verdict, String basis, String bullet, double marker,
                             List<String> missing) {

    public static final int SCALE_LEFT = 10;
    public static final int SCALE_WIDTH = 300;
    private static final double SCALE_END = 3.0;

    /**
     * @param weight   of the bullet in kilograms
     * @param diameter of the bullet in meters
     * @param length   of the bullet in meters; null if it is not known
     * @param bullet   what to say about weight and length
     * @param rifle    the rifle of the load; null if it has none
     * @param velocity median of all shots of the load in meters per second; null if there are none
     * @param shots    number of shots the median is made of
     */
    public static StabilityGauge of(BigDecimal weight, BigDecimal diameter, BigDecimal length, String bullet,
                                    Rifle rifle, BigDecimal velocity, int shots) {
        List<String> missing = new ArrayList<>();
        if (length == null) {
            missing.add("die Länge des Geschosses: am Geschoss-Los Messwerte eintragen");
        }
        if (rifle == null) {
            missing.add("eine Waffe an dieser Ladung");
        } else if (rifle.getLengthOfTwist() == null) {
            missing.add("die Dralllänge der Waffe");
        }
        if (!missing.isEmpty()) {
            return new StabilityGauge(null, null, null, null, bullet, 0, List.copyOf(missing));
        }
        double twist = rifle.getLengthOfTwist().doubleValue();
        double factor = velocity == null
                ? GyroscopicStability.miller(weight.doubleValue(), diameter.doubleValue(), length.doubleValue(), twist)
                : GyroscopicStability.miller(weight.doubleValue(), diameter.doubleValue(), length.doubleValue(), twist,
                        velocity.doubleValue());
        String basis = velocity == null
                ? String.format(Locale.ROOT, "bei %.0f m/s, dem Richtwert der Formel – noch keine Messreihe",
                        GyroscopicStability.REFERENCE_VELOCITY)
                : "bei " + velocity.setScale(0, RoundingMode.HALF_UP).toPlainString() + " m/s, dem Median aus "
                        + shots + (shots == 1 ? " Schuss" : " Schüssen");
        double marker = SCALE_LEFT + Math.min(factor, SCALE_END) / SCALE_END * SCALE_WIDTH;
        String level;
        String verdict;
        if (factor < GyroscopicStability.UNSTABLE_BELOW) {
            level = "unstable";
            verdict = "Instabil: Der Drall ist zu langsam für dieses Geschoss.";
        } else if (factor < GyroscopicStability.STABLE_FROM) {
            level = "marginal";
            verdict = "Grenzwertig: Das Geschoss fliegt, ein schnellerer Drall würde es besser stabilisieren.";
        } else {
            level = "stable";
            verdict = "Stabil: Der Drall reicht für dieses Geschoss.";
        }
        return new StabilityGauge(String.format(Locale.ROOT, "%.2f", factor), level, verdict, basis, bullet, marker,
                List.of());
    }
}
