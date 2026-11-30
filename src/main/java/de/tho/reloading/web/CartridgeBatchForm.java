package de.tho.reloading.web;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Getter;
import lombok.Setter;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;
import java.util.UUID;

/** Cartridges loaded with one load. The load is only taken for a new batch. */
@Getter
@Setter
public class CartridgeBatchForm {

    @NotNull(message = "Bitte eine Ladung wählen.")
    private UUID load;

    @NotNull(message = "Bitte eine Hülsencharge wählen.")
    private UUID processedCase;

    @NotNull(message = "Bitte ein Geschoss-Los wählen.")
    private UUID bulletLot;

    @NotNull(message = "Bitte ein Pulver-Los wählen.")
    private UUID powderLot;

    @NotNull(message = "Bitte ein Zündhütchen-Los wählen.")
    private UUID primerLot;

    @NotNull(message = "Bitte die Anzahl angeben.")
    @Positive(message = "Die Anzahl muss größer als 0 sein.")
    private Integer quantity;

    @NotNull(message = "Bitte das Datum angeben.")
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate loadedOn;

    private UUID rifle;
    // the dies the bullets were seated and crimped with; optional
    private UUID seatingDie;
    private UUID crimpDie;
    // the stem of the seating die, if it takes exchangeable ones
    private UUID seatingStem;
}
