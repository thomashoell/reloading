package de.tho.reloading.web;

import java.util.Locale;

/**
 * What a list is searched for and sorted by, as its address says it: {@code ?q=lapua&sort=2&dir=desc}. Every list
 * takes it as an argument of its method and hands it to {@link Listing}.
 *
 * @param q    a word or phrase the entries are searched for, in all columns; null or blank for all entries
 * @param sort the number of the column to sort by, starting at 0; anything else keeps the order of the list
 * @param dir  "desc" for descending; anything else is ascending
 */
public record ListQuery(String q, String sort, String dir) {

    /** Neither searched nor sorted. */
    public static final ListQuery NONE = new ListQuery(null, null, null);

    /** What to search for, in lower case; null for nothing. */
    public String word() {
        return q == null || q.isBlank() ? null : q.strip().toLowerCase(Locale.ROOT);
    }

    /** The search as typed, without the space around it; null for none. */
    public String text() {
        return q == null || q.isBlank() ? null : q.strip();
    }

    /** The column to sort by; -1 for none. */
    public int column() {
        try {
            int column = sort == null ? -1 : Integer.parseInt(sort.strip());
            return column < 0 || column > 99 ? -1 : column;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    public boolean descending() {
        return "desc".equals(dir);
    }
}
