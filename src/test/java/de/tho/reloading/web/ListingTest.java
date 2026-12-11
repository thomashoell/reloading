package de.tho.reloading.web;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ListingTest {

    private static final Map<String, Object> NO_FILTERS = Map.of();

    private static ListView.Row row(String name, String charge, String day) {
        return ListView.Row.of(UUID.randomUUID(), List.of(), ListView.Cell.of(name).sub("Los " + name.length()),
                ListView.Cell.of(charge).number(), ListView.Cell.of(day).keepTogether());
    }

    private static final List<ListView.Row> ROWS = List.of(
            row("Lapua", "42.5 gr", "30.11.2026"),
            row("norma", "9.5 gr", "02.12.2026"),
            row("Hornady", "", "01.01.2027"),
            row("RWS", "42.45 gr", "15.03.2026"));

    private static List<String> names(PageView<ListView.Row> page) {
        return page.getItems().stream().map(row -> row.cells().getFirst().text()).toList();
    }

    private static PageView<ListView.Row> list(String q, String sort, String dir) {
        return Listing.rows(ROWS, new ListQuery(q, sort, dir), null, null, "/list", NO_FILTERS);
    }

    @Test
    void shouldKeepTheOrderOfTheListUnlessAskedOtherwise() {
        assertThat(names(list(null, null, null))).containsExactly("Lapua", "norma", "Hornady", "RWS");
        assertThat(names(list(" ", "abc", "desc"))).containsExactly("Lapua", "norma", "Hornady", "RWS");
        assertThat(names(Listing.rows(ROWS, null, null, null, "/list", NO_FILTERS))).hasSize(4);
    }

    @Test
    void shouldSortTextWithoutRegardToCaseAndNumbersByTheirValue() {
        assertThat(names(list(null, "0", null))).containsExactly("Hornady", "Lapua", "norma", "RWS");
        assertThat(names(list(null, "0", "desc"))).containsExactly("RWS", "norma", "Lapua", "Hornady");
        // 9.5 before 42.45 before 42.5; what has no value comes last, whichever way
        assertThat(names(list(null, "1", null))).containsExactly("norma", "RWS", "Lapua", "Hornady");
        assertThat(names(list(null, "1", "desc"))).containsExactly("Lapua", "RWS", "norma", "Hornady");
        assertThat(Listing.natural("Los 2", "Los 10")).isNegative();
        assertThat(Listing.natural(".308 Winchester", "6.5 Creedmoor")).isNegative();
        assertThat(Listing.natural("abc", "ABC")).isZero();
    }

    @Test
    void shouldSortDaysByTheDayInWhateverFormatTheUserReadsThem() {
        assertThat(names(list(null, "2", null))).containsExactly("RWS", "Lapua", "norma", "Hornady");
        assertThat(names(list(null, "2", "desc"))).containsExactly("Hornady", "norma", "Lapua", "RWS");
        // 12/02 is the 2nd of December for who reads days the American way, the 12th of February for a Briton
        List<ListView.Row> slashed = List.of(row("a", "", "12/02/2026"), row("b", "", "03/11/2026"));
        try {
            de.tho.reloading.utility.DateFormats.set(de.tho.reloading.utility.DateFormat.AMERICAN);
            assertThat(names(Listing.rows(slashed, new ListQuery(null, "2", null), null, null, "/list", NO_FILTERS)))
                    .containsExactly("b", "a");
            de.tho.reloading.utility.DateFormats.set(de.tho.reloading.utility.DateFormat.BRITISH);
            assertThat(names(Listing.rows(slashed, new ListQuery(null, "2", null), null, null, "/list", NO_FILTERS)))
                    .containsExactly("a", "b");
        } finally {
            de.tho.reloading.utility.DateFormats.clear();
        }
    }

    @Test
    void shouldSearchInAllThatACellShows() {
        assertThat(names(list("LAP", null, null))).containsExactly("Lapua");
        // the second line of a cell
        assertThat(names(list("los 5", null, null))).containsExactly("Lapua", "norma");
        assertThat(names(list("42.", "1", null))).containsExactly("RWS", "Lapua");
        assertThat(list("nothing", null, null).isEmpty()).isTrue();
        assertThat(list("nothing", null, null).isSearched()).isTrue();
        assertThat(list(null, null, null).isSearched()).isFalse();
    }

    @Test
    void shouldLinkToTheSameListSortedAndSearched() {
        Map<String, Object> filters = Map.of("scope", "all");
        PageView<ListView.Row> page = Listing.rows(ROWS, new ListQuery(" lap ", "1", null), null, 50, "/list", filters);

        // a second click on the column turns the order around; another column starts ascending
        assertThat(page.sortUrl(1)).isEqualTo("/list?sort=1&dir=desc&size=50&scope=all&q=lap");
        assertThat(page.sortUrl(0)).isEqualTo("/list?sort=0&size=50&scope=all&q=lap");
        assertThat(page.sorted(1)).isEqualTo("ascending");
        assertThat(page.sorted(0)).isNull();
        assertThat(page.url(1)).isEqualTo("/list?page=1&size=50&scope=all&sort=1&q=lap");
        assertThat(page.getQ()).isEqualTo("lap");
        // what the search form sends along, and the list without the search
        assertThat(page.getKept()).containsExactly(Map.entry("scope", "all"), Map.entry("sort", "1"),
                Map.entry("size", "50"));
        assertThat(page.getUnsearchedUrl()).isEqualTo("/list?scope=all&sort=1&size=50");

        PageView<ListView.Row> descending = Listing.rows(ROWS, new ListQuery(null, "1", "desc"), null, null, "/list",
                NO_FILTERS);
        assertThat(descending.sortUrl(1)).isEqualTo("/list?sort=1");
        assertThat(descending.sorted(1)).isEqualTo("descending");
        assertThat(descending.getUnsearchedUrl()).isEqualTo("/list?sort=1&dir=desc");
    }

    @Test
    void shouldSortAndSearchEntriesOfATableAPageDrawsItself() {
        record Item(String maker, java.math.BigDecimal weight) {
        }
        List<Item> items = List.of(new Item("Sierra", new java.math.BigDecimal("10.9")),
                new Item("Berger", new java.math.BigDecimal("9.07")), new Item("Lapua", null));

        assertThat(Listing.items(items, new ListQuery(null, "1", null), null, null, "/list", NO_FILTERS,
                Item::maker, Item::weight).getItems()).extracting(Item::maker).containsExactly("Berger", "Sierra", "Lapua");
        assertThat(Listing.items(items, new ListQuery("erg", null, null), null, null, "/list", NO_FILTERS,
                Item::maker, Item::weight).getItems()).extracting(Item::maker).containsExactly("Berger");
        // a column the table does not have: as it was
        assertThat(Listing.items(items, new ListQuery(null, "7", null), null, null, "/list", NO_FILTERS,
                Item::maker, Item::weight).getItems()).extracting(Item::maker).containsExactly("Sierra", "Berger", "Lapua");
    }

    @Test
    void shouldOnlyGoBackToPagesOfTheApplication() {
        assertThat(Origin.of("/loads")).isEqualTo("/loads");
        assertThat(Origin.of("/cartridge-batches?sort=1&q=n140&page=2")).isEqualTo("/cartridge-batches?sort=1&q=n140&page=2");
        assertThat(Origin.of("/ladders/01a26489-b2f5-74a2-a681-237442c4a5db/edit"))
                .isEqualTo("/ladders/01a26489-b2f5-74a2-a681-237442c4a5db/edit");
        for (String refused : new String[]{null, "", "//evil.example", "https://evil.example/loads", "/loads/../admin",
                "/\\evil.example", "/settings", "/loads?x=<script>", "/loads#x", "/loads\n/x", "loads"}) {
            assertThat(Origin.of(refused)).as(String.valueOf(refused)).isNull();
        }
    }
}
