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
public class LoadForm implements RecipeChecks.Products {

    // not stored: the caliber of a load is the one of its casing. It is chosen first and decides which casings
    // and bullets fit
    @NotNull(message = "Bitte ein Kaliber wählen.")
    private UUID caliber;

    @NotNull(message = "Bitte eine Hülse wählen.")
    private UUID casing;

    @NotNull(message = "Bitte ein Geschoss wählen.")
    private UUID bullet;

    @NotNull(message = "Bitte ein Pulver wählen.")
    private UUID powder;

    @NotNull(message = "Bitte ein Zündhütchen wählen.")
    private UUID primer;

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
