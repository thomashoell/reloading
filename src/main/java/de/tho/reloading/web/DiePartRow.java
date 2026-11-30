package de.tho.reloading.web;

import java.util.UUID;

/** A bushing or mandrel in the list. @param diameter e.g. "7.341 mm (0.289 in)" */
public record DiePartRow(UUID id, String manufacturer, String diameter, String name) {
}
