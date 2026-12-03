package de.tho.reloading.web;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import lombok.Getter;
import lombok.Setter;
import org.springframework.format.annotation.DateTimeFormat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** A measurement of the lands. Lengths are in millimeters, not in SI units; the inch fields are not sent. */
@Getter
@Setter
public class LandsMeasurementForm {

    @NotNull(message = "Bitte eine Waffe wählen.")
    private UUID rifle;

    @NotNull(message = "Bitte ein Geschoss wählen.")
    private UUID bullet;

    @NotNull(message = "Bitte das Hülsen-Los der Messpatrone wählen.")
    private UUID casingLot;

    @PositiveOrZero(message = "Wie oft verschossen: 0 für eine neue Hülse.")
    private Integer timesFired;

    @NotNull(message = "Bitte das Datum der Messung angeben.")
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate measuredOn;

    @NotNull(message = "Bitte die CBTO am Feldkontakt angeben.")
    @Positive(message = "Die CBTO muss größer als 0 sein.")
    private BigDecimal baseToOgive;

    @Positive(message = "Die Patronenlänge muss größer als 0 sein.")
    private BigDecimal overallLength;

    @Positive(message = "Die Hülsenlänge muss größer als 0 sein.")
    private BigDecimal caseLength;

    @Positive(message = "Das Maß Boden bis Schulter muss größer als 0 sein.")
    private BigDecimal baseToShoulder;

    @Positive(message = "Die Geschosslänge muss größer als 0 sein.")
    private BigDecimal bulletLength;

    @NotNull(message = "Bitte den Mindestabstand angeben, 0 für keinen.")
    @PositiveOrZero(message = "Der Mindestabstand ist 0 oder mehr.")
    private BigDecimal minJump = new BigDecimal("1.2");

    private String notes;
}
