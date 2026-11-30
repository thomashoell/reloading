package de.tho.reloading.entity;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;

import java.time.LocalDate;
import java.util.UUID;

/**
 * One series of measurements: what was measured on one day. The figures of the whole are the median over the
 * measurements of all its series.
 */
@Getter
@Setter
@NoArgsConstructor
public class BulletMeasurementSeries {
    @Id
    private UUID id;
    // the app_user this row belongs to
    private UUID owner;
    private UUID bulletLot;
    private LocalDate createdOn;
}
