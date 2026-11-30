package de.tho.reloading.web;

import java.util.UUID;

/** Row of a list of lots. */
/**
 * @param notes  the comment of the lot; empty without one
 * @param usedUp whether it is used up ("verladen")
 * @param packageSize e.g. "100 Stück", "500 g"; empty if unknown
 */
public record LotRow(UUID id, String product, String lotNumber, String notes, boolean usedUp, String packageSize) {
}
