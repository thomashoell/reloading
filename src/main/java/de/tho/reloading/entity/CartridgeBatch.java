package de.tho.reloading.entity;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.ReadOnlyProperty;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Cartridges loaded in one go with one {@link Load}: which case batch and which lots of bullet, powder and primer
 * went into them, how many and when.
 */
@Getter
@Setter
@NoArgsConstructor
public class CartridgeBatch {

    @Id
    private UUID id;

    // the app_user this row belongs to
    private UUID owner;

    // the short code printed on the slip, see ShortCode; made by the database when the row is inserted and never
    // written by the application, so it is null on an object that was just saved and not read again
    @ReadOnlyProperty
    private String code;

    // the recipe; fixed once the batch exists
    private UUID load;
    private UUID processedCase;
    private UUID bulletLot;
    private UUID powderLot;
    private UUID primerLot;
    private Integer quantity;
    private LocalDate loadedOn;
    // rifle the cartridges are for; fixed by the cases if they are sized for one rifle
    private UUID rifle;
    // the ladder this batch is a step of; null for a batch of its own
    private UUID ladder;
    // the dies the bullets were seated and crimped with; optional
    private UUID seatingDie;
    private UUID crimpDie;
    // the stem of the seating die, if it takes exchangeable ones
    private UUID seatingStem;
}
