package de.tho.reloading.entity;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * One shot of a {@link VelocitySeries}, typed in or imported from a chronograph.
 * Measures are stored in SI base units (m, kg, s, K); conversion is a concern of the UI.
 */
@Getter
@Setter
@NoArgsConstructor
public class Shot {

    @Id
    private UUID id;

    // the app_user this row belongs to
    private UUID owner;

    private UUID velocitySeries;
    // position within the string of shots, starting at 1
    private Integer number;
    // meters per second
    private BigDecimal velocity;
}
