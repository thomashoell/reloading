package de.tho.reloading.web;

import de.tho.reloading.entity.AppUser;
import de.tho.reloading.entity.Load;
import de.tho.reloading.repository.AppUserRepository;
import de.tho.reloading.repository.LoadRepository;
import de.tho.reloading.utility.WeightUnit;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Loads are recipes and user data: every user only sees and changes their own. A load that is loaded or
 * measured can not be changed any more.
 * The tests share one database and are not rolled back, so every test uses its own users.
 */
@SpringBootTest
@Testcontainers
@Import(Bench.class)
class LoadPagesTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private Bench bench;

    @Autowired
    private AppUserRepository appUserRepository;

    @Autowired
    private LoadRepository repository;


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

    /** A valid form: 42.5 gr N555 behind the 140 gr ELD Match in a Lapua case, 71.12 mm long. */
    private MockHttpServletRequestBuilder form(String url, String subject, String... changes) {
        Map<String, String> defaults = new LinkedHashMap<>();
        defaults.put("caliber", bench.creedmoor().toString());
        defaults.put("casing", bench.casing().toString());
        defaults.put("bullet", bench.bullet().toString());
        defaults.put("powder", bench.powder().toString());
        defaults.put("primer", bench.primer().toString());
        defaults.put("powderCharge", "42.5");
        defaults.put("overallLength", "71.12");
        return send(post(url), subject, defaults, changes);
    }

    private Load only(UUID owner) {
        assertThat(repository.findByOwner(owner)).hasSize(1);
        return repository.findByOwner(owner).getFirst();
    }

    @Test
    void shouldShowEmptyListAndFormWithAllProducts() throws Exception {
        bench.register("empty-load-user");

        mvc.perform(get("/loads").with(user("empty-load-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Du hast noch keine Ladung angelegt.")))
                .andExpect(content().string(containsString("aria-current=\"page\">Ladungen<")));
        // a recipe names products, so it needs no lots
        mvc.perform(get("/loads/new").with(user("empty-load-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Ladung anlegen")))
                // the caliber comes first; casings and bullets carry what the page filters them by
                .andExpect(content().string(containsString("<label for=\"caliber\"")))
                // the select boxes are searched (SearchPagesTest), casings and bullets with the caliber
                .andExpect(content().string(containsString("data-search=\"/search/calibers\"")))
                .andExpect(content().string(containsString("data-search=\"/search/casings\" data-search-filter=\"caliber\"")))
                .andExpect(content().string(containsString("data-search=\"/search/bullets\" data-search-filter=\"caliber\"")))
                .andExpect(content().string(containsString("data-search=\"/search/powders\"")))
                .andExpect(content().string(containsString("data-search=\"/search/primers\"")))
                .andExpect(content().string(containsString("src=\"/js/search-select.js\"")))
                .andExpect(content().string(containsString("src=\"/js/load-caliber.js\"")))
                // nothing is chosen yet, so no product is sent along
                .andExpect(content().string(not(containsString("Lapua Match"))))
                .andExpect(content().string(not(containsString(">N555<"))))
                .andExpect(content().string(containsString(">gr</span>")))
                .andExpect(content().string(containsString(">COAL</abbr>")))
                .andExpect(content().string(containsString(">CBTO</abbr>")))
                .andExpect(content().string(containsString(">Speichern<")))
                .andExpect(content().string(not(containsString("Endgültig löschen"))));
        mvc.perform(get("/").with(user("empty-load-user")))
                .andExpect(content().string(containsString("href=\"/loads\"")))
                .andExpect(content().string(containsString("href=\"/cartridge-batches\"")))
                .andExpect(content().string(containsString("href=\"/velocity-series\"")));
    }

    @Test
    void shouldCreateRecipeOnceAndStoreSiUnits() throws Exception {
        UUID owner = bench.register("load-user");

        // the owner in the request is ignored
        mvc.perform(form("/loads", "load-user", "owner", UUID.randomUUID().toString()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/loads"));

        Load load = only(owner);
        assertThat(load.getOwner()).isEqualTo(owner);
        assertThat(load.getCasing()).isEqualTo(bench.casing());
        assertThat(load.getBullet()).isEqualTo(bench.bullet());
        assertThat(load.getPowder()).isEqualTo(bench.powder());
        assertThat(load.getPrimer()).isEqualTo(bench.primer());
        // 42.5 gr in kilograms, 71.12 mm in meters
        assertThat(load.getPowderCharge()).isEqualByComparingTo("0.002753953675");
        assertThat(load.getOverallLength()).isEqualByComparingTo("0.07112");
        assertThat(load.getBaseToOgive()).isNull();
        assertThat(load.getRifle()).isNull();

        mvc.perform(get("/loads").with(user("load-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<td>Hornady ELD Match, 140 gr (9.1 g)</td>")))
                .andExpect(content().string(containsString("<td>Vihtavuori N555</td>")))
                .andExpect(content().string(containsString(">42.5 gr</td>")))
                .andExpect(content().string(containsString("<td>CCI BR-4</td>")))
                .andExpect(content().string(containsString("<td>6.5 Creedmoor</td>")))
                .andExpect(content().string(containsString("<td>Lapua Match</td>")))
                .andExpect(content().string(containsString("71.12 mm (2.8 in)")))
                .andExpect(content().string(containsString("href=\"/cartridge-batches/new?load=" + load.getId() + "\"")))
                .andExpect(content().string(containsString("href=\"/velocity-series/new?load=" + load.getId() + "\"")))
                .andExpect(content().string(containsString("href=\"/velocity-series?load=" + load.getId() + "\"")))
                .andExpect(content().string(containsString("Einträge 1–1 von 1")));

        // the same recipe again, with the charge written differently
        mvc.perform(form("/loads", "load-user", "powderCharge", "42.50"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Genau diese Ladung hast du bereits angelegt.")));
        // half a grain more is another recipe
        mvc.perform(form("/loads", "load-user", "powderCharge", "43"))
                .andExpect(status().is3xxRedirection());
        assertThat(repository.findByOwner(owner)).hasSize(2);
        // somebody else can have the same recipe
        bench.register("load-user-2");
        mvc.perform(form("/loads", "load-user-2"))
                .andExpect(status().is3xxRedirection());
    }

    @Test
    void shouldEditAndDeleteRecipeThatIsNotUsed() throws Exception {
        Bench.Setup setup = bench.setup("edit-load-user");
        mvc.perform(form("/loads", "edit-load-user"))
                .andExpect(status().is3xxRedirection());
        UUID id = only(setup.owner()).getId();

        mvc.perform(form("/loads/" + id, "edit-load-user", "powderCharge", "43.1", "overallLength", "71.5",
                        "baseToOgive", "55.118", "rifle", setup.rifle().toString()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/loads"));

        Load load = only(setup.owner());
        assertThat(load.getId()).isEqualTo(id);
        assertThat(load.getOverallLength()).isEqualByComparingTo("0.0715");
        assertThat(load.getBaseToOgive()).isEqualByComparingTo("0.055118");
        assertThat(load.getRifle()).isEqualTo(setup.rifle());

        mvc.perform(get("/loads").with(user("edit-load-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(">43.1 gr</td>")))
                .andExpect(content().string(containsString("<td>TRG edit-load-user (6.5 Creedmoor)</td>")));
        mvc.perform(get("/loads/" + id + "/edit").with(user("edit-load-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Ladung bearbeiten")))
                .andExpect(content().string(containsString("value=\"43.1\"")))
                .andExpect(content().string(containsString("value=\"71.5\"")))
                .andExpect(content().string(containsString("selected=\"selected\">6.5 Creedmoor<")))
                .andExpect(content().string(containsString("selected=\"selected\">Vihtavuori N555<")))
                .andExpect(content().string(containsString("selected=\"selected\">TRG edit-load-user (6.5 Creedmoor)<")))
                .andExpect(content().string(containsString(">Speichern<")))
                .andExpect(content().string(not(containsString("als Kopie anlegen"))))
                .andExpect(content().string(containsString("Endgültig löschen")));

        mvc.perform(post("/loads/" + id + "/delete").with(user("edit-load-user")).with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/loads"));
        assertThat(repository.findByOwner(setup.owner())).isEmpty();
    }

    @Test
    void shouldLockRecipeOnceItIsLoaded() throws Exception {
        Bench.Setup setup = bench.setup("locked-load-user");
        Load load = bench.load(setup, "42.5");
        bench.batch(setup, load, LocalDate.of(2026, 11, 1));

        mvc.perform(get("/loads/" + load.getId() + "/edit").with(user("locked-load-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("bleibt, wie sie ist")))
                .andExpect(content().string(containsString("href=\"/loads/new?copy=" + load.getId() + "\"")))
                .andExpect(content().string(containsString("disabled=\"disabled\"")))
                .andExpect(content().string(not(containsString(">Speichern<"))));
        mvc.perform(form("/loads/" + load.getId(), "locked-load-user", "powderCharge", "45"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("bleibt, wie sie ist")));
        mvc.perform(post("/loads/" + load.getId() + "/delete").with(user("locked-load-user")).with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("error", containsString("kann nicht gelöscht werden")));
        assertThat(only(setup.owner()).getPowderCharge()).isEqualByComparingTo("0.002753953675");

        // a changed recipe starts as a copy
        mvc.perform(get("/loads/new").param("copy", load.getId().toString()).with(user("locked-load-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Ladung anlegen")))
                .andExpect(content().string(containsString("value=\"42.5\"")))
                .andExpect(content().string(containsString("selected=\"selected\">Vihtavuori N555<")))
                .andExpect(content().string(containsString(">Speichern<")));
        // not the load of somebody else
        bench.register("locked-load-stranger");
        mvc.perform(get("/loads/new").param("copy", load.getId().toString()).with(user("locked-load-stranger")))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("value=\"42.5\""))));
    }

    @Test
    void shouldTakePowderChargeInTheUnitOfTheUser() throws Exception {
        UUID owner = bench.register("gram-load-user");
        AppUser user = appUserRepository.findById(owner).orElseThrow();
        user.setWeightUnit(WeightUnit.GRAM);
        appUserRepository.save(user);

        mvc.perform(get("/loads/new").with(user("gram-load-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(">g</span>")));
        mvc.perform(form("/loads", "gram-load-user", "powderCharge", "2.75"))
                .andExpect(status().is3xxRedirection());

        assertThat(only(owner).getPowderCharge()).isEqualByComparingTo("0.00275");
        mvc.perform(get("/loads").with(user("gram-load-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(">2.75 g</td>")));
        mvc.perform(get("/loads/" + only(owner).getId() + "/edit").with(user("gram-load-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("value=\"2.75\"")));
    }

    @Test
    void shouldHideLoadsFromOtherUsers() throws Exception {
        UUID owner = bench.register("load-owner-a");
        mvc.perform(form("/loads", "load-owner-a"))
                .andExpect(status().is3xxRedirection());
        UUID id = only(owner).getId();
        UUID other = bench.register("load-owner-b");

        mvc.perform(get("/loads").with(user("load-owner-b")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Du hast noch keine Ladung angelegt.")));
        mvc.perform(get("/loads/" + id + "/edit").with(user("load-owner-b")))
                .andExpect(status().isOk())
                // everybody may look at it, only its owner or an administrator may change it
                .andExpect(content().string(containsString("Du kannst ihn ansehen, aber nicht ändern.")));
        mvc.perform(form("/loads/" + id, "load-owner-b", "powderCharge", "50"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/loads/" + id + "/delete").with(user("load-owner-b")).with(csrf()))
                .andExpect(status().isForbidden());

        assertThat(only(owner).getPowderCharge()).isEqualByComparingTo("0.002753953675");
        assertThat(repository.findByOwner(other)).isEmpty();
    }

    @Test
    void shouldRejectInvalidRecipes() throws Exception {
        UUID owner = bench.register("strict-load-user");
        UUID foreignRifle = bench.rifle(bench.register("strict-load-stranger"), "Foreign rifle");

        mvc.perform(post("/loads").with(user("strict-load-user")).with(csrf())
                        .param("caliber", "").param("casing", "").param("bullet", "").param("powder", "")
                        .param("primer", "")
                        .param("powderCharge", "").param("overallLength", ""))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Bitte ein Kaliber wählen.")))
                .andExpect(content().string(containsString("Bitte eine Hülse wählen.")))
                .andExpect(content().string(containsString("Bitte ein Geschoss wählen.")))
                .andExpect(content().string(containsString("Bitte ein Pulver wählen.")))
                .andExpect(content().string(containsString("Bitte ein Zündhütchen wählen.")))
                .andExpect(content().string(containsString("Bitte die Pulverladung angeben.")))
                .andExpect(content().string(containsString("Bitte die Patronenlänge angeben.")));

        mvc.perform(form("/loads", "strict-load-user",
                        "powderCharge", "0", "overallLength", "-1", "baseToOgive", "0"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Die Pulverladung muss größer als 0 sein.")))
                .andExpect(content().string(containsString("Die Patronenlänge muss größer als 0 sein.")))
                .andExpect(content().string(containsString("Das Maß muss größer als 0 sein.")))
                // what was chosen is kept
                .andExpect(content().string(containsString("selected=\"selected\">Vihtavuori N555<")));

        // ids that are no product of that kind, and the rifle of somebody else
        mvc.perform(form("/loads", "strict-load-user",
                        "casing", bench.bullet().toString(), "bullet", bench.powder().toString(),
                        "powder", bench.primer().toString(), "primer", UUID.randomUUID().toString(),
                        "rifle", foreignRifle.toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Bitte eine Hülse aus der Liste wählen.")))
                .andExpect(content().string(containsString("Bitte ein Geschoss aus der Liste wählen.")))
                .andExpect(content().string(containsString("Bitte ein Pulver aus der Liste wählen.")))
                .andExpect(content().string(containsString("Bitte ein Zündhütchen aus der Liste wählen.")))
                .andExpect(content().string(containsString("Bitte eine Waffe aus der Liste wählen.")))
                .andExpect(content().string(not(containsString("Foreign rifle"))));

        // casing and bullet have to fit the caliber that was chosen first
        mvc.perform(form("/loads", "strict-load-user",
                        "casing", bench.casing("Lapua", ".308 Winchester").toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Diese Hülse hat nicht das gewählte Kaliber.")));
        mvc.perform(form("/loads", "strict-load-user",
                        "bullet", bench.bullet("168").toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Dieses Geschoss passt nicht zum gewählten Kaliber.")));

        mvc.perform(post("/loads").with(user("strict-load-user"))
                        .param("casing", bench.casing().toString()).param("powderCharge", "42.5"))
                .andExpect(status().isForbidden());

        assertThat(repository.findByOwner(owner)).isEmpty();
    }
}
