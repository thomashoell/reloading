package de.tho.reloading.web;

import de.tho.reloading.entity.CartridgeBatch;
import de.tho.reloading.entity.Load;
import de.tho.reloading.entity.Rifle;
import de.tho.reloading.repository.LoadRepository;
import de.tho.reloading.repository.RifleRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.LocalDate;
import java.util.UUID;

import static de.tho.reloading.Logins.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * What all lists have in common (search and sort, see Listing; ListingTest has the details), and the ways a page
 * leads on and back: a slip in a window of its own, a series of velocities that returns to where it was started,
 * fired cases collected into a batch that is there already, and a rifle offered for its caliber only.
 * The tests share one database and are not rolled back, so every test uses its own users.
 */
@SpringBootTest
@Testcontainers
@Import(Bench.class)
class ListPagesTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private Bench bench;

    @Autowired
    private RifleRepository rifles;

    @Autowired
    private LoadRepository loads;

    @Autowired
    private JdbcTemplate jdbc;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    private String page(String url, String subject) throws Exception {
        return mvc.perform(get(url).with(user(subject))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    @Test
    void shouldSearchAndSortAListOfUserData() throws Exception {
        Bench.Setup setup = bench.setup("list-user");
        bench.loadOfLots(setup, "43.1");
        bench.loadOfLots(setup, "9.5");
        bench.loadOfLots(setup, "42.5");

        // a column head sorts by its column; numbers by their value, not as text
        String ascending = page("/loads?sort=3", "list-user");
        assertThat(ascending).contains("href=\"/loads?sort=3&amp;dir=desc\"").contains("aria-sort=\"ascending\"");
        assertThat(ascending.indexOf(">9.5 gr<")).isPositive().isLessThan(ascending.indexOf(">42.5 gr<"));
        assertThat(ascending.indexOf(">42.5 gr<")).isLessThan(ascending.indexOf(">43.1 gr<"));
        String descending = page("/loads?sort=3&dir=desc", "list-user");
        assertThat(descending).contains("href=\"/loads?sort=3\"").contains("aria-sort=\"descending\"");
        assertThat(descending.indexOf(">43.1 gr<")).isPositive().isLessThan(descending.indexOf(">9.5 gr<"));

        // one field searches all columns; the sort stays
        String found = page("/loads?q=43.1&sort=3", "list-user");
        assertThat(found).contains(">43.1 gr<").doesNotContain(">42.5 gr<").contains("Einträge 1–1 von 1")
                .contains("name=\"q\" class=\"form-control\" value=\"43.1\"")
                .contains("name=\"sort\" value=\"3\"")
                .contains("href=\"/loads?sort=3\">Zurücksetzen");
        mvc.perform(get("/loads?q=creedmoor").with(user("list-user")))
                .andExpect(content().string(containsString("Einträge 1–3 von 3")));
        mvc.perform(get("/loads?q=nothing+like+it").with(user("list-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Kein Eintrag passt zu")))
                .andExpect(content().string(not(containsString("Du hast noch keine Ladung angelegt."))));

        // nonsense in the address is ignored
        mvc.perform(get("/loads?sort=abc&dir=sideways&q=").with(user("list-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Einträge 1–3 von 3")));
        // somebody without entries is not asked what to search for
        bench.register("list-empty-user");
        mvc.perform(get("/loads").with(user("list-empty-user")))
                .andExpect(content().string(containsString("Du hast noch keine Ladung angelegt.")))
                .andExpect(content().string(not(containsString("aria-label=\"Liste durchsuchen\""))));
    }

    @Test
    void shouldSearchAndSortTheOtherLists() throws Exception {
        Bench.Setup setup = bench.setup("lists-user");
        Load load = bench.loadOfLots(setup, "42.5");
        bench.batch(setup, load, LocalDate.of(2026, 11, 30));
        bench.batch(setup, load, LocalDate.of(2026, 12, 2));
        bench.batch(setup, load, LocalDate.of(2026, 3, 15));

        // days are sorted as days: 15.03. before 30.11. before 02.12.
        String byDay = page("/cartridge-batches?sort=1", "lists-user");
        assertThat(byDay.indexOf("15.03.2026")).isPositive().isLessThan(byDay.indexOf("30.11.2026"));
        assertThat(byDay.indexOf("30.11.2026")).isLessThan(byDay.indexOf("02.12.2026"));
        mvc.perform(get("/cartridge-batches?q=15.03.2026").with(user("lists-user")))
                .andExpect(content().string(containsString("Einträge 1–1 von 1")));

        for (String list : new String[]{"/rifles", "/processed-cases", "/velocity-series", "/ladders",
                "/lands-measurements", "/dies", "/die-parts", "/seating-stems", "/casing-lots", "/bullet-lots",
                "/powder-lots", "/primer-lots"}) {
            mvc.perform(get(list + "?sort=0&dir=desc&q=e").with(user("lists-user"))).andExpect(status().isOk());
        }
        // the master data: the search next to the filters they have, and the heads of their own tables
        for (String list : new String[]{"/bullets", "/casings", "/powders", "/primers", "/manufacturers", "/calibers"}) {
            mvc.perform(get(list + "?sort=0&dir=desc").with(user("lists-user")))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("aria-sort=\"descending\"")))
                    .andExpect(content().string(containsString("href=\"" + list + "?sort=0")))
                    .andExpect(content().string(containsString("name=\"sort\" value=\"0\"")));
        }
        String powders = page("/powders?sort=1&dir=desc&q=vihtavuori", "lists-user");
        // the makers stay in the filter; in the table only what was searched for is left
        assertThat(powders).contains("<td>N555</td>").doesNotContain("<td>Hodgdon</td>");
        // the calibers keep the search of their catalog, and are sorted like the others
        assertThat(page("/calibers?q=creedmoor&sort=2&dir=desc", "lists-user")).contains("6.5 Creedmoor")
                .contains("href=\"/calibers?sort=2&amp;q=creedmoor\"");
    }

    @Test
    void shouldOpenSlipsAndLabelsInAWindowOfTheirOwn() throws Exception {
        Bench.Setup setup = bench.setup("window-user");
        CartridgeBatch batch = bench.batch(setup, bench.loadOfLots(setup, "42.5"), LocalDate.of(2026, 11, 30));

        mvc.perform(get("/processed-cases").with(user("window-user")))
                .andExpect(content().string(containsString("href=\"/processed-cases/" + setup.caseBatch() + "/slip\"\n"
                        + "                       target=\"_blank\" rel=\"noopener\"")));
        mvc.perform(get("/cartridge-batches").with(user("window-user")))
                .andExpect(content().string(containsString("href=\"/cartridge-batches/" + batch.getId() + "/label\"\n"
                        + "                       target=\"_blank\" rel=\"noopener\"")));
        mvc.perform(get("/processed-cases/" + setup.caseBatch() + "/edit").with(user("window-user")))
                .andExpect(content().string(containsString("/slip\" target=\"_blank\" rel=\"noopener\">Laufzettel drucken")));
        mvc.perform(get("/processed-cases/" + setup.caseBatch() + "/slip").with(user("window-user")))
                .andExpect(content().string(containsString("data-close>Schließen<")));
        // an entry itself opens where the list is
        mvc.perform(get("/cartridge-batches").with(user("window-user")))
                .andExpect(content().string(not(containsString("/edit\"\n                       target="))));
    }

    @Test
    void shouldReturnFromANewSeriesToWhereItWasStarted() throws Exception {
        Bench.Setup setup = bench.setup("return-user");
        CartridgeBatch batch = bench.batch(setup, bench.loadOfLots(setup, "42.5"), LocalDate.of(2026, 11, 30));

        // the lists send their own address along
        mvc.perform(get("/cartridge-batches?sort=1").with(user("return-user")))
                .andExpect(content().string(containsString(
                        "href=\"/velocity-series/new?batch=" + batch.getId() + "&amp;from=/cartridge-batches?sort%3D1\"")));
        mvc.perform(get("/velocity-series/new").param("batch", batch.getId().toString())
                        .param("from", "/cartridge-batches?sort=1").with(user("return-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("name=\"from\" value=\"/cartridge-batches?sort=1\"")))
                .andExpect(content().string(containsString("href=\"/cartridge-batches?sort=1\">Abbrechen")));
        mvc.perform(post("/velocity-series").with(user("return-user")).with(csrf())
                        .param("cartridgeBatch", batch.getId().toString()).param("rifle", setup.rifle().toString())
                        .param("measuredOn", "2026-12-01").param("velocities", "850 852 848")
                        .param("from", "/cartridge-batches?sort=1"))
                .andExpect(redirectedUrl("/cartridge-batches?sort=1"));

        // nothing but a page of the application: else it goes where it always went
        for (String elsewhere : new String[]{"//evil.example", "https://evil.example/loads", "/settings", "/loads/../x"}) {
            mvc.perform(get("/velocity-series/new").param("from", elsewhere).with(user("return-user")))
                    .andExpect(content().string(containsString("name=\"from\" value=\"\"")));
            mvc.perform(post("/velocity-series").with(user("return-user")).with(csrf())
                            .param("cartridgeBatch", batch.getId().toString()).param("rifle", setup.rifle().toString())
                            .param("measuredOn", "2026-12-02").param("velocities", "850 852 848")
                            .param("from", elsewhere))
                    .andExpect(redirectedUrl("/velocity-series"));
        }
    }

    @Test
    void shouldCollectFiredCasesIntoABatchThatIsThereAlready() throws Exception {
        Bench.Setup setup = bench.setup("collect-user");
        CartridgeBatch batch = bench.batch(setup, bench.loadOfLots(setup, "42.5"), LocalDate.of(2026, 11, 30));
        // in the works and fired once: the place for more fired cases; a finished one is not
        UUID open = bench.caseBatch(setup.owner(), setup.casingLot(), false, null, setup.rifle());
        UUID finished = bench.caseBatch(setup.owner(), setup.casingLot(), true, null, setup.rifle());
        // another caliber
        UUID other = bench.caseBatch(setup.owner(),
                bench.casingLot(setup.owner(), bench.casing("Lapua", ".308 Winchester"), "C-308"), false, null,
                setup.rifle());

        String form = page("/processed-cases/new?batch=" + batch.getId(), "collect-user");
        assertThat(form).contains("In eine bestehende Hülsencharge sammeln")
                .contains("<option value=\"" + open + "\">")
                .doesNotContain("<option value=\"" + finished + "\">")
                .doesNotContain("<option value=\"" + other + "\">")
                .doesNotContain("<option value=\"" + setup.caseBatch() + "\">")
                .contains("Oder eine neue Hülsencharge anlegen");
        // without cartridges to collect from there is nothing to choose
        mvc.perform(get("/processed-cases/new").with(user("collect-user")))
                .andExpect(content().string(not(containsString("Wohin mit den Hülsen?"))));

        // only what the form offered
        for (UUID refused : new UUID[]{finished, other, setup.caseBatch()}) {
            mvc.perform(post("/processed-cases/collect").with(user("collect-user")).with(csrf())
                            .param("cases", refused.toString()).param("batch", batch.getId().toString()))
                    .andExpect(redirectedUrl("/processed-cases/new?batch=" + batch.getId()))
                    .andExpect(flash().attributeExists("error"));
        }
        mvc.perform(post("/processed-cases/collect").with(user("collect-user")).with(csrf())
                        .param("batch", batch.getId().toString()))
                .andExpect(flash().attribute("error", "Bitte eine Hülsencharge wählen."));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM processed_case_source WHERE owner = ?", Integer.class,
                setup.owner())).isZero();

        mvc.perform(post("/processed-cases/collect").with(user("collect-user")).with(csrf())
                        .param("cases", open.toString()).param("batch", batch.getId().toString()))
                .andExpect(redirectedUrl("/processed-cases/" + open + "/edit#sources"))
                .andExpect(flash().attribute("success", containsString("gesammelt")));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM processed_case_source WHERE processed_case = ? "
                + "AND cartridge_batch = ?", Integer.class, open, batch.getId())).isEqualTo(1);

        // its page lists what the cases were collected from once, in short: the cases are the same for all
        CartridgeBatch second = bench.batch(setup, bench.loadOfLots(setup, "43.1"), LocalDate.of(2026, 12, 2));
        mvc.perform(post("/processed-cases/" + open + "/sources").with(user("collect-user")).with(csrf())
                        .param("batch", second.getId().toString()))
                .andExpect(redirectedUrl("/processed-cases/" + open + "/edit#sources"));
        String collected = page("/processed-cases/" + open + "/edit", "collect-user");
        assertThat(collected).contains("id=\"sources\" open=\"open\"")
                .contains(">2 Patronenchargen · 40 Patronen</span>")
                .contains(">30.11.2026 · 20 Stück · 42.5 gr Vihtavuori N555, Hornady ELD Match 140 gr (9.1 g)</span>")
                // in the connections only a pointer to the section, not the list again
                .contains("<a href=\"#sources\"><span>2 Patronenchargen · 40 Patronen</span></a>");
        assertThat(collected.split("/cartridge-batches/" + second.getId() + "/edit", -1)).hasSize(2);

        // nobody else's
        bench.register("collect-stranger");
        mvc.perform(post("/processed-cases/collect").with(user("collect-stranger")).with(csrf())
                        .param("cases", open.toString()).param("batch", batch.getId().toString()))
                .andExpect(flash().attributeExists("error"));
    }

    @Test
    void shouldOfferARifleForARecipeOfItsCaliberOnly() throws Exception {
        Bench.Setup setup = bench.setup("rifle-caliber-user");
        Rifle other = rifles.findById(bench.rifle(setup.owner(), "Jagdbüchse")).orElseThrow();
        other.setCaliber(bench.caliber(".308 Winchester"));
        rifles.save(other);

        // the page tells the script which rifle is of which caliber, see static/js/load-caliber.js
        mvc.perform(get("/loads/new").with(user("rifle-caliber-user")))
                .andExpect(content().string(containsString("data-caliber-of=\"caliber\" name=\"rifle\"")))
                .andExpect(content().string(containsString("data-calibers=\"" + bench.caliber(".308 Winchester") + "\">Jagdbüchse")))
                .andExpect(content().string(containsString("data-calibers=\"" + bench.creedmoor() + "\">TRG rifle-caliber-user")));

        // and the server checks the same
        mvc.perform(post("/loads").with(user("rifle-caliber-user")).with(csrf())
                        .param("processedCase", setup.caseBatch().toString())
                        .param("bulletLot", setup.bulletLot().toString())
                        .param("powderLot", setup.powderLot().toString())
                        .param("primerLot", setup.primerLot().toString())
                        .param("powderCharge", "42.5").param("overallLength", "71.12")
                        .param("rifle", other.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Diese Waffe hat ein anderes Kaliber als die Ladung.")));
        assertThat(loads.findByOwner(setup.owner())).isEmpty();
        mvc.perform(post("/loads").with(user("rifle-caliber-user")).with(csrf())
                        .param("processedCase", setup.caseBatch().toString())
                        .param("bulletLot", setup.bulletLot().toString())
                        .param("powderLot", setup.powderLot().toString())
                        .param("primerLot", setup.primerLot().toString())
                        .param("powderCharge", "42.5").param("overallLength", "71.12")
                        .param("rifle", setup.rifle().toString()))
                .andExpect(status().is3xxRedirection());
        assertThat(loads.findByOwner(setup.owner())).hasSize(1);
    }
}
