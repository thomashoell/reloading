package de.tho.reloading.entity;

import de.tho.reloading.utility.Calibration;
import de.tho.reloading.utility.DieKind;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;

import java.util.UUID;

/**
 * A die (Matrize) the user owns. Its kind decides where it is chosen, see {@link DieKind}. A sizing die says how
 * it sizes, which is the calibration method of a case batch sized with it, and whether it takes bushings.
 */
@Getter
@Setter
@NoArgsConstructor
public class Die {

    @Id
    private UUID id;

    // the app_user this row belongs to
    private UUID owner;

    private DieKind kind;
    private UUID manufacturer;
    // as the manufacturer calls it, e.g. "Type S Full Length Bushing"
    private String model;
    // null only for an expander die, whose body takes mandrels for many calibers
    private UUID caliber;
    // sizing dies only
    private Calibration calibration;
    // sizing dies only: whether the neck is sized by an exchangeable bushing
    private boolean bushing;
    // seating dies only: whether it takes exchangeable stems, see SeatingStem
    private boolean interchangeableStem;
}
