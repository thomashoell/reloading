package de.tho.reloading.web;

import java.util.UUID;

/**
 * Row of the list of velocity series; everything is formatted for display, empty where nothing is known.
 *
 * @param batch     the cartridge batch that was shot
 * @param batchCode its short code, e.g. "P-4MT9X"
 * @param details   how many shots and at which temperature, e.g. "14 Schüsse · 12 °C"; empty if not measured
 */
public record VelocitySeriesRow(UUID id, String measuredOn, UUID batch, String batchCode, String load,
                                String rifle, String velocityMean, String velocitySd, String velocityEs,
                                String details) {
}
