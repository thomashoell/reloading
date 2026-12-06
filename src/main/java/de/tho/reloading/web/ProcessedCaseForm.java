package de.tho.reloading.web;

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
 * The steps hold one entry per {@link CaseStep}; a step is done if it has a date. When the batch was begun and
 * when it was completed are not typed in: it is begun on the day of its earliest step, and completed when
 * {@code complete} is sent, see {@link ProcessedCaseController}.
 * Rules that span several fields (rifle if fired, bushing and mandrel with their dies, length if
 * completed) are checked in {@link ProcessedCaseController}.
 */
@Getter
@Setter
public class ProcessedCaseForm {

    @NotNull(message = "Bitte ein Hülsen-Los wählen.")
    private UUID casingLot;

    /** optional, not everyone counts the cases */
    @Positive(message = "Die Anzahl muss größer als 0 sein.")
    private Integer quantity;

    @NotNull(message = "Bitte angeben, wie oft die Hülsen verschossen wurden.")
    @PositiveOrZero(message = "Die Schusszahl darf nicht negativ sein.")
    private Integer timesFired = 0;

    private UUID firedFrom;

    // the button "Speichern und fertig melden": the batch is completed
    private boolean complete;

    // the day it is or was completed, also typed in later; null for today when it is completed now
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate completedOn;

    // the cartridge batches whose fired cases make up this batch; only taken for a new batch, later they are
    // linked and unlinked one by one
    private List<UUID> sourceBatches = new ArrayList<>();

    @Valid
    private List<StepForm> steps = new ArrayList<>();

    @Positive(message = "Die Hülsenlänge muss größer als 0 sein.")
    private BigDecimal caseLength;

    // series of measurements in grains of water, whatever weight unit the user prefers: that is how case capacity
    // is given everywhere. One text field, see NumberSeries; checked in the controller.
    private String waterCapacities;

    // the calibration method of the batch comes from the sizing die
    private UUID sizingDie;

    // the bushing of a sizing die that takes bushings, see DiePart
    private UUID bushing;

    // with an expander die the necks were expanded with a mandrel, which is required then
    private UUID expanderDie;

    private UUID mandrel;
}
