package de.tho.reloading.entity;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;

import java.util.UUID;

@Getter
@Setter
@NoArgsConstructor
public class PrimerLot implements Lot {

    @Id
    private UUID id;

    // the app_user this row belongs to
    private UUID owner;

    private UUID primer;
    // used up: no more changes, not offered any more, see Lot
    private boolean usedUp;
    // how many came in the package; optional
    private Integer packageQuantity;
    private String lotNumber;
}
