package de.tho.reloading.web;

import java.util.UUID;

/**
 * A ladder in the list.
 *
 * @param steps         e.g. "41 – 43 gr, 5 Stufen"; empty without steps
 * @param continuable whether it has steps, so a new ladder can go on from it
 */
public record LadderRow(UUID id, String recipe, String variable, String steps, String loadedOn, String rifle,
                        boolean continuable) {
}
