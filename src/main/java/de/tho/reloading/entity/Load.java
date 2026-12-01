package de.tho.reloading.entity;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * A load is a recipe: which components go into a cartridge and how. It is made of a case batch and lots of
 * bullet, powder and primer, and names their products as well; loads from before name products only. The
 * cartridges actually loaded with it are {@link CartridgeBatch}es, made of its lots; what it does is measured in
 * {@link VelocitySeries}. A user has every recipe once.
 * Measures are stored in SI base units (m, kg, s, K); conversion to grains, inches etc. is a concern of the UI.
 */
@Getter
@Setter
@NoArgsConstructor
public class Load implements Recipe {

    @Id
    private UUID id;

    // the app_user this row belongs to
    private UUID owner;

    // master data
    private UUID casing;
    private UUID bullet;
    private UUID powder;
    private UUID primer;
    // user data: what it is made of; all null for a load from before, which only names products
    private UUID processedCase;
    private UUID bulletLot;
    private UUID powderLot;
    private UUID primerLot;
    // kilograms
    private BigDecimal powderCharge;
    // cartridge overall length (COAL), meters
    private BigDecimal overallLength;
    // cartridge base to ogive (CBTO), meters
    private BigDecimal baseToOgive;
    // rifle the load was worked up for; optional
    private UUID rifle;
    // the ladder this load is a step of, and the number of the step; both null for a load of its own
    private UUID ladder;
    private Integer ladderStep;
}
