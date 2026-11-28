package de.tho.reloading.web;

/**
 * What all velocity series of one load say together, formatted for display: median and standard deviation
 * of all single shots, in meters per second.
 *
 * @param shots  number of single shots the figures are made of
 * @param series number of velocity series those shots belong to
 */
public record LoadSummary(String median, String standardDeviation, int shots, int series) {
}
