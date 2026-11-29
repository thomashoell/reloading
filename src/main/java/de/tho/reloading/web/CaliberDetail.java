package de.tho.reloading.web;

import java.util.List;

/**
 * One caliber as its page shows it.
 *
 * @param aliases other names, may be empty
 * @param facts   the known figures in the order they are shown; empty if only the name is known
 */
public record CaliberDetail(String name, List<String> aliases, List<Fact> facts) {

    /**
     * @param note a remark on the value, e.g. "geschätzt"; null for none
     */
    public record Fact(String label, String value, String note) {
    }
}
