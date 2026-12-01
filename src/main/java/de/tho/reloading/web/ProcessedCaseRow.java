package de.tho.reloading.web;

import java.util.UUID;

/**
 * Row of the list of case batches; everything is formatted for display.
 *
 * @param code     as printed on the slip, e.g. "H-7K3QF"
 * @param finished false while the batch is in progress
 * @param quantity null if the cases were not counted
 * @param progress what was done last, e.g. "Glühen am 12.11.2026"; empty if no step is done
 */
public record ProcessedCaseRow(UUID id, String code, String processedOn, String casing, String lotNumber, Integer quantity,
                               int timesFired, String rifle, String caseLength, boolean trimmed, String calibration,
                               boolean finished, String completedOn, String progress) {
}
