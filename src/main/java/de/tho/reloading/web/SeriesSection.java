package de.tho.reloading.web;

import java.util.List;
import java.util.UUID;

/**
 * Measurement series of a case batch or a bullet lot for fragments/series.html: folded by default, the whole
 * and every series with what it comes to; unfolded each series is a table to edit (static/js/series-grid.js).
 * Values are in the units of the columns, as plain numbers.
 *
 * @param summary  what all series together come to, e.g. "2 Messreihen · 10 Messpunkte · Median 52.5 gr H₂O"
 * @param editable whether the viewer may add, change and delete series
 */
public record SeriesSection(String title, String summary, String hint, List<Column> columns, List<Series> series,
                            String newAction, boolean editable) {

    /** @param name the request parameter of the column; label with unit, e.g. "Gewicht (gr)" */
    public record Column(String name, String label) {
    }

    /**
     * @param values one text per column, one value per line, for the text fields behind the table
     * @param rows   the values row by row, for showing them without editing
     */
    public record Series(UUID id, String createdOn, int count, String median, List<String> values,
                         List<List<String>> rows, String action, String deleteAction) {
    }

    /** "N Messreihen · M Messpunkte · Median X"; "Noch keine Messreihe" without series. */
    static String summary(int series, int points, String median) {
        if (series == 0) {
            return "Noch keine Messreihe";
        }
        return series + (series == 1 ? " Messreihe" : " Messreihen") + " · " + points
                + (points == 1 ? " Messpunkt" : " Messpunkte") + (median == null ? "" : " · Median " + median);
    }

    /** The columns of a series row by row; a column that ends earlier leaves its cells empty. */
    static List<List<String>> rows(List<List<String>> columns) {
        int count = columns.stream().mapToInt(List::size).max().orElse(0);
        return java.util.stream.IntStream.range(0, count)
                .mapToObj(row -> columns.stream().map(column -> row < column.size() ? column.get(row) : "").toList())
                .toList();
    }
}
