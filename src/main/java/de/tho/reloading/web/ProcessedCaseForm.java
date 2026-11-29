package de.tho.reloading.web;

import de.tho.reloading.utility.Calibration;
import de.tho.reloading.utility.CaseStep;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import lombok.Getter;
import lombok.Setter;
import org.springframework.format.annotation.DateTimeFormat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Lengths are in millimeters, not in SI units; the inch fields of the form are not sent.
 * The case capacity is a series of measurements in grains of water.
 * A batch is in progress as long as completedOn is empty. The steps hold one entry per {@link CaseStep};
 * a step is done if it has a date.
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

    @NotNull(message = "Bitte das Datum angeben.")
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate processedOn;

    @NotNull(message = "Bitte angeben, wie oft die Hülsen verschossen wurden.")
    @PositiveOrZero(message = "Die Schusszahl darf nicht negativ sein.")
    private Integer timesFired = 0;

    private UUID firedFrom;

    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate completedOn;

    // the cartridge batch whose fired cases make up this batch; only taken for a new batch
    private UUID sourceBatch;

    @Valid
    private List<StepForm> steps = new ArrayList<>();

    @Positive(message = "Die Hülsenlänge muss größer als 0 sein.")
    private BigDecimal caseLength;

    // series of measurements in grains of water, whatever weight unit the user prefers: that is how case capacity
    // is given everywhere. One text field, see NumberSeries; checked in the controller.
    private String waterCapacities;

    private Calibration calibrationMethod;

    private String calibrationDie;

    private String bushing;

    private boolean mandrelUsed;

    @Positive(message = "Der Durchmesser muss größer als 0 sein.")
    private BigDecimal mandrelDiameter;
}
