package de.tho.reloading.web;

import de.tho.reloading.utility.CaseStep;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Lengths are in millimeters, not in SI units; the inch fields of the form are not sent.
 * The case capacity is a series of measurements in grains of water.
 * The steps hold one entry per {@link CaseStep}; a step is done if it has a date. When the batch was begun and
 * when it was completed are not typed in: it is begun on the day of its earliest step, and completed when
 * {@code complete} is sent, see {@link ProcessedCaseController}.
 * Rules that span several fields (rifle if fired, die if sized, diameter if a mandrel was used, length if
 * completed) are checked in {@link ProcessedCaseController}.
 */
@Getter
@Setter
public class ProcessedCaseForm {

    @NotNull(message = "Bitte ein Hülsen-Los wählen.")
    private UUID casingLot;

    @NotNull(message = "Bitte die Anzahl angeben.")
    @Positive(message = "Die Anzahl muss größer als 0 sein.")
    private Integer quantity;

    @NotNull(message = "Bitte angeben, wie oft die Hülsen verschossen wurden.")
    @PositiveOrZero(message = "Die Schusszahl darf nicht negativ sein.")
    private Integer timesFired = 0;

    private UUID firedFrom;

    // the button "Speichern und fertig melden": the batch is completed today
    private boolean complete;

    // the cartridge batch whose fired cases make up this batch; only taken for a new batch
    private UUID sourceBatch;

    @Valid
    private List<StepForm> steps = new ArrayList<>();

    @Positive(message = "Die Hülsenlänge muss größer als 0 sein.")
    private BigDecimal caseLength;

    // series of measurements in grains of water, whatever weight unit the user prefers: that is how case capacity
    // is given everywhere. One text field, see NumberSeries; checked in the controller.
    private String waterCapacities;

    // the calibration method of the batch comes from the sizing die
    private UUID sizingDie;

    private String bushing;

    // with an expander die the necks were expanded with a mandrel, whose diameter is required then
    private UUID expanderDie;

    @Positive(message = "Der Durchmesser muss größer als 0 sein.")
    private BigDecimal mandrelDiameter;
}
