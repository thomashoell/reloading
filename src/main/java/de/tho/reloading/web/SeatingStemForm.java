package de.tho.reloading.web;

import jakarta.validation.constraints.NotBlank;
import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** A seating stem: the bullets come as several values of one parameter; empty ones are dropped. */
@Getter
@Setter
public class SeatingStemForm {

    // null if unknown ("-- ohne --")
    private UUID manufacturer;

    @NotBlank(message = "Bitte den Code des Stempels angeben.")
    private String code;

    private List<UUID> bullets = new ArrayList<>();
}
