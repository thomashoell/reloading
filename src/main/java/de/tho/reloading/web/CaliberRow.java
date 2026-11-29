package de.tho.reloading.web;

import java.util.UUID;

/** Row of the list of calibers, with the figures as they are shown; empty where a figure is not known. */
public record CaliberRow(UUID id, String name, String category, String bulletDiameter, String caseLength,
                         String maxPressure) {
}
