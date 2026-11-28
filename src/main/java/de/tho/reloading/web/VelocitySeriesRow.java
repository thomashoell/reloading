package de.tho.reloading.web;

import java.util.UUID;

/** Row of the list of velocity series; everything is formatted for display, empty where nothing is known. */
public record VelocitySeriesRow(UUID id, String measuredOn, String load, String rifle, String shotCount,
                                String velocityMean, String velocitySd, String velocityEs, String temperature) {
}
