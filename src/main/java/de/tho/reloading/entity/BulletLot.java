package de.tho.reloading.entity;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;

import java.util.UUID;

@Getter
@Setter
@NoArgsConstructor
public class BulletLot implements Lot {

    @Id
    private UUID id;

    // the app_user this row belongs to
    private UUID owner;

    private UUID bullet;
    // null if the lot number is not known
    private String lotNumber;
    // required if the lot number is not known
    private String notes;
    // used up: no more changes, not offered any more, see Lot
    private boolean usedUp;
    // how many came in the package; optional
    private Integer packageQuantity;

    /** What to call the lot: its lot number, or the notes that stand in for it. */
    public String describe() {
        return lotNumber != null ? lotNumber : "Losnummer unbekannt – " + notes;
    }
}
