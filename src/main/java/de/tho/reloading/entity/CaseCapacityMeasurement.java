package de.tho.reloading.entity;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * One measurement of the case capacity of a {@link ProcessedCase}. The capacity of the batch is the median
 * of its measurements.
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
    // position within the series, starting at 1
    private Integer number;
    // mass of water the case holds, kilograms
    private BigDecimal waterCapacity;
}
