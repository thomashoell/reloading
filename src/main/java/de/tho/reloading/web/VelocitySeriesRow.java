package de.tho.reloading.web;

import java.util.UUID;

/**
 * Row of the list of velocity series; everything is formatted for display, empty where nothing is known.
 *
 * @param batch     the cartridge batch that was shot; null for a series from before batches were required
 * @param batchCode its short code, e.g. "P-4MT9X"; empty without a batch
 */
public record VelocitySeriesRow(UUID id, String measuredOn, UUID batch, String batchCode, String load,
                                String rifle, String shotCount,
                                String velocityMean, String velocitySd, String velocityEs, String temperature) {
}
