package de.tho.reloading.entity;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * One measurement of the case capacity of a {@link ProcessedCase}, taken in a {@link CaseCapacitySeries}. The
 * capacity of the batch is the median of the measurements of all its series.
 */
@Getter
@Setter
@NoArgsConstructor
public class CaseCapacityMeasurement {

    @Id
    private UUID id;

    // the app_user this row belongs to
    private UUID owner;

    private UUID processedCase;
    // the series it was taken in; one of the processed case
    private UUID series;
    // position within the series, starting at 1
    private Integer number;
    // mass of water the case holds, kilograms
    private BigDecimal waterCapacity;
}
