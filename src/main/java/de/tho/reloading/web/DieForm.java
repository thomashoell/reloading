package de.tho.reloading.web;

import de.tho.reloading.utility.Calibration;
import de.tho.reloading.utility.DieKind;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

import java.util.UUID;

/** A die. Which fields count depends on its kind, see DieController. */
@Getter
@Setter
public class DieForm {

    @NotNull(message = "Bitte die Art wählen.")
    private DieKind kind;

    @NotNull(message = "Bitte einen Hersteller wählen.")
    private UUID manufacturer;

    @NotBlank(message = "Bitte die Bezeichnung angeben.")
    private String model;

    private UUID caliber;

    // sizing dies only
    private Calibration calibration;

    // sizing dies only
    private boolean bushing;

    // seating dies only
    private boolean interchangeableStem;
}
