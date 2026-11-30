package de.tho.reloading.entity;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;

import java.util.UUID;

@Getter
@Setter
@NoArgsConstructor
public class CasingLot implements Lot {

    @Id
    private UUID id;

    // the app_user this row belongs to
    private UUID owner;

    private UUID casing;
    // null for cases of factory ammunition and for cases whose lot number is not known
    private String lotNumber;
    // the cases come from factory ammunition the user fired: no lot number, fired once before the first reload
    private boolean factoryAmmunition;
    // required if the lot number is not known and the cases are not from factory ammunition
    private String notes;
    // used up: no more changes, not offered any more, see Lot
    private boolean usedUp;
    // how many came in the package; optional
    private Integer packageQuantity;

    /** What to call the lot: its lot number, or what it is instead, with the notes that tell such lots apart. */
    public String describe() {
        if (lotNumber != null) {
            return lotNumber;
        }
        String name = factoryAmmunition ? "Werksmunition" : "Losnummer unbekannt";
        return notes == null ? name : name + " – " + notes;
    }
}
