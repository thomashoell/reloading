package de.tho.reloading.entity;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * One bullet of a {@link BulletLot} that was weighed, measured or both. What a lot weighs and how long its
 * bullets are is the median of its measurements.
 */
@Getter
@Setter
@NoArgsConstructor
public class BulletMeasurement {
    @Id
    private UUID id;
    // the app_user this row belongs to
    private UUID owner;
    private UUID bulletLot;
    // the series it was taken in; one of the bullet lot
    private UUID series;
    // position within the series, starting at 1
    private Integer number;
    // kilograms; null if this bullet was not weighed
    private BigDecimal weight;
    // meters; null if this bullet was not measured
    private BigDecimal length;
}
