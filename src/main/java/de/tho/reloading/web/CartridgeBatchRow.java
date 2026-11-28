package de.tho.reloading.web;

import java.util.UUID;

/** Row of the list of cartridge batches; everything is formatted for display. */
public record CartridgeBatchRow(UUID id, String loadedOn, String load, int quantity, String lots, String rifle) {
}
