package de.tho.reloading.entity;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;

import java.math.BigDecimal;
import java.util.UUID;

@Getter
@Setter
@NoArgsConstructor
public class PowderLot implements Lot {

    @Id
    private UUID id;

    // the app_user this row belongs to
    private UUID owner;

    private UUID powder;
    // used up: no more changes, not offered any more, see Lot
    private boolean usedUp;
    // kilograms in the package; optional
    private BigDecimal packageWeight;
    private String lotNumber;
}
