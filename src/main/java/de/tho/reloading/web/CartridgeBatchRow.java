package de.tho.reloading.web;

import java.util.UUID;

/** Row of the list of cartridge batches; everything is formatted for display. The code is as printed on the label, e.g. "P-4MT9X". */
public record CartridgeBatchRow(UUID id, String code, String loadedOn, String load, int quantity, String lots, String rifle) {
}
