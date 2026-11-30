package de.tho.reloading.web;

import java.util.UUID;

/** A die in the list. @param sizing e.g. "Vollkalibriert, Bushing", "Wechselstempel" for a seating die */
public record DieRow(UUID id, String kind, String manufacturer, String model, String caliber, String sizing) {
}
