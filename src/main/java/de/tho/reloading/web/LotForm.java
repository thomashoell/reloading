package de.tho.reloading.web;

import jakarta.validation.constraints.Positive;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Form of a lot of any component: the product it is a lot of, and the lot number.
 * Casing and bullet lots can do without a lot number, see {@link Kind}; powder and primer lots always have one.
 */
@Getter
@Setter
public class LotForm {

    /** Why a casing lot has a lot number or not. */
    public enum Kind {
        /** the lot number is on the box */
        KNOWN,
        /** casing lots only: cases of factory ammunition the user fired; no lot number */
        FACTORY_AMMUNITION,
        /** the lot number is not known; the notes say what the lot is */
        UNKNOWN
    }

    // required, but for a casing lot of factory ammunition that names manufacturer and caliber instead
    private UUID product;

    // casing lots of factory ammunition without a casing: manufacturer of the ammunition, caliber and what the
    // ammunition is called (optional)
    private UUID manufacturer;

    private UUID caliber;

    private String designation;

    private String lotNumber;

    private Kind kind = Kind.KNOWN;

    private String notes;

    // the size of the package: grams for powder, a count for the rest; optional
    @Positive(message = "Die Gebindegröße muss größer als 0 sein.")
    private BigDecimal packageSize;
}
