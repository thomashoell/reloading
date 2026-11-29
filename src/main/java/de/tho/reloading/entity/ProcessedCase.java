package de.tho.reloading.entity;

import de.tho.reloading.utility.Calibration;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.ReadOnlyProperty;
import org.springframework.data.relational.core.mapping.Column;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A batch of cases of one lot that are prepared the same way. The batch is in progress until it is completed;
 * the working steps done so far are {@link ProcessedCaseStep}s. Only completed batches are loaded.
 * Measures are stored in SI base units (m, kg, s, K); conversion to grains, inches etc. is a concern of the UI.
 */
@Getter
@Setter
@NoArgsConstructor
public class ProcessedCase {

    @Id
    private UUID id;

    // the app_user this row belongs to
    private UUID owner;

    // the short code printed on the slip, see ShortCode; made by the database when the row is inserted and never
    // written by the application, so it is null on an object that was just saved and not read again
    @ReadOnlyProperty
    private String code;

    private UUID casingLot;
    private Integer quantity;
    // the day the work on the batch began
    private LocalDate processedOn;
    // the day the batch was ready for loading; null while it is in progress
    private LocalDate completedOn;
    // the cartridge batch whose fired cases make up this batch, if any
    private UUID sourceBatch;
    // how often the cases of this batch have been fired so far
    private Integer timesFired;
    // rifle the cases were last fired from; required if timesFired > 0
    private UUID firedFrom;
    // follows the step TRIM
    @Column("is_trimmed")
    private Boolean trimmed;
    // meters; required once the batch is completed
    private BigDecimal caseLength;
    // case capacity as the mass of water the case holds ("grains of water"), kilograms; optional
    // the median of the CaseCapacityMeasurements of the batch, kept here so lists need not calculate it
    private BigDecimal waterCapacity;
    private Calibration calibrationMethod;
    private String calibrationDie;
    private String bushing;
    private Boolean mandrelUsed;
    // meters
    private BigDecimal mandrelDiameter;
}
