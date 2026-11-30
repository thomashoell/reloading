package de.tho.reloading.web;

import java.util.UUID;

/**
 * A product a form can choose: group is its manufacturer, label what tells it apart within the manufacturer.
 * Either may be empty (calibers have no group, a casing without a model no label).
 */
public record ProductOption(UUID id, String group, String label) {

    /** e.g. "Hornady ELD Match, .264 in (6.71 mm), 140 gr (9.1 g)", "Lapua Match", "RWS", "6.5 Creedmoor". */
    public String fullName() {
        if (group == null || group.isEmpty()) {
            return label;
        }
        return label == null || label.isEmpty() ? group : group + " " + label;
    }
}
