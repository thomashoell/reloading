package de.tho.reloading.entity;

import java.util.UUID;

/**
 * What a cartridge is made of: the products, and the case batch and lots of them a {@link Load} or a
 * {@link Ladder} is made of. The lots are all known or all null: recipes from before only name products.
 */
public interface Recipe {

    UUID getCasing();

    UUID getBullet();

    UUID getPowder();

    UUID getPrimer();

    UUID getProcessedCase();

    /** The rifle the recipe is for; may be null. */
    UUID getRifle();

    UUID getBulletLot();

    UUID getPowderLot();

    UUID getPrimerLot();

    /** Whether the recipe names its case batch and lots, and not only products. */
    default boolean hasLots() {
        return getProcessedCase() != null;
    }
}
