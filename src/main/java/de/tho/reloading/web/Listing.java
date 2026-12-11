package de.tho.reloading.web;

import de.tho.reloading.utility.DateFormats;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Searches and sorts a list as its {@link ListQuery} says, and cuts out the page to show. Every list of the
 * application goes through here, so they all work the same: one search field over all columns, and a click on a
 * column head sorts by it.
 * <p>
 * It works on the whole list in memory, on what the user sees in the cells: that is what "search for what I see"
 * means, and the lists of one user are small. Without a search or a sort the list stays in the order the
 * controller gave it.
 */
public final class Listing {

    // a number as it stands in a cell: "42.5", ".308", "1,2"
    private static final Pattern TOKEN = Pattern.compile("\\d*[.,]\\d+|\\d+|\\D+");

    private Listing() {
    }

    /** The rows of a {@link ListView}: searched in everything a cell shows, sorted by the value of a cell. */
    public static PageView<ListView.Row> rows(List<ListView.Row> rows, ListQuery query, Integer page, Integer size,
                                              String path, Map<String, ?> filters) {
        return arrange(rows,
                row -> row.cells().stream().map(Listing::everything).collect(Collectors.joining(" ")),
                (row, column) -> column < row.cells().size() ? value(row.cells().get(column)) : null,
                query, page, size, path, filters);
    }

    /**
     * Entries of a table a page draws itself.
     *
     * @param columns what each column of the table shows of an entry, in the order of the columns: a text, a
     *                number or a day. Null for a column that can't be sorted by.
     */
    @SafeVarargs
    public static <T> PageView<T> items(List<T> items, ListQuery query, Integer page, Integer size, String path,
                                        Map<String, ?> filters, Function<? super T, ?>... shown) {
        List<Function<? super T, ?>> columns = java.util.Arrays.asList(shown);
        return arrange(items,
                item -> columns.stream().filter(column -> column != null).map(column -> column.apply(item))
                        .filter(value -> value != null).map(Object::toString).collect(Collectors.joining(" ")),
                (item, column) -> column < columns.size() && columns.get(column) != null
                        ? columns.get(column).apply(item) : null,
                query, page, size, path, filters);
    }

    private static <T> PageView<T> arrange(List<T> items, Function<? super T, String> text,
                                           BiFunction<? super T, Integer, ?> value, ListQuery asked, Integer page,
                                           Integer size, String path, Map<String, ?> filters) {
        ListQuery query = asked == null ? ListQuery.NONE : asked;
        List<T> found = items;
        String word = query.word();
        if (word != null) {
            found = items.stream().filter(item -> text.apply(item).toLowerCase(Locale.ROOT).contains(word)).toList();
        }
        int column = query.column();
        if (column >= 0) {
            Comparator<Object> ascending = Listing::compare;
            Comparator<Object> order = query.descending() ? ascending.reversed() : ascending;
            // what has no value comes last, whichever way; the sort is stable, so equal entries keep their order
            Comparator<T> byColumn = Comparator.comparing((T item) -> key(value.apply(item, column)),
                    Comparator.nullsLast(order));
            List<T> sorted = new ArrayList<>(found);
            sorted.sort(byColumn);
            found = sorted;
        }
        return PageView.of(found, page, size, path, filters, query);
    }

    /** All a cell shows, for the search. */
    private static String everything(ListView.Cell cell) {
        StringBuilder all = new StringBuilder();
        for (String part : new String[]{cell.text(), cell.sub(), cell.badge()}) {
            if (part != null) {
                all.append(part).append(' ');
            }
        }
        cell.lines().forEach(line -> all.append(line).append(' '));
        return all.toString();
    }

    /** What a cell is sorted by: its value, else its badge or its first line. */
    private static String value(ListView.Cell cell) {
        return cell.text() != null ? cell.text() : cell.badge() != null ? cell.badge()
                : cell.lines().isEmpty() ? null : cell.lines().getFirst();
    }

    /** Null for nothing to sort by; a day for a text that is one, in the format the user reads days in. */
    private static Object key(Object value) {
        if (value == null) {
            return null;
        }
        if (!(value instanceof String text)) {
            return value;
        }
        if (text.isBlank()) {
            return null;
        }
        String stripped = text.strip();
        if (stripped.length() == 10 && Character.isDigit(stripped.charAt(0))) {
            try {
                return LocalDate.parse(stripped, DateFormats.current().formatter());
            } catch (DateTimeParseException e) {
                // no day
            }
        }
        return stripped;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static int compare(Object a, Object b) {
        if (a instanceof Number && b instanceof Number) {
            return new BigDecimal(a.toString()).compareTo(new BigDecimal(b.toString()));
        }
        if (a instanceof Comparable comparable && a.getClass() == b.getClass() && !(a instanceof String)) {
            return comparable.compareTo(b);
        }
        return natural(a.toString(), b.toString());
    }

    /**
     * Texts as a reader sorts them: without regard to case, and numbers by their value, so "9.5 gr" comes before
     * "42.5 gr" and "Los 2" before "Los 10".
     */
    static int natural(String a, String b) {
        Matcher left = TOKEN.matcher(a);
        Matcher right = TOKEN.matcher(b);
        while (true) {
            boolean more = left.find();
            if (more != right.find()) {
                return more ? 1 : -1;
            }
            if (!more) {
                return 0;
            }
            BigDecimal number = number(left.group());
            BigDecimal other = number(right.group());
            int compared = number != null && other != null ? number.compareTo(other)
                    : number != null ? -1 : other != null ? 1
                    : left.group().strip().compareToIgnoreCase(right.group().strip());
            if (compared != 0) {
                return compared;
            }
        }
    }

    private static BigDecimal number(String token) {
        char first = token.charAt(0);
        if (!Character.isDigit(first) && !((first == '.' || first == ',') && token.length() > 1
                && Character.isDigit(token.charAt(1)))) {
            return null;
        }
        try {
            return new BigDecimal(token.replace(',', '.'));
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
