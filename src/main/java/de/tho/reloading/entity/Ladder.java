package de.tho.reloading.entity;

import de.tho.reloading.utility.LadderVariable;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * A ladder (Ladeleiter): cartridges of one recipe in steps that differ in one thing only, see
 * {@link LadderVariable}, to find the step that shoots best. This is what all steps share; each step is a
 * {@link Load} and a {@link CartridgeBatch} that point back to the ladder.
 * <p>
 * For a ladder of powder charges the charge comes from the steps and is null here. For a ladder of seating
 * depths the base to ogive of each step comes from the step, and its overall length moves by as much as the base
 * to ogive moves away from the one stored here.
 * Measures are stored in SI base units (m, kg).
 */
@Getter
@Setter
@NoArgsConstructor
public class Ladder implements Recipe {

    @Id
    private UUID id;

    // the app_user this row belongs to
    private UUID owner;

    private LadderVariable variable;

    // master data
    private UUID casing;
    private UUID bullet;
    private UUID powder;
    private UUID primer;
    // user data: what all steps are made of; all null for a ladder from before, which only names products
    private UUID processedCase;
    private UUID bulletLot;
    private UUID powderLot;
    private UUID primerLot;
    // kilograms; null for a ladder of powder charges
    private BigDecimal powderCharge;
    // meters
    private BigDecimal overallLength;
    // meters; required for a ladder of seating depths
    private BigDecimal baseToOgive;
    // rifle the ladder is shot with; optional
    private UUID rifle;
}
