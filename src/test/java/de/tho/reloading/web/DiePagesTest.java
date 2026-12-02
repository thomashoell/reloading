package de.tho.reloading.web;

import de.tho.reloading.entity.CartridgeBatch;
import de.tho.reloading.entity.Die;
import de.tho.reloading.entity.Load;
import de.tho.reloading.repository.CartridgeBatchRepository;
import de.tho.reloading.repository.DieRepository;
import de.tho.reloading.repository.SeatingStemRepository;
import de.tho.reloading.utility.Calibration;
import de.tho.reloading.utility.DieKind;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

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
 * Dies are user data: what a user owns, of a kind that decides where it is chosen. A die that was used keeps what
 * it is. The tests share one database and are not rolled back, so every test uses its own users.
 */
@SpringBootTest
@Testcontainers
@Import(Bench.class)
class DiePagesTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private Bench bench;

    @Autowired
    private DieRepository repository;

    @Autowired
    private CartridgeBatchRepository batchRepository;

    @Autowired
    private SeatingStemRepository stems;

    @Autowired
    private de.tho.reloading.repository.DiePartRepository parts;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void shouldKeepWhatEachKindNeeds() throws Exception {
        UUID owner = bench.register("die-user");
        String hornady = bench.manufacturer("Hornady").toString();
        String creedmoor = bench.creedmoor().toString();

        // a sizing die needs its caliber and how it sizes
        mvc.perform(post("/dies").with(user("die-user")).with(csrf())
                        .param("kind", "SIZING").param("manufacturer", hornady).param("model", "Match Grade Bushing"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Bitte ein Kaliber wählen.")))
                .andExpect(content().string(containsString("Bitte wählen, wie die Matrize kalibriert.")));
        mvc.perform(post("/dies").with(user("die-user")).with(csrf())
                        .param("kind", "SIZING").param("manufacturer", hornady).param("model", " Match Grade Bushing ")
                        .param("caliber", creedmoor).param("calibration", "SHOULDER_AND_NECK").param("bushing", "true"))
                .andExpect(redirectedUrl("/dies"));
        // an expander die without caliber; what only counts for sizing dies is dropped
        mvc.perform(post("/dies").with(user("die-user")).with(csrf())
                        .param("kind", "EXPANDER").param("manufacturer", hornady).param("model", "Mandrel Die")
                        .param("calibration", "FULL").param("bushing", "true"))
                .andExpect(redirectedUrl("/dies"));

        assertThat(repository.findByOwnerAndKind(owner, DieKind.SIZING)).singleElement().satisfies(die -> {
            assertThat(die.getModel()).isEqualTo("Match Grade Bushing");
            assertThat(die.getCalibration()).isEqualTo(Calibration.SHOULDER_AND_NECK);
            assertThat(die.isBushing()).isTrue();
        });
        assertThat(repository.findByOwnerAndKind(owner, DieKind.EXPANDER)).singleElement().satisfies(die -> {
            assertThat(die.getCaliber()).isNull();
            assertThat(die.getCalibration()).isNull();
            assertThat(die.isBushing()).isFalse();
        });

        // a tab per kind, the first with dies is shown
        mvc.perform(get("/dies").with(user("die-user")))
                .andExpect(content().string(containsString("aria-current=\"page\">\n                <span>Kalibriermatrizen</span>")))
                .andExpect(content().string(containsString("Schulter und Hals, Bushing")))
                .andExpect(content().string(containsString("Dornmatrizen")))
                .andExpect(content().string(not(containsString("Mandrel Die"))));
        mvc.perform(get("/dies").param("kind", "EXPANDER").with(user("die-user")))
                .andExpect(content().string(containsString("Mandrel Die")))
                .andExpect(content().string(not(containsString("Match Grade Bushing"))))
                .andExpect(content().string(containsString("Dornmatrize anlegen")));

        // the same die twice
        mvc.perform(post("/dies").with(user("die-user")).with(csrf())
                        .param("kind", "EXPANDER").param("manufacturer", hornady).param("model", "mandrel die"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("hast du bereits angelegt")));

        // the makers of dies are master data; one may be unknown
        assertThat(bench.manufacturer("Redding")).isNotNull();
        assertThat(bench.manufacturer("Triebel")).isNotNull();
        mvc.perform(post("/dies").with(user("die-user")).with(csrf())
                        .param("kind", "CRIMP").param("manufacturer", "").param("model", "Old crimp die")
                        .param("caliber", creedmoor))
                .andExpect(redirectedUrl("/dies"));
        assertThat(repository.findByOwnerAndKind(owner, DieKind.CRIMP)).singleElement()
                .satisfies(die -> assertThat(die.getManufacturer()).isNull());
        mvc.perform(get("/dies/new").with(user("die-user")))
                .andExpect(content().string(containsString("<option value=\"\">-- ohne --</option>")))
                .andExpect(content().string(containsString(">Redding<")));
        mvc.perform(get("/dies").param("kind", "CRIMP").with(user("die-user")))
                .andExpect(content().string(containsString("Old crimp die")));
    }

    @Test
    void shouldOfferEachKindWhereItIsUsedAndKeepUsedDies() throws Exception {
        Bench.Setup setup = bench.setup("used-die-user");
        UUID seating = bench.die(setup.owner(), DieKind.SEATING, null, false);
        UUID sizing = bench.die(setup.owner(), DieKind.SIZING, Calibration.FULL, false);
        Load load = bench.load(setup, "42.5");

        // seating and crimp dies are chosen with the cartridges, not with the cases
        mvc.perform(get("/cartridge-batches/new").param("load", load.getId().toString()).with(user("used-die-user")))
                .andExpect(content().string(containsString("Hornady SEATING, 6.5 Creedmoor")))
                .andExpect(content().string(not(containsString("Hornady SIZING"))));
        mvc.perform(get("/processed-cases/new").with(user("used-die-user")))
                .andExpect(content().string(containsString("Hornady SIZING FULL")))
                .andExpect(content().string(not(containsString("Hornady SEATING"))));

        mvc.perform(post("/cartridge-batches").with(user("used-die-user")).with(csrf())
                        .param("load", load.getId().toString())
                        .param("processedCase", setup.caseBatch().toString())
                        .param("bulletLot", setup.bulletLot().toString())
                        .param("powderLot", setup.powderLot().toString())
                        .param("primerLot", setup.primerLot().toString())
                        .param("quantity", "20").param("loadedOn", "2026-11-30")
                        .param("seatingDie", seating.toString()))
                .andExpect(redirectedUrl("/cartridge-batches"));
        CartridgeBatch batch = batchRepository.findByOwnerAndLoad(setup.owner(), load.getId()).getFirst();
        assertThat(batch.getSeatingDie()).isEqualTo(seating);
        assertThat(batch.getCrimpDie()).isNull();
        mvc.perform(get("/cartridge-batches/" + batch.getId() + "/label").with(user("used-die-user")))
                .andExpect(content().string(containsString("Setzmatrize")));

        // a sizing die is no seating die
        mvc.perform(post("/cartridge-batches").with(user("used-die-user")).with(csrf())
                        .param("load", load.getId().toString())
                        .param("processedCase", setup.caseBatch().toString())
                        .param("bulletLot", setup.bulletLot().toString())
                        .param("powderLot", setup.powderLot().toString())
                        .param("primerLot", setup.primerLot().toString())
                        .param("quantity", "20").param("loadedOn", "2026-11-30")
                        .param("seatingDie", sizing.toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Bitte eine Setzmatrize aus der Liste wählen.")));

        // used: kind and caliber stay, the name can be corrected; it can't be deleted
        mvc.perform(post("/dies/" + seating).with(user("used-die-user")).with(csrf())
                        .param("kind", "CRIMP").param("manufacturer", bench.manufacturer("Hornady").toString())
                        .param("model", "Seater, Micrometer"))
                .andExpect(redirectedUrl("/dies"));
        Die stored = repository.findById(seating).orElseThrow();
        assertThat(stored.getKind()).isEqualTo(DieKind.SEATING);
        assertThat(stored.getCaliber()).isEqualTo(bench.creedmoor());
        assertThat(stored.getModel()).isEqualTo("Seater, Micrometer");
        mvc.perform(post("/dies/" + seating + "/delete").with(user("used-die-user")).with(csrf()))
                .andExpect(flash().attribute("error", containsString("wird noch verwendet")));

        // somebody else's die
        bench.register("die-stranger");
        mvc.perform(post("/dies/" + seating + "/delete").with(user("die-stranger")).with(csrf()))
                .andExpect(status().isForbidden());
        assertThat(repository.findById(seating)).isPresent();
        // unused: gone
        mvc.perform(post("/dies/" + sizing + "/delete").with(user("used-die-user")).with(csrf()))
                .andExpect(flash().attribute("success", containsString("Papierkorb")));
        assertThat(repository.findById(sizing)).isEmpty();
    }

    @Test
    void shouldTakeAStemOnlyWithADieForStemsAndHintWhetherItFits() throws Exception {
        Bench.Setup setup = bench.setup("stem-user");
        Load load = bench.load(setup, "42.5");
        String hornady = bench.manufacturer("Hornady").toString();

        // a stem for the bullet of the load, and one for another
        mvc.perform(post("/seating-stems").with(user("stem-user")).with(csrf())
                        .param("manufacturer", hornady).param("code", " R80 ")
                        .param("bullets", bench.bullet().toString()).param("bullets", ""))
                .andExpect(redirectedUrl("/seating-stems"));
        mvc.perform(post("/seating-stems").with(user("stem-user")).with(csrf())
                        .param("manufacturer", hornady).param("code", "R28")
                        .param("bullets", bench.bullet("73").toString()))
                .andExpect(redirectedUrl("/seating-stems"));
        mvc.perform(get("/seating-stems").with(user("stem-user")))
                .andExpect(content().string(containsString("R80")))
                .andExpect(content().string(containsString("Hornady ELD Match")));
        UUID fitting = stems.findByOwner(setup.owner()).stream().filter(stem -> stem.getCode().equals("R80"))
                .findFirst().orElseThrow().getId();
        UUID other = stems.findByOwner(setup.owner()).stream().filter(stem -> stem.getCode().equals("R28"))
                .findFirst().orElseThrow().getId();
        assertThat(stems.findById(fitting).orElseThrow().getBullets()).hasSize(1);

        UUID plain = bench.die(setup.owner(), DieKind.SEATING, null, false);
        UUID crimp = bench.die(setup.owner(), DieKind.CRIMP, null, false);
        // a seating die that takes stems
        mvc.perform(post("/dies").with(user("stem-user")).with(csrf())
                        .param("kind", "SEATING").param("manufacturer", hornady).param("model", "Seater with stems")
                        .param("caliber", bench.creedmoor().toString()).param("interchangeableStem", "true"))
                .andExpect(redirectedUrl("/dies"));
        UUID stemDie = repository.findByOwnerAndKind(setup.owner(), DieKind.SEATING).stream()
                .filter(Die::isInterchangeableStem).findFirst().orElseThrow().getId();

        mvc.perform(get("/cartridge-batches/new").param("load", load.getId().toString()).with(user("stem-user")))
                .andExpect(content().string(containsString("Hornady R80 – für dieses Geschoss")))
                .andExpect(content().string(containsString("Hornady R28")));

        // no stem without a die that takes one
        mvc.perform(batch(setup, load, "seatingDie", plain.toString(), "seatingStem", fitting.toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Ein Setzstempel gehört zu einer Setzmatrize mit Wechselstempel.")));
        // another stem than the one for the bullet is taken, with a hint
        mvc.perform(batch(setup, load, "seatingDie", stemDie.toString(), "seatingStem", other.toString(),
                        "crimpDie", crimp.toString()))
                .andExpect(redirectedUrl("/cartridge-batches"))
                .andExpect(flash().attribute("success", containsString("Hinweis: Der Setzstempel R28 ist nicht für das Geschoss")));
        mvc.perform(batch(setup, load, "seatingDie", stemDie.toString(), "seatingStem", fitting.toString()))
                .andExpect(redirectedUrl("/cartridge-batches"))
                .andExpect(flash().attribute("success", not(containsString("Hinweis"))));

        // used: it stays
        mvc.perform(post("/seating-stems/" + other + "/delete").with(user("stem-user")).with(csrf()))
                .andExpect(flash().attribute("error", containsString("wird noch verwendet")));
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder batch(Bench.Setup setup,
                                                                                            Load load, String... changes) {
        var request = post("/cartridge-batches").with(user(setup.subject())).with(csrf())
                .param("load", load.getId().toString())
                .param("processedCase", setup.caseBatch().toString())
                .param("bulletLot", setup.bulletLot().toString())
                .param("powderLot", setup.powderLot().toString())
                .param("primerLot", setup.primerLot().toString())
                .param("quantity", "20").param("loadedOn", "2026-11-30");
        for (int i = 0; i < changes.length; i += 2) {
            request.param(changes[i], changes[i + 1]);
        }
        return request;
    }

    @Test
    void shouldKeepBushingsAndMandrelsInTabs() throws Exception {
        UUID owner = bench.register("part-user");
        String redding = bench.manufacturer("Redding").toString();

        // a bushing of .289 in, typed in millimeters as the inch field of the form sends it
        mvc.perform(post("/die-parts").with(user("part-user")).with(csrf())
                        .param("kind", "BUSHING").param("manufacturer", redding).param("diameter", "7.3406")
                        .param("name", " Titannitrid "))
                .andExpect(redirectedUrl("/die-parts?kind=BUSHING"));
        mvc.perform(post("/die-parts").with(user("part-user")).with(csrf())
                        .param("kind", "MANDREL").param("manufacturer", "").param("diameter", "6.668"))
                .andExpect(redirectedUrl("/die-parts?kind=MANDREL"));
        mvc.perform(post("/die-parts").with(user("part-user")).with(csrf())
                        .param("kind", "MANDREL").param("diameter", "0"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Der Durchmesser muss größer als 0 sein.")));
        mvc.perform(post("/die-parts").with(user("part-user")).with(csrf())
                        .param("kind", "MANDREL").param("diameter", "6.668"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("bereits angelegt")));

        mvc.perform(get("/die-parts").with(user("part-user")))
                .andExpect(content().string(containsString(".289 in (7.341 mm)")))
                .andExpect(content().string(containsString("Titannitrid")))
                .andExpect(content().string(not(containsString("6.668 mm"))));
        mvc.perform(get("/die-parts").param("kind", "MANDREL").with(user("part-user")))
                .andExpect(content().string(containsString("6.668 mm")));
        // offered with the case batch
        mvc.perform(get("/processed-cases/new").with(user("part-user")))
                .andExpect(content().string(containsString("Redding .289 in (7.341 mm), Titannitrid")))
                .andExpect(content().string(containsString("data-maker-of=\"sizingDie\"")))
                .andExpect(content().string(containsString("data-maker-of=\"expanderDie\"")))
                .andExpect(content().string(containsString("data-maker=\"" + redding + "\"")))
                .andExpect(content().string(containsString(">6.668 mm (0.2625 in)<")));
        assertThat(parts.findByOwnerAndKind(owner, de.tho.reloading.utility.DiePartKind.BUSHING)).singleElement()
                .satisfies(part -> assertThat(part.getDiameter()).isEqualByComparingTo("0.0073406"));
    }
}
