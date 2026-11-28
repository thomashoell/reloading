package de.tho.reloading.entity;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A string of shots of one {@link Load} from one rifle whose muzzle velocities were measured; the single
 * velocities are {@link Shot}s. Mean, standard deviation and extreme spread are calculated from the shots.
 * Measures are stored in SI base units (m, kg, s, K); conversion is a concern of the UI.
 */
@Getter
@Setter
@NoArgsConstructor
public class VelocitySeries {

    @Id
    private UUID id;

    // the app_user this row belongs to
    private UUID owner;

    private UUID load;
    private UUID rifle;
    // the cartridges that were shot; optional
    private UUID cartridgeBatch;
    private LocalDate measuredOn;
    // ambient temperature, kelvin; optional
    private BigDecimal temperature;
    private String notes;
    // the following four are calculated from the shots
    private Integer shotCount;
    // meters per second
    private BigDecimal velocityMean;
    // standard deviation, meters per second
    private BigDecimal velocitySd;
    // extreme spread, meters per second
    private BigDecimal velocityEs;
}
