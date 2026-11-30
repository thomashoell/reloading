package de.tho.reloading.web;

import de.tho.reloading.utility.LadderVariable;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * The recipe of a ladder: what all its steps share. Not in SI units: lengths are in millimeters, the powder
 * charge is in the weight unit of the user. Which of charge and base to ogive is needed depends on what the steps
 * differ in, see LadderController.
 */
@Getter
@Setter
public class LadderForm implements RecipeChecks.Products {

    // not stored, see LoadForm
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
    @NotNull(message = "Bitte wählen, worin sich die Stufen unterscheiden.")
    private LadderVariable variable = LadderVariable.POWDER_CHARGE;
    @Positive(message = "Die Pulverladung muss größer als 0 sein.")
    private BigDecimal powderCharge;
    @NotNull(message = "Bitte die Patronenlänge angeben.")
    @Positive(message = "Die Patronenlänge muss größer als 0 sein.")
    private BigDecimal overallLength;
    @Positive(message = "Das Maß muss größer als 0 sein.")
    private BigDecimal baseToOgive;
    private UUID rifle;
}
