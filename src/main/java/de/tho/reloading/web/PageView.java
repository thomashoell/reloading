package de.tho.reloading.web;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * One page of an already filtered and sorted list, with what a template needs for the pagination.
 * Master data is small and immutable, so those lists are paged in memory, see {@link #of}.
 * Lists that keep growing, like loads, are paged in the database: {@link #sizeOf} and {@link #numberOf} tell
 * which rows to fetch, {@link #ofPage} wraps them.
 * Page numbers start at 1.
 * <p>
 * It also knows what the list was searched for and sorted by ({@link ListQuery}, put in by {@link Listing}), for
 * the search field, the column heads and the links to other pages.
 */
public final class PageView<T> {

    public static final int DEFAULT_SIZE = 20;
    public static final int MAX_SIZE = 100;
    // page links shown around the current page
    private static final int WINDOW = 2;

    private final List<T> items;
    private final int number;
    private final int size;
    private final int totalItems;
    private final int totalPages;
    private final String path;
    // the filters of the list itself, e.g. scope or status; without what is searched and sorted
    private final Map<String, String> filters;
    private final ListQuery query;
    private final String filterQuery;

    private PageView(List<T> items, int number, int size, int totalItems, int totalPages, String path,
                     Map<String, String> filters, ListQuery query) {
        this.items = items;
        this.number = number;
        this.size = size;
        this.totalItems = totalItems;
        this.totalPages = totalPages;
        this.path = path;
        this.filters = filters;
        this.query = query;
        this.filterQuery = query(filters) + query(sorting()) + query(searching());
    }

    private Map<String, String> searching() {
        return query.text() == null ? Map.of() : Map.of("q", query.text());
    }

    /** How the list is sorted, as its address says it; for a filter form to send along. */
    public Map<String, String> getSorting() {
        return sorting();
    }

    private Map<String, String> sorting() {
        if (query.column() < 0) {
            return Map.of();
        }
        Map<String, String> sorting = new java.util.LinkedHashMap<>();
        sorting.put("sort", String.valueOf(query.column()));
        if (query.descending()) {
            sorting.put("dir", "desc");
        }
        return sorting;
    }

    private static String query(Map<String, String> parameters) {
        StringBuilder text = new StringBuilder();
        parameters.forEach((name, value) -> text.append('&').append(encode(name)).append('=').append(encode(value)));
        return text.toString();
    }

    /**
     * @param all     the filtered and sorted list
     * @param page    requested page, starting at 1; null or out of range is corrected
     * @param size    requested page size; null means {@link #DEFAULT_SIZE}, at most {@link #MAX_SIZE}
     * @param path    path of the list, for the links to other pages
     * @param filters active filters, kept in the links to other pages; null and empty values are left out
     */
    public static <T> PageView<T> of(List<T> all, Integer page, Integer size, String path, Map<String, ?> filters) {
        return of(all, page, size, path, filters, ListQuery.NONE);
    }

    /** @param query what the list was searched for and sorted by already, see {@link Listing} */
    public static <T> PageView<T> of(List<T> all, Integer page, Integer size, String path, Map<String, ?> filters,
                                     ListQuery query) {
        int pageSize = sizeOf(size);
        int totalItems = all.size();
        int number = numberOf(page, pageSize, totalItems);
        int from = Math.min((number - 1) * pageSize, totalItems);
        int to = Math.min(from + pageSize, totalItems);
        return new PageView<>(List.copyOf(all.subList(from, to)), number, pageSize, totalItems,
                totalPages(pageSize, totalItems), path, clean(filters), query);
    }

    /** The page size to use for a requested one: null means {@link #DEFAULT_SIZE}, at most {@link #MAX_SIZE}. */
    public static int sizeOf(Integer size) {
        return size == null || size < 1 ? DEFAULT_SIZE : Math.min(size, MAX_SIZE);
    }

    /** The page to show for a requested one, starting at 1; null or out of range is corrected. */
    public static int numberOf(Integer page, int size, long totalItems) {
        return page == null ? 1 : Math.max(1, Math.min(page, totalPages(size, totalItems)));
    }

    private static int totalPages(int size, long totalItems) {
        return (int) Math.max(1, (totalItems + size - 1) / size);
    }

    /**
     * For a page that was already cut out, e.g. by the database.
     *
     * @param items      the items of this page only
     * @param number     from {@link #numberOf}
     * @param size       from {@link #sizeOf}
     * @param totalItems size of the whole list
     */
    public static <T> PageView<T> ofPage(List<T> items, int number, int size, long totalItems, String path,
                                         Map<String, ?> filters) {
        return new PageView<>(List.copyOf(items), number, size, (int) totalItems, totalPages(size, totalItems), path,
                clean(filters), ListQuery.NONE);
    }

    /** The filters that are set, in the order they were given. */
    private static Map<String, String> clean(Map<String, ?> filters) {
        Map<String, String> clean = new java.util.LinkedHashMap<>();
        filters.forEach((name, value) -> {
            if (value != null && !value.toString().isBlank()) {
                clean.put(name, value.toString());
            }
        });
        return clean;
    }

    /** The same page with its items turned into others, e.g. into the rows of a {@link ListView}. */
    public <R> PageView<R> map(java.util.function.Function<? super T, ? extends R> mapper) {
        return new PageView<>(items.stream().<R>map(mapper).toList(), number, size, totalItems, totalPages, path,
                filters, query);
    }

    /**
     * Link that sorts the list by a column: ascending, or descending if it is sorted ascending by it already.
     * Leads to the first page.
     */
    public String sortUrl(int column) {
        StringBuilder url = new StringBuilder(path).append("?sort=").append(column);
        if (query.column() == column && !query.descending()) {
            url.append("&dir=desc");
        }
        if (size != DEFAULT_SIZE) {
            url.append("&size=").append(size);
        }
        return url.append(query(filters)).append(query(searching())).toString();
    }

    /** How the list is sorted by a column, as aria-sort says it: "ascending", "descending", or null if it is not. */
    public String sorted(int column) {
        return query.column() != column ? null : query.descending() ? "descending" : "ascending";
    }

    /** What the list was searched for; null for nothing. */
    public String getQ() {
        return query.text();
    }

    public boolean isSearched() {
        return query.text() != null;
    }

    /** What a search form has to send along to stay in this list: its filters, its sort and its page size. */
    public Map<String, String> getKept() {
        Map<String, String> kept = new java.util.LinkedHashMap<>(filters);
        kept.putAll(sorting());
        if (size != DEFAULT_SIZE) {
            kept.put("size", String.valueOf(size));
        }
        return kept;
    }

    /** The list without the search. */
    public String getUnsearchedUrl() {
        String kept = query(getKept());
        return kept.isEmpty() ? path : path + "?" + kept.substring(1);
    }

    public String getPath() {
        return path;
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    /** Link to another page with the same page size and filters. */
    public String url(int page) {
        int target = Math.max(1, Math.min(page, totalPages));
        StringBuilder url = new StringBuilder(path).append("?page=").append(target);
        if (size != DEFAULT_SIZE) {
            url.append("&size=").append(size);
        }
        return url.append(filterQuery).toString();
    }

    /** Page numbers to link: the first, the last and the ones around the current page; 0 stands for a gap. */
    public List<Integer> getPages() {
        List<Integer> pages = new ArrayList<>();
        int previous = 0;
        for (int page = 1; page <= totalPages; page++) {
            if (page == 1 || page == totalPages || Math.abs(page - number) <= WINDOW) {
                if (page - previous > 1) {
                    pages.add(0);
                }
                pages.add(page);
                previous = page;
            }
        }
        return pages;
    }

    public List<T> getItems() {
        return items;
    }

    public int getNumber() {
        return number;
    }

    public int getSize() {
        return size;
    }

    public int getTotalItems() {
        return totalItems;
    }

    public int getTotalPages() {
        return totalPages;
    }

    /** Position of the first item of this page in the whole list, starting at 1; 0 if the list is empty. */
    public int getFirstItem() {
        return items.isEmpty() ? 0 : (number - 1) * size + 1;
    }

    public int getLastItem() {
        return (number - 1) * size + items.size();
    }

    public boolean isFirst() {
        return number == 1;
    }

    public boolean isLast() {
        return number == totalPages;
    }

    public boolean isEmpty() {
        return items.isEmpty();
    }
}
