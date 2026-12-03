package de.tho.reloading.entity;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Where the ogive of a bullet touches the lands of a rifle, measured on a dummy cartridge: a bullet pushed
 * lightly into the neck of a case with some thread locker, chambered and taken out once the locker has set.
 * Loads of the rifle and the bullet keep at least {@link #minJump} behind that point. Lengths in m; the latest
 * measurement of a rifle and bullet counts, as the throat wears.
 */
@Getter
@Setter
@NoArgsConstructor
public class LandsMeasurement {

    @Id
    private UUID id;

    // the app_user this row belongs to
    private UUID owner;

    private UUID rifle;
    private UUID bullet;
    // the case of the dummy: a new case sits otherwise than one fired in the rifle
    private UUID casingLot;
    // how often the case of the dummy was fired; null if not noted
    private Integer timesFired;
    private LocalDate measuredOn;

    // at the lands, with a bullet comparator
    private BigDecimal baseToOgive;
    // at the lands, optional
    private BigDecimal overallLength;
    // of the case of the dummy, optional
    private BigDecimal caseLength;
    // of the case of the dummy, with a headspace comparator, optional
    private BigDecimal baseToShoulder;
    // of the bullet of the dummy, optional
    private BigDecimal bulletLength;

    // how far a load stays behind the lands at least
    private BigDecimal minJump;
    private String notes;
}
