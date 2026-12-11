package de.tho.reloading.web;

import de.tho.reloading.entity.AppUser;
import de.tho.reloading.entity.Load;
import de.tho.reloading.repository.AppUserRepository;
import de.tho.reloading.repository.BulletLotRepository;
import de.tho.reloading.repository.CartridgeBatchRepository;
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
 * Loads are recipes and user data: every user only sees and changes their own. A load is made of the case batch
 * and lots of its user, the products come from them. A load that is loaded or measured can not be changed any more.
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

    @Autowired
    private BulletLotRepository bulletLots;

    @Autowired
    private CartridgeBatchRepository batches;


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

    /**
     * A valid form: 42.5 gr N555 behind the 140 gr ELD Match in a Lapua case, 71.12 mm long, made of the case
     * batch and lots of the setup.
     */
    private MockHttpServletRequestBuilder form(String url, Bench.Setup setup, String... changes) {
        Map<String, String> defaults = new LinkedHashMap<>();
        defaults.put("processedCase", setup.caseBatch().toString());
        defaults.put("bulletLot", setup.bulletLot().toString());
        defaults.put("powderLot", setup.powderLot().toString());
        defaults.put("primerLot", setup.primerLot().toString());
        defaults.put("powderCharge", "42.5");
        defaults.put("overallLength", "71.12");
        return send(post(url), setup.subject(), defaults, changes);
    }

    private Load only(UUID owner) {
        assertThat(repository.findByOwner(owner)).hasSize(1);
        return repository.findByOwner(owner).getFirst();
    }

    @Test
    void shouldShowEmptyListAndOfferTheLotsOfTheUser() throws Exception {
        bench.register("empty-load-user");

        mvc.perform(get("/loads").with(user("empty-load-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Du hast noch keine Ladung angelegt.")))
                .andExpect(content().string(containsString("aria-current=\"page\">Ladungen<")));
        // a load is made of case batches and lots; without them the page says what is missing
        mvc.perform(get("/loads/new").with(user("empty-load-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Ladung anlegen")))
                .andExpect(content().string(containsString("href=\"/processed-cases\">eine fertige Hülsencharge<")))
                .andExpect(content().string(containsString("href=\"/bullet-lots/new\">ein Geschoss-Los<")))
                .andExpect(content().string(containsString("<label for=\"caliber\"")))
                .andExpect(content().string(containsString(">Aus der Hülsencharge<")))
                .andExpect(content().string(not(containsString("data-search="))))
                .andExpect(content().string(containsString("src=\"/js/load-caliber.js\"")))
                .andExpect(content().string(containsString(">gr</span>")))
                .andExpect(content().string(containsString(">COAL</abbr>")))
                .andExpect(content().string(containsString(">CBTO</abbr>")))
                .andExpect(content().string(containsString(">Speichern<")))
                .andExpect(content().string(not(containsString("In den Papierkorb"))));
        mvc.perform(get("/").with(user("empty-load-user")))
                .andExpect(content().string(containsString("href=\"/loads\"")))
                .andExpect(content().string(containsString("href=\"/cartridge-batches\"")))
                .andExpect(content().string(containsString("href=\"/velocity-series\"")));

        // completed case batches and lots that are not used up, grouped by their product; case batches and bullet
        // lots carry the calibers they fit
        Bench.Setup setup = bench.setup("offer-load-user");
        UUID open = bench.caseBatch(setup.owner(), setup.casingLot(), false, null, null);
        UUID smallBullets = bench.bulletLot(setup.owner(), bench.bullet("73"), "B73-offer-load-user");
        UUID usedUp = bench.bulletLot(setup.owner(), bench.bullet(), "B-used-offer-load-user");
        var lot = bulletLots.findById(usedUp).orElseThrow();
        lot.setUsedUp(true);
        bulletLots.save(lot);
        String creedmoor = bench.creedmoor().toString();
        mvc.perform(get("/loads/new").with(user("offer-load-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<option value=\"" + creedmoor + "\">6.5 Creedmoor</option>")))
                .andExpect(content().string(containsString("<optgroup label=\"Lapua Match 6.5 Creedmoor\">")))
                .andExpect(content().string(containsString("data-calibers=\"" + creedmoor + "\"")))
                .andExpect(content().string(containsString("· Los C-offer-load-user, 01.10.2026, 100 Stück, 0× verschossen<")))
                .andExpect(content().string(not(containsString("value=\"" + open + "\""))))
                .andExpect(content().string(containsString("<optgroup label=\"Hornady ELD Match 140 gr")))
                .andExpect(content().string(containsString(">Hornady ELD Match 140 gr (9.1 g) · B-offer-load-user<")))
                .andExpect(content().string(not(containsString("B-used-offer-load-user"))))
                // a .224 bullet fits no caliber there are cases of: it carries none, so a chosen caliber hides it
                .andExpect(content().string(containsString("value=\"" + smallBullets + "\">Hornady ELD Match 73 gr")))
                .andExpect(content().string(containsString("<optgroup label=\"Vihtavuori N555\">")))
                .andExpect(content().string(containsString(">Vihtavuori N555 · P-offer-load-user<")))
                .andExpect(content().string(containsString("<optgroup label=\"CCI BR-4\">")))
                .andExpect(content().string(containsString(">CCI BR-4 · Z-offer-load-user<")))
                .andExpect(content().string(not(containsString("Es fehlt noch"))));
    }

    @Test
    void shouldTakeTheProductsFromTheLotsAndStoreSiUnits() throws Exception {
        Bench.Setup setup = bench.setup("load-user");
        UUID owner = setup.owner();

        // the owner in the request is ignored; the caliber follows from the case batch
        mvc.perform(form("/loads", setup, "owner", UUID.randomUUID().toString()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/loads"));

        Load load = only(owner);
        assertThat(load.getOwner()).isEqualTo(owner);
        assertThat(load.getProcessedCase()).isEqualTo(setup.caseBatch());
        assertThat(load.getBulletLot()).isEqualTo(setup.bulletLot());
        assertThat(load.getPowderLot()).isEqualTo(setup.powderLot());
        assertThat(load.getPrimerLot()).isEqualTo(setup.primerLot());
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
                .andExpect(content().string(containsString(">Hornady ELD Match, 140 gr (9.1 g)</td>")))
                .andExpect(content().string(containsString("<span>Vihtavuori N555</span>")))
                .andExpect(content().string(containsString(">42.5 gr</td>")))
                .andExpect(content().string(containsString(">CCI BR-4</div>")))
                .andExpect(content().string(containsString("<span>6.5 Creedmoor</span>")))
                .andExpect(content().string(containsString(">Lapua Match</div>")))
                .andExpect(content().string(containsString("71.12 mm (2.800 in)")))
                .andExpect(content().string(containsString("href=\"/cartridge-batches/new?load=" + load.getId() + "\"")))
                .andExpect(content().string(containsString("href=\"/velocity-series/new?load=" + load.getId() + "&amp;from=/loads\"")))
                .andExpect(content().string(containsString("href=\"/velocity-series?load=" + load.getId() + "\"")))
                .andExpect(content().string(containsString("Einträge 1–1 von 1")));

        // the same recipe again, with the charge written differently and the caliber chosen first
        mvc.perform(form("/loads", setup, "powderCharge", "42.50", "caliber", bench.creedmoor().toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Genau diese Ladung hast du bereits angelegt.")));
        // half a grain more is another recipe, and so is one of another lot
        mvc.perform(form("/loads", setup, "powderCharge", "43"))
                .andExpect(status().is3xxRedirection());
        UUID otherLot = bench.bulletLot(owner, bench.bullet(), "B2-load-user");
        mvc.perform(form("/loads", setup, "bulletLot", otherLot.toString()))
                .andExpect(status().is3xxRedirection());
        assertThat(repository.findByOwner(owner)).hasSize(3);
        // somebody else can have the same recipe of their own lots
        mvc.perform(form("/loads", bench.setup("load-user-2")))
                .andExpect(status().is3xxRedirection());

        // the lots are in use now: their products stay
        mvc.perform(get("/bullet-lots/" + setup.bulletLot() + "/edit").with(user("load-user")))
                .andExpect(content().string(containsString("Aus diesem Los ist schon etwas gemacht.")));
        mvc.perform(get("/casing-lots/" + setup.casingLot() + "/edit").with(user("load-user")))
                .andExpect(content().string(containsString("Aus diesem Los ist schon etwas gemacht.")));
    }

    @Test
    void shouldLoadCasesOfFactoryAmmunitionWithoutCasing() throws Exception {
        Bench.Setup setup = bench.setup("factory-load-user");
        UUID lot = bench.factoryLot(setup.owner(), "RWS", "6.5 Creedmoor", "Match");
        UUID cases = bench.caseBatch(setup.owner(), lot, true, null, setup.rifle());

        // offered with what the cases are
        mvc.perform(get("/loads/new").with(user("factory-load-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("label=\"RWS Match 6.5 Creedmoor\"")));
        // the caliber has to fit the cases all the same
        mvc.perform(form("/loads", setup, "processedCase", cases.toString(),
                        "caliber", bench.caliber(".308 Winchester").toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Diese Hülsencharge hat nicht das gewählte Kaliber.")));

        mvc.perform(form("/loads", setup, "processedCase", cases.toString()))
                .andExpect(redirectedUrl("/loads"));
        Load load = only(setup.owner());
        // no casing: the case batch says what the cases are
        assertThat(load.getCasing()).isNull();
        assertThat(load.getProcessedCase()).isEqualTo(cases);
        mvc.perform(get("/loads").with(user("factory-load-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("RWS Match")));
        mvc.perform(get("/loads/" + load.getId() + "/edit").with(user("factory-load-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("RWS Match 6.5 Creedmoor")));

        mvc.perform(post("/cartridge-batches").with(user("factory-load-user")).with(csrf())
                        .param("load", load.getId().toString())
                        .param("quantity", "20").param("loadedOn", "2026-11-30"))
                .andExpect(redirectedUrl("/cartridge-batches"));
        assertThat(batches.findByOwnerAndLoad(setup.owner(), load.getId())).singleElement()
                .satisfies(batch -> assertThat(batch.getProcessedCase()).isEqualTo(cases));
    }

    @Test
    void shouldMakeTheCartridgesOfALoadOfItsLots() throws Exception {
        Bench.Setup setup = bench.setup("lots-load-user");
        Load load = bench.loadOfLots(setup, "42.5");
        UUID otherLot = bench.bulletLot(setup.owner(), bench.bullet(), "B2-lots-load-user");

        // the page does not ask for them, it tells them
        mvc.perform(get("/cartridge-batches/new").param("load", load.getId().toString()).with(user("lots-load-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Aus der Ladung")))
                .andExpect(content().string(containsString("Geschoss: Hornady ELD Match 140 gr")))
                .andExpect(content().string(containsString("Los B-lots-load-user")))
                .andExpect(content().string(not(containsString("<select id=\"bulletLot\""))));
        // whatever the request says
        mvc.perform(post("/cartridge-batches").with(user("lots-load-user")).with(csrf())
                        .param("load", load.getId().toString()).param("bulletLot", otherLot.toString())
                        .param("quantity", "20").param("loadedOn", "2026-11-30"))
                .andExpect(redirectedUrl("/cartridge-batches"));
        assertThat(batches.findByOwnerAndLoad(setup.owner(), load.getId())).singleElement().satisfies(batch -> {
            assertThat(batch.getProcessedCase()).isEqualTo(setup.caseBatch());
            assertThat(batch.getBulletLot()).isEqualTo(setup.bulletLot());
            assertThat(batch.getPowderLot()).isEqualTo(setup.powderLot());
            assertThat(batch.getPrimerLot()).isEqualTo(setup.primerLot());
        });

        // a lot that is used up by now makes no more cartridges
        var lot = bulletLots.findById(setup.bulletLot()).orElseThrow();
        lot.setUsedUp(true);
        bulletLots.save(lot);
        mvc.perform(post("/cartridge-batches").with(user("lots-load-user")).with(csrf())
                        .param("load", load.getId().toString())
                        .param("quantity", "20").param("loadedOn", "2026-11-30"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(RecipeChecks.USED_UP)));
    }

    @Test
    void shouldEditAndDeleteRecipeThatIsNotUsed() throws Exception {
        Bench.Setup setup = bench.setup("edit-load-user");
        mvc.perform(form("/loads", setup))
                .andExpect(status().is3xxRedirection());
        UUID id = only(setup.owner()).getId();

        mvc.perform(form("/loads/" + id, setup, "powderCharge", "43.1", "overallLength", "71.5",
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
                .andExpect(content().string(containsString(">TRG edit-load-user (6.5 Creedmoor)</td>")));
        mvc.perform(get("/loads/" + id + "/edit").with(user("edit-load-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Ladung bearbeiten")))
                .andExpect(content().string(containsString("value=\"43.1\"")))
                .andExpect(content().string(containsString("value=\"71.5\"")))
                .andExpect(content().string(containsString("selected=\"selected\">6.5 Creedmoor<")))
                .andExpect(content().string(containsString("selected=\"selected\">Vihtavuori N555 · P-edit-load-user<")))
                .andExpect(content().string(containsString("selected=\"selected\">TRG edit-load-user (6.5 Creedmoor)<")))
                .andExpect(content().string(containsString(">Speichern<")))
                .andExpect(content().string(not(containsString("als Kopie anlegen"))))
                .andExpect(content().string(containsString("In den Papierkorb")));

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

        // a load from before names products only
        mvc.perform(get("/loads/" + load.getId() + "/edit").with(user("locked-load-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("bleibt, wie sie ist")))
                .andExpect(content().string(containsString("Bisher ohne Chargen erfasst: <strong>Lapua Match 6.5 Creedmoor, "
                        + "Hornady ELD Match 140 gr (9.1 g), Vihtavuori N555, CCI BR-4</strong>")))
                .andExpect(content().string(containsString("href=\"/loads/new?copy=" + load.getId() + "\"")))
                .andExpect(content().string(containsString("disabled=\"disabled\"")))
                .andExpect(content().string(not(containsString(">Speichern<"))));
        mvc.perform(form("/loads/" + load.getId(), setup, "powderCharge", "45"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("bleibt, wie sie ist")));
        mvc.perform(post("/loads/" + load.getId() + "/delete").with(user("locked-load-user")).with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("error", containsString("kann nicht gelöscht werden")));
        assertThat(only(setup.owner()).getPowderCharge()).isEqualByComparingTo("0.002753953675");

        // a changed recipe starts as a copy; the lots of a load from before are chosen anew
        mvc.perform(get("/loads/new").param("copy", load.getId().toString()).with(user("locked-load-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Ladung anlegen")))
                .andExpect(content().string(containsString("value=\"42.5\"")))
                .andExpect(content().string(containsString("selected=\"selected\">6.5 Creedmoor<")))
                .andExpect(content().string(not(containsString("selected=\"selected\">Vihtavuori N555 · P-locked-load-user<"))))
                .andExpect(content().string(containsString(">Speichern<")));
        // the copy of a load of lots has them
        Load ofLots = bench.loadOfLots(setup, "43");
        mvc.perform(get("/loads/new").param("copy", ofLots.getId().toString()).with(user("locked-load-user")))
                .andExpect(content().string(containsString("selected=\"selected\">Vihtavuori N555 · P-locked-load-user<")));
        // not the load of somebody else
        bench.register("locked-load-stranger");
        mvc.perform(get("/loads/new").param("copy", load.getId().toString()).with(user("locked-load-stranger")))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("value=\"42.5\""))));
    }

    @Test
    void shouldTakePowderChargeInTheUnitOfTheUser() throws Exception {
        Bench.Setup setup = bench.setup("gram-load-user");
        UUID owner = setup.owner();
        AppUser user = appUserRepository.findById(owner).orElseThrow();
        user.setWeightUnit(WeightUnit.GRAM);
        appUserRepository.save(user);

        mvc.perform(get("/loads/new").with(user("gram-load-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(">g</span>")));
        mvc.perform(form("/loads", setup, "powderCharge", "2.75"))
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
        Bench.Setup setup = bench.setup("load-owner-a");
        UUID owner = setup.owner();
        mvc.perform(form("/loads", setup))
                .andExpect(status().is3xxRedirection());
        UUID id = only(owner).getId();
        Bench.Setup other = bench.setup("load-owner-b");

        mvc.perform(get("/loads").with(user("load-owner-b")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Du hast noch keine Ladung angelegt.")));
        mvc.perform(get("/loads/" + id + "/edit").with(user("load-owner-b")))
                .andExpect(status().isOk())
                // everybody may look at it, only its owner or an administrator may change it
                .andExpect(content().string(containsString("Du kannst ihn ansehen, aber nicht ändern.")));
        mvc.perform(form("/loads/" + id, other, "powderCharge", "50"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/loads/" + id + "/delete").with(user("load-owner-b")).with(csrf()))
                .andExpect(status().isForbidden());
        // nor are the lots of somebody else
        mvc.perform(form("/loads", other, "processedCase", setup.caseBatch().toString(),
                        "bulletLot", setup.bulletLot().toString(), "powderLot", setup.powderLot().toString(),
                        "primerLot", setup.primerLot().toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Bitte eine Hülsencharge aus der Liste wählen.")))
                .andExpect(content().string(containsString("Bitte ein Geschoss-Los aus der Liste wählen.")))
                .andExpect(content().string(containsString("Bitte ein Pulver-Los aus der Liste wählen.")))
                .andExpect(content().string(containsString("Bitte ein Zündhütchen-Los aus der Liste wählen.")));

        assertThat(only(owner).getPowderCharge()).isEqualByComparingTo("0.002753953675");
        assertThat(repository.findByOwner(other.owner())).isEmpty();
    }

    @Test
    void shouldRejectInvalidRecipes() throws Exception {
        Bench.Setup setup = bench.setup("strict-load-user");
        UUID owner = setup.owner();
        UUID foreignRifle = bench.rifle(bench.register("strict-load-stranger"), "Foreign rifle");

        mvc.perform(post("/loads").with(user("strict-load-user")).with(csrf())
                        .param("caliber", "").param("processedCase", "").param("bulletLot", "").param("powderLot", "")
                        .param("primerLot", "")
                        .param("powderCharge", "").param("overallLength", ""))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("Bitte ein Kaliber"))))
                .andExpect(content().string(containsString("Bitte eine Hülsencharge wählen.")))
                .andExpect(content().string(containsString("Bitte ein Geschoss-Los wählen.")))
                .andExpect(content().string(containsString("Bitte ein Pulver-Los wählen.")))
                .andExpect(content().string(containsString("Bitte ein Zündhütchen-Los wählen.")))
                .andExpect(content().string(containsString("Bitte die Pulverladung angeben.")))
                .andExpect(content().string(containsString("Bitte die Patronenlänge angeben.")));

        mvc.perform(form("/loads", setup,
                        "powderCharge", "0", "overallLength", "-1", "baseToOgive", "0"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Die Pulverladung muss größer als 0 sein.")))
                .andExpect(content().string(containsString("Die Patronenlänge muss größer als 0 sein.")))
                .andExpect(content().string(containsString("Das Maß muss größer als 0 sein.")))
                // what was chosen is kept
                .andExpect(content().string(containsString("selected=\"selected\">Vihtavuori N555 · P-strict-load-user<")));

        // ids that are no lot of that kind, and the rifle of somebody else
        mvc.perform(form("/loads", setup,
                        "processedCase", setup.bulletLot().toString(), "bulletLot", setup.powderLot().toString(),
                        "powderLot", setup.primerLot().toString(), "primerLot", UUID.randomUUID().toString(),
                        "rifle", foreignRifle.toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Bitte eine Hülsencharge aus der Liste wählen.")))
                .andExpect(content().string(containsString("Bitte ein Geschoss-Los aus der Liste wählen.")))
                .andExpect(content().string(containsString("Bitte ein Pulver-Los aus der Liste wählen.")))
                .andExpect(content().string(containsString("Bitte ein Zündhütchen-Los aus der Liste wählen.")))
                .andExpect(content().string(containsString("Bitte eine Waffe aus der Liste wählen.")))
                .andExpect(content().string(not(containsString("Foreign rifle"))));

        // the case batch must have the caliber chosen first, the bullet fit the caliber of the cases
        UUID winchester = bench.caseBatch(owner, bench.casingLot(owner, bench.casing("Lapua", ".308 Winchester"),
                "C308-strict-load-user"), true, null, null);
        mvc.perform(form("/loads", setup, "processedCase", winchester.toString(),
                        "caliber", bench.creedmoor().toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Diese Hülsencharge hat nicht das gewählte Kaliber.")));
        mvc.perform(form("/loads", setup,
                        "bulletLot", bench.bulletLot(owner, bench.bullet("73"), "B73-strict-load-user").toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Dieses Geschoss passt nicht zum Kaliber.")));

        // only completed case batches and lots that are not used up
        UUID open = bench.caseBatch(owner, setup.casingLot(), false, null, null);
        mvc.perform(form("/loads", setup, "processedCase", open.toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Diese Hülsencharge ist noch in Bearbeitung.")));
        var lot = bulletLots.findById(setup.bulletLot()).orElseThrow();
        lot.setUsedUp(true);
        bulletLots.save(lot);
        mvc.perform(form("/loads", setup))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(RecipeChecks.USED_UP)));

        // cases sized for one rifle don't go with a load for another one
        UUID otherRifle = bench.rifle(owner, "Other strict-load-user");
        UUID fixed = bench.caseBatch(owner, setup.casingLot(), true, de.tho.reloading.utility.Calibration.NECK,
                setup.rifle());
        mvc.perform(form("/loads", setup, "processedCase", fixed.toString(), "rifle", otherRifle.toString(),
                        "bulletLot", bench.bulletLot(owner, bench.bullet(), "B2-strict-load-user").toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Diese Hülsen sind teilkalibriert für TRG strict-load-user")));

        mvc.perform(post("/loads").with(user("strict-load-user"))
                        .param("processedCase", setup.caseBatch().toString()).param("powderCharge", "42.5"))
                .andExpect(status().isForbidden());

        assertThat(repository.findByOwner(owner)).isEmpty();
    }
}
