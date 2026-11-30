package de.tho.reloading.web;

import java.util.UUID;

/**
 * A ladder in the list.
 *
 * @param steps    e.g. "41 – 43 gr, 5 Stufen"; empty without steps
 * @param measured e.g. "3 von 5 gemessen"
 */
public record LadderRow(UUID id, String recipe, String variable, String steps, String loadedOn, String rifle,
                        String measured) {
}
