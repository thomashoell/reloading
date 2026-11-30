package de.tho.reloading.web;

import java.util.UUID;

/** A seating stem in the list. @param bullets the names of the bullets it is made for, one per line */
public record SeatingStemRow(UUID id, String manufacturer, String code, java.util.List<String> bullets) {
}
