package de.tho.reloading.web;

import de.tho.reloading.entity.CartridgeBatch;
import de.tho.reloading.entity.Load;
import de.tho.reloading.repository.CartridgeBatchRepository;
import de.tho.reloading.utility.Calibration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static de.tho.reloading.Logins.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Cartridge batches are user data: every user only sees and changes their own. A batch belongs to one load,
 * and only case batches and lots that fit the recipe can go into it. The list is paged in the database.
 * The tests share one database and are not rolled back, so every test uses its own users.
 */
@SpringBootTest
@Testcontainers
@Import(Bench.class)
class CartridgeBatchPagesTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private Bench bench;

    @Autowired
    private CartridgeBatchRepository repository;


    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    /** @param changes pairs of parameter name and value that replace or extend the defaults */
    private static MockHttpServletRequestBuilder send(MockHttpServletRequestBuilder request, String subject,
                                                      Map<String, String> defaults, String... changes) {
        Map<String, String> params = new LinkedHashMap<>(defaults);
        for (int i = 0; i < changes.length; i += 2) {
            params.put(changes[i], changes[i + 1]);
        }
        request.with(user(subject)).with(csrf());
        params.forEach(request::param);
        return request;
    }

    /** A valid form: 20 cartridges of the load, made of the case batch and the lots of the setup. */
    private MockHttpServletRequestBuilder form(String url, Bench.Setup setup, Load load, String... changes) {
        Map<String, String> defaults = new LinkedHashMap<>();
        defaults.put("load", load.getId().toString());
        defaults.put("processedCase", setup.caseBatch().toString());
        defaults.put("bulletLot", setup.bulletLot().toString());
        defaults.put("powderLot", setup.powderLot().toString());
        defaults.put("primerLot", setup.primerLot().toString());
        defaults.put("quantity", "20");
        defaults.put("loadedOn", "2026-11-01");
        return send(post(url), setup.subject(), defaults, changes);
    }

    private CartridgeBatch only(UUID owner) {
        assertThat(repository.findByOwner(owner)).hasSize(1);
        return repository.findByOwner(owner).getFirst();
    }

    @Test
    void shouldAskForTheLoadFirst() throws Exception {
        Bench.Setup setup = bench.setup("choose-user");

        mvc.perform(get("/cartridge-batches").with(user("choose-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Du hast noch keine Patronencharge angelegt.")))
                .andExpect(content().string(containsString("aria-current=\"page\">Patronenchargen<")));
        mvc.perform(get("/cartridge-batches/new").with(user("choose-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Du hast noch keine Ladung.")))
                .andExpect(content().string(containsString("href=\"/loads/new\"")));

        Load load = bench.load(setup, "42.5");
        mvc.perform(get("/cartridge-batches/new").with(user("choose-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Zuerst die Ladung.")))
                .andExpect(content().string(containsString("value=\"" + load.getId() + "\"")))
                .andExpect(content().string(containsString(">42.5 gr Vihtavuori N555, Hornady ELD Match 140 gr (9.1 g), Lapua Match 6.5 Creedmoor<")));
        // the load of somebody else is no choice either
        bench.register("choose-stranger");
        mvc.perform(get("/cartridge-batches/new").param("load", load.getId().toString()).with(user("choose-stranger")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Du hast noch keine Ladung.")));
    }

    @Test
    void shouldOfferOnlyWhatFitsTheRecipeAndCreateBatch() throws Exception {
        Bench.Setup setup = bench.setup("batch-user");
        Load load = bench.load(setup, "42.5");
        // on the bench, but not for this recipe: a heavier bullet, cases of another make, cases in progress
        bench.bulletLot(setup.owner(), bench.bullet("147"), "B-HEAVY");
        UUID normaLot = bench.casingLot(setup.owner(), bench.casing("Norma"), "C-NORMA");
        bench.caseBatch(setup.owner(), normaLot, true, null, null);
        UUID secondLot = bench.casingLot(setup.owner(), bench.casing(), "C-OPEN");
        bench.caseBatch(setup.owner(), secondLot, false, null, null);

        mvc.perform(get("/cartridge-batches/new").param("load", load.getId().toString()).with(user("batch-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Patronencharge anlegen")))
                .andExpect(content().string(containsString(">42.5 gr Vihtavuori N555, Hornady ELD Match 140 gr (9.1 g), Lapua Match 6.5 Creedmoor</strong>")))
                .andExpect(content().string(containsString(">Los C-batch-user, 01.10.2026, 100 Stück, 0× verschossen<")))
                .andExpect(content().string(containsString(">B-batch-user<")))
                .andExpect(content().string(containsString(">P-batch-user<")))
                .andExpect(content().string(containsString(">Z-batch-user<")))
                .andExpect(content().string(not(containsString("B-HEAVY"))))
                .andExpect(content().string(not(containsString("C-NORMA"))))
                .andExpect(content().string(not(containsString("C-OPEN"))))
                .andExpect(content().string(not(containsString("Zu dieser Ladung fehlt noch"))));

        // the owner in the request is ignored
        mvc.perform(form("/cartridge-batches", setup, load, "owner", UUID.randomUUID().toString(),
                        "notes", "  Leiter, Stufe 3  "))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/cartridge-batches"));

        CartridgeBatch batch = only(setup.owner());
        assertThat(batch.getOwner()).isEqualTo(setup.owner());
        assertThat(batch.getLoad()).isEqualTo(load.getId());
        assertThat(batch.getProcessedCase()).isEqualTo(setup.caseBatch());
        assertThat(batch.getBulletLot()).isEqualTo(setup.bulletLot());
        assertThat(batch.getPowderLot()).isEqualTo(setup.powderLot());
        assertThat(batch.getPrimerLot()).isEqualTo(setup.primerLot());
        assertThat(batch.getQuantity()).isEqualTo(20);
        assertThat(batch.getLoadedOn()).isEqualTo(LocalDate.of(2026, 11, 1));
        assertThat(batch.getRifle()).isNull();
        assertThat(batch.getNotes()).isEqualTo("Leiter, Stufe 3");

        mvc.perform(get("/cartridge-batches").with(user("batch-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("01.11.2026")))
                .andExpect(content().string(containsString("<td>42.5 gr Vihtavuori N555, Hornady ELD Match 140 gr (9.1 g), Lapua Match 6.5 Creedmoor</td>")))
                .andExpect(content().string(containsString("<td>Geschoss B-batch-user, Pulver P-batch-user, Zündhütchen Z-batch-user</td>")))
                .andExpect(content().string(containsString("href=\"/velocity-series/new?batch=" + batch.getId() + "\"")))
                .andExpect(content().string(containsString("href=\"/processed-cases/new?batch=" + batch.getId() + "\"")))
                .andExpect(content().string(containsString("Einträge 1–1 von 1")));
    }

    @Test
    void shouldRejectWhatDoesNotFitTheRecipe() throws Exception {
        Bench.Setup setup = bench.setup("fit-user");
        Load load = bench.load(setup, "42.5");
        UUID heavy = bench.bulletLot(setup.owner(), bench.bullet("147"), "B-HEAVY");
        UUID norma = bench.caseBatch(setup.owner(), bench.casingLot(setup.owner(), bench.casing("Norma"), "C-NORMA"),
                true, null, null);
        UUID open = bench.caseBatch(setup.owner(), bench.casingLot(setup.owner(), bench.casing(), "C-OPEN"),
                false, null, null);
        Bench.Setup stranger = bench.setup("fit-stranger");

        mvc.perform(form("/cartridge-batches", setup, load, "processedCase", norma.toString(), "bulletLot", heavy.toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Diese Hülsencharge hat nicht die Hülse der Ladung.")))
                .andExpect(content().string(containsString("Dieses Los hat nicht das Geschoss der Ladung.")));
        mvc.perform(form("/cartridge-batches", setup, load, "processedCase", open.toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("noch in Bearbeitung")));
        mvc.perform(form("/cartridge-batches", setup, load,
                        "processedCase", stranger.caseBatch().toString(), "bulletLot", stranger.bulletLot().toString(),
                        "powderLot", stranger.powderLot().toString(), "primerLot", stranger.primerLot().toString(),
                        "rifle", stranger.rifle().toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Bitte eine Hülsencharge aus der Liste wählen.")))
                .andExpect(content().string(containsString("Bitte ein Geschoss-Los aus der Liste wählen.")))
                .andExpect(content().string(containsString("Bitte ein Pulver-Los aus der Liste wählen.")))
                .andExpect(content().string(containsString("Bitte ein Zündhütchen-Los aus der Liste wählen.")))
                .andExpect(content().string(containsString("Bitte eine Waffe aus der Liste wählen.")))
                .andExpect(content().string(not(containsString("fit-stranger"))));
        // without a load of the user there is no form
        mvc.perform(form("/cartridge-batches", setup, bench.load(stranger, "42.5")))
                .andExpect(status().isNotFound());

        mvc.perform(post("/cartridge-batches").with(user("fit-user")).with(csrf())
                        .param("load", load.getId().toString()).param("processedCase", "").param("bulletLot", "")
                        .param("powderLot", "").param("primerLot", "").param("quantity", "0").param("loadedOn", ""))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Bitte eine Hülsencharge wählen.")))
                .andExpect(content().string(containsString("Bitte ein Geschoss-Los wählen.")))
                .andExpect(content().string(containsString("Bitte ein Pulver-Los wählen.")))
                .andExpect(content().string(containsString("Bitte ein Zündhütchen-Los wählen.")))
                .andExpect(content().string(containsString("Die Anzahl muss größer als 0 sein.")))
                .andExpect(content().string(containsString("Bitte das Datum angeben.")));
        mvc.perform(post("/cartridge-batches").with(user("fit-user"))
                        .param("load", load.getId().toString()).param("quantity", "20"))
                .andExpect(status().isForbidden());

        assertThat(repository.findByOwner(setup.owner())).isEmpty();
    }

    @Test
    void shouldFixTheRifleForCasesThatAreNotSizedFully() throws Exception {
        Bench.Setup setup = bench.setup("neck-user");
        Load load = bench.load(setup, "42.5");
        UUID other = bench.rifle(setup.owner(), "AXMC");
        UUID lot = bench.casingLot(setup.owner(), bench.casing(), "C-FIRED");
        // fired from the TRG, then only the neck was sized: these cases fit the chamber of the TRG
        UUID neckSized = bench.caseBatch(setup.owner(), lot, true, Calibration.NECK, setup.rifle());
        UUID fullSized = bench.caseBatch(setup.owner(), lot, true, Calibration.FULL, setup.rifle());

        mvc.perform(get("/cartridge-batches/new").param("load", load.getId().toString()).with(user("neck-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("1× verschossen, teilkalibriert für TRG neck-user (6.5 Creedmoor)<")))
                .andExpect(content().string(containsString("100 Stück, 1× verschossen<")));

        // another rifle is refused
        mvc.perform(form("/cartridge-batches", setup, load, "processedCase", neckSized.toString(), "rifle", other.toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Diese Hülsen sind teilkalibriert und gehören zu TRG neck-user (6.5 Creedmoor).")));
        assertThat(repository.findByOwner(setup.owner())).isEmpty();

        // no rifle given: it is the rifle of the cases
        mvc.perform(form("/cartridge-batches", setup, load, "processedCase", neckSized.toString()))
                .andExpect(status().is3xxRedirection());
        CartridgeBatch batch = only(setup.owner());
        assertThat(batch.getRifle()).isEqualTo(setup.rifle());

        // and it stays that rifle
        mvc.perform(form("/cartridge-batches/" + batch.getId(), setup, load,
                        "processedCase", neckSized.toString(), "rifle", other.toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Die Waffe lässt sich nicht ändern.")));
        assertThat(only(setup.owner()).getRifle()).isEqualTo(setup.rifle());

        // fully sized cases fit every chamber
        mvc.perform(form("/cartridge-batches/" + batch.getId(), setup, load,
                        "processedCase", fullSized.toString(), "rifle", other.toString()))
                .andExpect(status().is3xxRedirection());
        assertThat(only(setup.owner()).getRifle()).isEqualTo(other);
    }

    @Test
    void shouldEditAndDeleteBatchButKeepItsLoad() throws Exception {
        Bench.Setup setup = bench.setup("edit-batch-user");
        Load load = bench.load(setup, "42.5");
        Load heavier = bench.load(setup, "43");
        mvc.perform(form("/cartridge-batches", setup, load))
                .andExpect(status().is3xxRedirection());
        UUID id = only(setup.owner()).getId();

        // a new batch of the recipe starts with the rifle of the recipe; this one has none
        mvc.perform(get("/cartridge-batches/" + id + "/edit").with(user("edit-batch-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Patronencharge bearbeiten")))
                .andExpect(content().string(containsString("name=\"quantity\" value=\"20\"")))
                .andExpect(content().string(containsString("value=\"2026-11-01\"")))
                .andExpect(content().string(containsString("selected=\"selected\">B-edit-batch-user<")))
                .andExpect(content().string(containsString("Endgültig löschen")));

        // the load in the request is ignored
        mvc.perform(form("/cartridge-batches/" + id, setup, heavier, "quantity", "18", "loadedOn", "2026-11-20",
                        "rifle", setup.rifle().toString()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/cartridge-batches"));
        CartridgeBatch batch = only(setup.owner());
        assertThat(batch.getLoad()).isEqualTo(load.getId());
        assertThat(batch.getQuantity()).isEqualTo(18);
        assertThat(batch.getLoadedOn()).isEqualTo(LocalDate.of(2026, 11, 20));
        assertThat(batch.getRifle()).isEqualTo(setup.rifle());
        mvc.perform(get("/cartridge-batches").with(user("edit-batch-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("20.11.2026")))
                .andExpect(content().string(containsString("<td>TRG edit-batch-user (6.5 Creedmoor)</td>")));

        mvc.perform(post("/cartridge-batches/" + id + "/delete").with(user("edit-batch-user")).with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/cartridge-batches"));
        assertThat(repository.findByOwner(setup.owner())).isEmpty();
    }

    @Test
    void shouldHideBatchesFromOtherUsers() throws Exception {
        Bench.Setup setup = bench.setup("batch-owner-a");
        CartridgeBatch batch = bench.batch(setup, bench.load(setup, "42.5"), LocalDate.of(2026, 11, 1));
        Bench.Setup other = bench.setup("batch-owner-b");
        Load otherLoad = bench.load(other, "42.5");

        mvc.perform(get("/cartridge-batches").with(user("batch-owner-b")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Du hast noch keine Patronencharge angelegt.")));
        mvc.perform(get("/cartridge-batches/" + batch.getId() + "/edit").with(user("batch-owner-b")))
                .andExpect(status().isOk())
                // everybody may look at it, only its owner or an administrator may change it
                .andExpect(content().string(containsString("Du kannst ihn ansehen, aber nicht ändern.")));
        mvc.perform(form("/cartridge-batches/" + batch.getId(), other, otherLoad))
                .andExpect(status().isForbidden());
        mvc.perform(post("/cartridge-batches/" + batch.getId() + "/delete").with(user("batch-owner-b")).with(csrf()))
                .andExpect(status().isForbidden());

        assertThat(only(setup.owner()).getQuantity()).isEqualTo(20);
        assertThat(repository.findByOwner(other.owner())).isEmpty();
    }

    @Test
    void shouldPageInTheDatabaseNewestFirst() throws Exception {
        Bench.Setup setup = bench.setup("paging-batch-user");
        Load load = bench.load(setup, "42.5");
        for (int day = 1; day <= 22; day++) {
            bench.batch(setup, load, LocalDate.of(2026, 1, day));
        }

        String first = mvc.perform(get("/cartridge-batches").with(user("paging-batch-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Einträge 1–20 von 22")))
                .andExpect(content().string(containsString("href=\"/cartridge-batches?page=2\"")))
                .andReturn().getResponse().getContentAsString();
        assertThat(first).contains("22.01.2026", "03.01.2026").doesNotContain("02.01.2026", "01.01.2026");
        assertThat(first.indexOf("22.01.2026")).isLessThan(first.indexOf("21.01.2026"));

        String second = mvc.perform(get("/cartridge-batches").param("page", "2").with(user("paging-batch-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Einträge 21–22 von 22")))
                .andReturn().getResponse().getContentAsString();
        assertThat(second).contains("02.01.2026", "01.01.2026").doesNotContain("03.01.2026");
        assertThat(second.indexOf("02.01.2026")).isLessThan(second.indexOf("01.01.2026"));

        // a page that does not exist shows the last one; the size is kept in the links
        mvc.perform(get("/cartridge-batches").param("page", "99").param("size", "5").with(user("paging-batch-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Einträge 21–22 von 22")))
                .andExpect(content().string(containsString("href=\"/cartridge-batches?page=4&amp;size=5\"")));
    }
}
