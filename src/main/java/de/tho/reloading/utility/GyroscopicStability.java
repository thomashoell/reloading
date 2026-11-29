package de.tho.reloading.utility;

/**
 * Gyroscopic stability of a bullet after Don Miller's twist rule ("A New Rule for Estimating Rifling Twist",
 * Precision Shooting, 2005):
 * <pre>
 * s = 30 m / (t² d³ l (1 + l²))
 * </pre>
 * with the mass m in grains, the diameter d in inches, the length l of the bullet in calibers and the twist t in
 * calibers per turn. The 30 stands for 2800 ft/s and a standard atmosphere (15 °C, 1013 hPa); for another
 * velocity v the factor is multiplied by (v / 2800 ft/s)^(1/3).
 * <p>
 * A bullet with s below 1 tumbles. From 1.5 on it is taken as stable; in between it flies, but with more drag
 * than it would have with a faster twist. The rule is an estimate for bullets of one material with a common
 * shape: it reads too low for bullets with a plastic tip, whose tip adds length but hardly any mass.
 * <p>
 * The application stores SI units, so this takes kilograms, meters and meters per second.
 */
public final class GyroscopicStability {

    /** Below this a bullet does not fly point first. */
    public static final double UNSTABLE_BELOW = 1.0;
    /** From this on a bullet is taken as stable. */
    public static final double STABLE_FROM = 1.5;
    /** The velocity Miller's rule is made for: 2800 ft/s in meters per second. */
    public static final double REFERENCE_VELOCITY = 853.44;

    private static final double KILOGRAMS_PER_GRAIN = 0.00006479891;
    private static final double METERS_PER_INCH = 0.0254;

    private GyroscopicStability() {
    }

    /**
     * @param mass     of the bullet in kilograms
     * @param diameter of the bullet in meters
     * @param length   of the bullet in meters
     * @param twist    length of twist of the barrel in meters per turn
     * @return the stability factor at {@link #REFERENCE_VELOCITY} in a standard atmosphere
     */
    public static double miller(double mass, double diameter, double length, double twist) {
        double grains = mass / KILOGRAMS_PER_GRAIN;
        double inches = diameter / METERS_PER_INCH;
        double calibers = length / diameter;
        double twistInCalibers = twist / diameter;
        return 30 * grains
                / (twistInCalibers * twistInCalibers * inches * inches * inches * calibers * (1 + calibers * calibers));
    }

    /**
     * @param velocity muzzle velocity in meters per second
     * @return the stability factor at this velocity in a standard atmosphere
     */
    public static double miller(double mass, double diameter, double length, double twist, double velocity) {
        return miller(mass, diameter, length, twist) * Math.cbrt(velocity / REFERENCE_VELOCITY);
    }
}
