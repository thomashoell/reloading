package de.tho.reloading.web;

import lombok.Getter;
import lombok.Setter;

import java.util.UUID;

/**
 * What a sighting-in target is made for, see {@link TargetSheet}. Nothing of it is stored: the form only leads to
 * the sheet to print. The texts go into the box on the sheet; what is left empty is a line to write on.
 */
@Getter
@Setter
public class TargetForm {

    private TargetSheet.Raster raster = TargetSheet.Raster.MIL;

    /** In meters, one of {@link TargetSheet#distances}. */
    private Integer distance = 100;

    private String rifle;
    private String caliber;
    /** The short code of the cartridge batch, "P-4MT9X": it leads to load and lots. */
    private String cartridges;
    private String shooter;

    /** A ladder of the user: then the sheet has a small target for each of its steps. */
    private UUID ladder;
}
