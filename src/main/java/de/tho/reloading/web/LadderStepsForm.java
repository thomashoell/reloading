package de.tho.reloading.web;

import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;
import java.util.UUID;

/**
 * The steps of a ladder and how their cartridges were made; what they are made of is the recipe of the ladder. The steps come as two columns of text, one line
 * per step (see static/js/series-grid.js): the value of the step in the unit of the form (the weight unit of the
 * user for powder charges, millimeters for seating depths) and the number of cartridges. A single number of
 * cartridges stands for all steps.
 */
@Getter
@Setter
public class LadderStepsForm {

    @NotNull(message = "Bitte das Datum angeben.")
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate loadedOn;
    private String values;
    private String quantities;
    // the dies the bullets were seated and crimped with; optional
    private UUID seatingDie;
    private UUID crimpDie;
    // the stem of the seating die, if it takes exchangeable ones
    private UUID seatingStem;
}
