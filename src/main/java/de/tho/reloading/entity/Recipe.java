package de.tho.reloading.entity;

import java.util.UUID;

/** The products a cartridge is made of: what a {@link Load} and a {@link Ladder} name, and their lots must fit. */
public interface Recipe {

    UUID getCasing();

    UUID getBullet();

    UUID getPowder();

    UUID getPrimer();
}
