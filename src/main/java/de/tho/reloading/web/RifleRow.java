package de.tho.reloading.web;

import java.util.UUID;

/** Row of the rifle list; lengths are formatted in millimeters and inches, the weight in kilograms. */
public record RifleRow(UUID id, String name, String manufacturer, String model, String caliber, String barrelLength,
                       String lengthOfTwist, String weight) {
}
