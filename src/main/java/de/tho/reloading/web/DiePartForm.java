package de.tho.reloading.web;

import de.tho.reloading.utility.DiePartKind;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.UUID;

/** A bushing or a mandrel. The diameter is in millimeters (the inch field of the form is not sent). */
@Getter
@Setter
public class DiePartForm {

    @NotNull(message = "Bitte die Art wählen.")
    private DiePartKind kind;

    // null if unknown ("-- ohne --")
    private UUID manufacturer;

    @NotNull(message = "Bitte den Durchmesser angeben.")
    @Positive(message = "Der Durchmesser muss größer als 0 sein.")
    private BigDecimal diameter;

    private String name;
}
