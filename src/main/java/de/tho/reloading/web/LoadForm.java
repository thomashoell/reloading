package de.tho.reloading.web;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * The recipe of a load. Not in SI units: lengths are in millimeters (the inch fields of the form are not sent),
 * the powder charge is in the weight unit of the user.
 */
@Getter
@Setter
public class LoadForm implements RecipeChecks.Lots {

    // not stored: the caliber of a load is the one of its cases. Optional: chosen first it narrows the case
    // batches and bullet lots down to those that fit, otherwise it follows from the case batch
    private UUID caliber;

    @NotNull(message = "Bitte eine Hülsencharge wählen.")
    private UUID processedCase;

    @NotNull(message = "Bitte ein Geschoss-Los wählen.")
    private UUID bulletLot;

    @NotNull(message = "Bitte ein Pulver-Los wählen.")
    private UUID powderLot;

    @NotNull(message = "Bitte ein Zündhütchen-Los wählen.")
    private UUID primerLot;

    @NotNull(message = "Bitte die Pulverladung angeben.")
    @Positive(message = "Die Pulverladung muss größer als 0 sein.")
    private BigDecimal powderCharge;

    @NotNull(message = "Bitte die Patronenlänge angeben.")
    @Positive(message = "Die Patronenlänge muss größer als 0 sein.")
    private BigDecimal overallLength;

    @Positive(message = "Das Maß muss größer als 0 sein.")
    private BigDecimal baseToOgive;

    private UUID rifle;
}
