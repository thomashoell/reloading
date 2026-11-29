package de.tho.reloading.web;

import lombok.Getter;
import lombok.Setter;

/**
 * The measurements of a bullet lot: two series typed into text fields, see
 * {@link de.tho.reloading.utility.NumberSeries}. Weights in the weight unit of the user, lengths in their
 * length unit.
 */
@Getter
@Setter
public class BulletMeasurementForm {

    private String weights;

    private String lengths;
}
