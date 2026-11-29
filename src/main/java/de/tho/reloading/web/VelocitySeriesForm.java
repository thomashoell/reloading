package de.tho.reloading.web;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;
import org.springframework.format.annotation.DateTimeFormat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A string of shots of one cartridge batch whose velocities were measured; the load is the one of the batch. The velocities are one text field in meters per second,
 * see NumberSeries; they are checked in the controller. The temperature is in degrees Celsius.
 */
@Getter
@Setter
public class VelocitySeriesForm {

    @NotNull(message = "Bitte eine Waffe wählen.")
    private UUID rifle;

    @NotNull(message = "Bitte eine Patronencharge wählen.")
    private UUID cartridgeBatch;

    @NotNull(message = "Bitte das Datum angeben.")
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate measuredOn;

    private String velocities;

    @DecimalMin(value = "-273.15", inclusive = false, message = "Die Temperatur muss über −273,15 °C liegen.")
    private BigDecimal temperature;

    @Size(max = 2000, message = "Der Kommentar darf höchstens 2000 Zeichen lang sein.")
    private String notes;
}
