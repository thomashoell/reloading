package de.tho.reloading.entity;

/**
 * What all lots share: once a lot is used up ("verladen") it can't be changed any more and is no longer offered
 * when cases are prepared or cartridges loaded; what was made of it before keeps it.
 */
public interface Lot {

    boolean isUsedUp();

    void setUsedUp(boolean usedUp);
}
