package de.tho.reloading.web;

import de.tho.reloading.entity.Bullet;
import de.tho.reloading.entity.BulletLot;
import de.tho.reloading.entity.CasingLot;
import de.tho.reloading.entity.ProcessedCase;
import de.tho.reloading.repository.BulletLotRepository;
import de.tho.reloading.repository.BulletRepository;
import de.tho.reloading.repository.CaliberRepository;
import de.tho.reloading.repository.CasingLotRepository;
import de.tho.reloading.repository.CasingRepository;
import de.tho.reloading.repository.ManufacturerRepository;
import de.tho.reloading.repository.PowderLotRepository;
import de.tho.reloading.repository.PowderRepository;
import de.tho.reloading.repository.PrimerLotRepository;
import de.tho.reloading.repository.PrimerRepository;
import de.tho.reloading.repository.ProcessedCaseRepository;
import de.tho.reloading.user.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.time.LocalDate;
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
 * Lots are user data: every user only sees and changes their own. The four kinds share one implementation,
 * so the casing lots are tested in depth and the others once.
 * The tests share one database and are not rolled back, so every test uses its own users.
 */
@SpringBootTest
@Testcontainers
class LotPagesTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserService userService;

    @Autowired
    private ManufacturerRepository manufacturerRepository;

    @Autowired
    private CaliberRepository caliberRepository;

    @Autowired
    private CasingRepository casingRepository;

    @Autowired
    private BulletRepository bulletRepository;

    @Autowired
    private PowderRepository powderRepository;

    @Autowired
    private PrimerRepository primerRepository;

    @Autowired
    private CasingLotRepository casingLotRepository;

    @Autowired
    private BulletLotRepository bulletLotRepository;

    @Autowired
    private PowderLotRepository powderLotRepository;

    @Autowired
    private PrimerLotRepository primerLotRepository;

    @Autowired
    private ProcessedCaseRepository processedCaseRepository;

    private MockMvc mvc;
    private UUID lapuaCreedmoor;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        UUID lapua = manufacturerRepository.findByName("Lapua").orElseThrow().getId();
        UUID creedmoor = caliberRepository.findByName("6.5 Creedmoor").orElseThrow().getId();
        lapuaCreedmoor = casingRepository.findByManufacturer(lapua).stream()
                .filter(casing -> casing.getCaliber().equals(creedmoor))
                .findFirst().orElseThrow().getId();
    }

    private UUID register(String subject) {
        return userService.register(subject, subject).getId();
    }

    /** Creates a casing lot through the form and returns it. */
    private CasingLot createCasingLot(String subject, String lotNumber) throws Exception {
        UUID owner = register(subject);
        mvc.perform(post("/casing-lots").with(user(subject)).with(csrf())
                        .param("product", lapuaCreedmoor.toString()).param("lotNumber", lotNumber))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/casing-lots"));
        return casingLotRepository.findByOwnerAndCasingAndLotNumber(owner, lapuaCreedmoor, lotNumber).orElseThrow();
    }

    @Test
    void shouldTakeCasesOfFactoryAmmunitionWithoutLotNumber() throws Exception {
        UUID owner = register("factory-lot-user");

        // whatever is typed as lot number is dropped
        mvc.perform(post("/casing-lots").with(user("factory-lot-user")).with(csrf())
                        .param("product", lapuaCreedmoor.toString()).param("kind", "FACTORY_AMMUNITION")
                        .param("lotNumber", "ignored"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/casing-lots"));

        CasingLot lot = casingLotRepository.findByOwner(owner).getFirst();
        assertThat(lot.getLotNumber()).isNull();
        assertThat(lot.isFactoryAmmunition()).isTrue();
        mvc.perform(get("/casing-lots").with(user("factory-lot-user")))
                .andExpect(status().isOk())
                // no lot number: says so, instead of the comment
                .andExpect(content().string(containsString(">ohne (Werksmunition)</span>")));
        mvc.perform(get("/casing-lots/" + lot.getId() + "/edit").with(user("factory-lot-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Aus verschossener Werksmunition")));
    }

    @Test
    void shouldTakeFactoryAmmunitionByManufacturerAndCaliberWithoutCasing() throws Exception {
        UUID owner = register("free-factory-lot-user");
        UUID rws = manufacturerRepository.findByName("RWS").orElseThrow().getId();
        UUID winchester = caliberRepository.findByName(".308 Winchester").orElseThrow().getId();

        mvc.perform(get("/casing-lots/new").with(user("free-factory-lot-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Hersteller der Munition")));
        // neither a casing nor what the ammunition was
        mvc.perform(post("/casing-lots").with(user("free-factory-lot-user")).with(csrf())
                        .param("kind", "FACTORY_AMMUNITION"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Bitte eine Hülse wählen oder den Hersteller der Munition angeben.")))
                .andExpect(content().string(containsString("Bitte eine Hülse wählen oder das Kaliber der Munition angeben.")));
        mvc.perform(post("/casing-lots").with(user("free-factory-lot-user")).with(csrf())
                        .param("kind", "FACTORY_AMMUNITION").param("manufacturer", UUID.randomUUID().toString())
                        .param("caliber", winchester.toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Bitte einen Hersteller aus der Liste wählen.")));
        // bought cases always are a casing
        mvc.perform(post("/casing-lots").with(user("free-factory-lot-user")).with(csrf())
                        .param("kind", "KNOWN").param("lotNumber", "X1")
                        .param("manufacturer", rws.toString()).param("caliber", winchester.toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Bitte ein Produkt wählen.")));
        assertThat(casingLotRepository.findByOwner(owner)).isEmpty();

        mvc.perform(post("/casing-lots").with(user("free-factory-lot-user")).with(csrf())
                        .param("kind", "FACTORY_AMMUNITION").param("manufacturer", rws.toString())
                        .param("caliber", winchester.toString()).param("designation", " HIT Short Rifle "))
                .andExpect(redirectedUrl("/casing-lots"));
        CasingLot lot = casingLotRepository.findByOwner(owner).getFirst();
        assertThat(lot.getCasing()).isNull();
        assertThat(lot.getManufacturer()).isEqualTo(rws);
        assertThat(lot.getCaliber()).isEqualTo(winchester);
        assertThat(lot.getDesignation()).isEqualTo("HIT Short Rifle");
        mvc.perform(get("/casing-lots").with(user("free-factory-lot-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("RWS HIT Short Rifle .308 Winchester")));
        mvc.perform(get("/casing-lots/" + lot.getId() + "/edit").with(user("free-factory-lot-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("value=\"HIT Short Rifle\"")))
                .andExpect(content().string(containsString(">.308 Winchester</option>")));

        // with a casing chosen, the casing says what the cases are
        mvc.perform(post("/casing-lots/" + lot.getId()).with(user("free-factory-lot-user")).with(csrf())
                        .param("kind", "FACTORY_AMMUNITION").param("product", lapuaCreedmoor.toString())
                        .param("manufacturer", rws.toString()).param("caliber", winchester.toString())
                        .param("designation", "HIT Short Rifle"))
                .andExpect(redirectedUrl("/casing-lots"));
        CasingLot changed = casingLotRepository.findById(lot.getId()).orElseThrow();
        assertThat(changed.getCasing()).isEqualTo(lapuaCreedmoor);
        assertThat(changed.getManufacturer()).isNull();
        assertThat(changed.getCaliber()).isNull();
        assertThat(changed.getDesignation()).isNull();
    }

    @Test
    void shouldNeedNotesForAnUnknownLotNumber() throws Exception {
        UUID owner = register("unknown-lot-user");

        mvc.perform(post("/casing-lots").with(user("unknown-lot-user")).with(csrf())
                        .param("product", lapuaCreedmoor.toString()).param("kind", "UNKNOWN").param("notes", " "))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Ohne Losnummer bitte im Kommentar festhalten")));
        assertThat(casingLotRepository.findByOwner(owner)).isEmpty();

        mvc.perform(post("/casing-lots").with(user("unknown-lot-user")).with(csrf())
                        .param("product", lapuaCreedmoor.toString()).param("kind", "UNKNOWN")
                        .param("notes", "vom Stand, gemischt"))
                .andExpect(status().is3xxRedirection());

        CasingLot lot = casingLotRepository.findByOwner(owner).getFirst();
        assertThat(lot.getLotNumber()).isNull();
        assertThat(lot.isFactoryAmmunition()).isFalse();
        assertThat(lot.describe()).isEqualTo("Losnummer unbekannt – vom Stand, gemischt");

        // bought cases still need their lot number
        mvc.perform(post("/casing-lots").with(user("unknown-lot-user")).with(csrf())
                        .param("product", lapuaCreedmoor.toString()).param("kind", "KNOWN").param("lotNumber", ""))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Bitte eine Losnummer angeben.")));
    }

    @Test
    void shouldTakeBulletLotsWithAnUnknownLotNumberButNotFromFactoryAmmunition() throws Exception {
        UUID owner = register("unknown-bullet-lot-user");
        String bullet = bulletRepository.findByName("Scenar-L").getFirst().getId().toString();

        mvc.perform(get("/bullet-lots/new").with(user("unknown-bullet-lot-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Losnummer unbekannt, Kommentar ist Pflicht")))
                .andExpect(content().string(not(containsString("Werksmunition"))));
        mvc.perform(post("/bullet-lots").with(user("unknown-bullet-lot-user")).with(csrf())
                        .param("product", bullet).param("kind", "UNKNOWN"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Ohne Losnummer bitte im Kommentar festhalten")));
        // not an origin of bullets: treated like a lot with a lot number, which is missing
        mvc.perform(post("/bullet-lots").with(user("unknown-bullet-lot-user")).with(csrf())
                        .param("product", bullet).param("kind", "FACTORY_AMMUNITION"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Bitte eine Losnummer angeben.")));
        assertThat(bulletLotRepository.findByOwner(owner)).isEmpty();

        mvc.perform(post("/bullet-lots").with(user("unknown-bullet-lot-user")).with(csrf())
                        .param("product", bullet).param("kind", "UNKNOWN").param("notes", "Restposten, lose Tüte"))
                .andExpect(status().is3xxRedirection());

        BulletLot lot = bulletLotRepository.findByOwner(owner).getFirst();
        assertThat(lot.getLotNumber()).isNull();
        assertThat(lot.describe()).isEqualTo("Losnummer unbekannt – Restposten, lose Tüte");
        mvc.perform(get("/bullet-lots").with(user("unknown-bullet-lot-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(">ohne</span>")))
                .andExpect(content().string(containsString("<td>Restposten, lose Tüte</td>")));

        // powder and primer lots always have a lot number
        mvc.perform(get("/powder-lots/new").with(user("unknown-bullet-lot-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("Losnummer unbekannt"))));
    }

    @Test
    void shouldShowEmptyListAndFormWithProductsByManufacturer() throws Exception {
        register("empty-lot-user");

        mvc.perform(get("/casing-lots").with(user("empty-lot-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Du hast noch kein Hülsen-Los angelegt.")))
                .andExpect(content().string(containsString("href=\"/casing-lots/new\"")))
                .andExpect(content().string(containsString("aria-current=\"page\">Hülsen-Lose<")));
        mvc.perform(get("/casing-lots/new").with(user("empty-lot-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Hülsen-Los anlegen")))
                // products are searched, see SearchPagesTest
                .andExpect(content().string(containsString("data-search=\"/search/casings\"")))
                .andExpect(content().string(containsString("src=\"/js/search-select.js\"")))
                .andExpect(content().string(not(containsString("Endgültig löschen"))));
    }

    @Test
    void shouldCreateEditAndDeleteOwnCasingLot() throws Exception {
        CasingLot lot = createCasingLot("lot-user", "L-2026-001");
        assertThat(lot.getOwner()).isEqualTo(register("lot-user"));

        mvc.perform(get("/casing-lots").with(user("lot-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<td>Lapua Match 6.5 Creedmoor</td>")))
                .andExpect(content().string(containsString("<td>L-2026-001</td>")))
                .andExpect(content().string(containsString("Einträge 1–1 von 1")));

        mvc.perform(get("/casing-lots/" + lot.getId() + "/edit").with(user("lot-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Hülsen-Los bearbeiten")))
                .andExpect(content().string(containsString("value=\"L-2026-001\"")))
                .andExpect(content().string(containsString("selected=\"selected\">Lapua Match 6.5 Creedmoor<")))
                .andExpect(content().string(containsString("Endgültig löschen")));

        mvc.perform(post("/casing-lots/" + lot.getId()).with(user("lot-user")).with(csrf())
                        .param("product", lapuaCreedmoor.toString()).param("lotNumber", " L-2026-002 "))
                .andExpect(status().is3xxRedirection());
        assertThat(casingLotRepository.findByIdAndOwner(lot.getId(), lot.getOwner()).orElseThrow().getLotNumber())
                .isEqualTo("L-2026-002");

        mvc.perform(post("/casing-lots/" + lot.getId() + "/delete").with(user("lot-user")).with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/casing-lots"));
        assertThat(casingLotRepository.findByOwner(lot.getOwner())).isEmpty();
    }

    @Test
    void shouldHideLotsFromOtherUsers() throws Exception {
        CasingLot lot = createCasingLot("lot-owner-a", "SECRET-1");
        UUID other = register("lot-owner-b");

        // lists show the own data unless everybody's is asked for
        mvc.perform(get("/casing-lots").with(user("lot-owner-b")))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("SECRET-1"))));
        mvc.perform(get("/casing-lots").param("scope", "all").with(user("lot-owner-b")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("SECRET-1")))
                .andExpect(content().string(containsString(">lot-owner-a</td>")));
        mvc.perform(get("/casing-lots/" + lot.getId() + "/edit").with(user("lot-owner-b")))
                .andExpect(status().isOk())
                // everybody may look at it, only its owner or an administrator may change it
                .andExpect(content().string(containsString("Du kannst ihn ansehen, aber nicht ändern.")));
        mvc.perform(post("/casing-lots/" + lot.getId()).with(user("lot-owner-b")).with(csrf())
                        .param("product", lapuaCreedmoor.toString()).param("lotNumber", "TAKEN"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/casing-lots/" + lot.getId() + "/delete").with(user("lot-owner-b")).with(csrf()))
                .andExpect(status().isForbidden());

        assertThat(casingLotRepository.findByIdAndOwner(lot.getId(), lot.getOwner()).orElseThrow().getLotNumber())
                .isEqualTo("SECRET-1");
        assertThat(casingLotRepository.findByOwner(other)).isEmpty();

        // the same lot number is fine for another owner
        createCasingLot("lot-owner-b", "SECRET-1");
    }

    @Test
    void shouldRejectInvalidUnknownAndDuplicateLots() throws Exception {
        createCasingLot("strict-lot-user", "DUP-1");

        mvc.perform(post("/casing-lots").with(user("strict-lot-user")).with(csrf())
                        .param("product", "").param("lotNumber", " "))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Bitte ein Produkt wählen.")))
                .andExpect(content().string(containsString("Bitte eine Losnummer angeben.")));

        // an id that is no casing, e.g. taken from another list
        mvc.perform(post("/casing-lots").with(user("strict-lot-user")).with(csrf())
                        .param("product", UUID.randomUUID().toString()).param("lotNumber", "X-1"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Bitte ein Produkt aus der Liste wählen.")));

        mvc.perform(post("/casing-lots").with(user("strict-lot-user")).with(csrf())
                        .param("product", lapuaCreedmoor.toString()).param("lotNumber", "dup-1"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("bereits angelegt")));

        mvc.perform(post("/casing-lots").with(user("strict-lot-user"))
                        .param("product", lapuaCreedmoor.toString()).param("lotNumber", "NO-TOKEN"))
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldNotDeleteLotThatIsInUse() throws Exception {
        CasingLot lot = createCasingLot("used-lot-user", "USED-1");
        ProcessedCase batch = new ProcessedCase();
        batch.setOwner(lot.getOwner());
        batch.setCasingLot(lot.getId());
        batch.setQuantity(50);
        batch.setProcessedOn(LocalDate.of(2026, 11, 1));
        batch.setTimesFired(0);
        batch.setCaseLength(new BigDecimal("0.0486"));
        processedCaseRepository.save(batch);

        mvc.perform(post("/casing-lots/" + lot.getId() + "/delete").with(user("used-lot-user")).with(csrf()))
                .andExpect(status().is3xxRedirection());

        assertThat(casingLotRepository.findByIdAndOwner(lot.getId(), lot.getOwner())).isPresent();
    }

    @Test
    void shouldManageBulletPowderAndPrimerLots() throws Exception {
        UUID owner = register("all-lots-user");
        UUID hornady = manufacturerRepository.findByName("Hornady").orElseThrow().getId();
        Bullet bullet = bulletRepository.findByName("ELD Match").stream()
                .filter(each -> each.getManufacturer().equals(hornady))
                .filter(each -> each.getWeight().subtract(new BigDecimal("0.0090718474")).abs()
                        .compareTo(new BigDecimal("0.000001")) < 0)
                .findFirst().orElseThrow();
        UUID powder = powderRepository.findByName("N555").getFirst().getId();
        UUID primer = primerRepository.findByName("BR-4").getFirst().getId();

        mvc.perform(get("/bullet-lots/new").with(user("all-lots-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Geschoss-Los anlegen")))
                .andExpect(content().string(containsString("data-search=\"/search/bullets\"")));
        mvc.perform(post("/bullet-lots").with(user("all-lots-user")).with(csrf())
                        .param("product", bullet.getId().toString()).param("lotNumber", "B-1"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/bullet-lots"));
        mvc.perform(get("/bullet-lots").with(user("all-lots-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<td>Hornady ELD Match, .264 in (6.71 mm), 140 gr (9.1 g)</td>")))
                .andExpect(content().string(containsString("aria-current=\"page\">Geschoss-Lose<")));
        assertThat(bulletLotRepository.findByOwnerAndBulletAndLotNumber(owner, bullet.getId(), "B-1")).isPresent();

        mvc.perform(post("/powder-lots").with(user("all-lots-user")).with(csrf())
                        .param("product", powder.toString()).param("lotNumber", "P-1"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/powder-lots"));
        mvc.perform(get("/powder-lots").with(user("all-lots-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<td>Vihtavuori N555</td>")));
        assertThat(powderLotRepository.findByOwnerAndPowderAndLotNumber(owner, powder, "P-1")).isPresent();

        mvc.perform(post("/primer-lots").with(user("all-lots-user")).with(csrf())
                        .param("product", primer.toString()).param("lotNumber", "Z-1"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/primer-lots"));
        mvc.perform(get("/primer-lots").with(user("all-lots-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<td>CCI BR-4 (Small Rifle)</td>")));
        assertThat(primerLotRepository.findByOwnerAndPrimerAndLotNumber(owner, primer, "Z-1")).isPresent();

        // a powder is no bullet
        mvc.perform(post("/bullet-lots").with(user("all-lots-user")).with(csrf())
                        .param("product", powder.toString()).param("lotNumber", "WRONG"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Bitte ein Produkt aus der Liste wählen.")));
    }

    @Test
    void shouldLinkLotsOnTheStartPage() throws Exception {
        register("start-lot-user");

        mvc.perform(get("/").with(user("start-lot-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("href=\"/casing-lots\"")))
                .andExpect(content().string(containsString("href=\"/bullet-lots\"")))
                .andExpect(content().string(containsString("href=\"/powder-lots\"")))
                .andExpect(content().string(containsString("href=\"/primer-lots\"")));
    }

    @Test
    void shouldTellThePackageAndKeepALotThatIsUsedUp() throws Exception {
        CasingLot lot = createCasingLot("used-up-lot-user", "U-1");
        String url = "/casing-lots/" + lot.getId();

        // the size of the package: a count, for powder grams
        mvc.perform(post(url).with(user("used-up-lot-user")).with(csrf())
                        .param("product", lapuaCreedmoor.toString()).param("lotNumber", "U-1").param("packageSize", "100.5"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Die Anzahl ist eine ganze Zahl.")));
        mvc.perform(post(url).with(user("used-up-lot-user")).with(csrf())
                        .param("product", lapuaCreedmoor.toString()).param("lotNumber", "U-1").param("packageSize", "100"))
                .andExpect(status().is3xxRedirection());
        assertThat(casingLotRepository.findById(lot.getId()).orElseThrow().getPackageQuantity()).isEqualTo(100);
        mvc.perform(get("/casing-lots").with(user("used-up-lot-user")))
                .andExpect(content().string(containsString(">100 Stück</td>")));
        mvc.perform(get("/processed-cases/new").with(user("used-up-lot-user")))
                .andExpect(content().string(containsString(">U-1<")));

        // used up: marked, not offered any more, and it stays as it is
        mvc.perform(post(url + "/used-up").with(user("used-up-lot-user")).with(csrf()))
                .andExpect(redirectedUrl(url + "/edit"));
        assertThat(casingLotRepository.findById(lot.getId()).orElseThrow().isUsedUp()).isTrue();
        mvc.perform(get("/casing-lots").with(user("used-up-lot-user")))
                .andExpect(content().string(containsString(">verladen</span>")));
        mvc.perform(get(url + "/edit").with(user("used-up-lot-user")))
                .andExpect(content().string(containsString("Wieder vorrätig")))
                .andExpect(content().string(not(containsString(">Speichern</button>"))));
        mvc.perform(get("/processed-cases/new").with(user("used-up-lot-user")))
                .andExpect(content().string(not(containsString(">U-1<"))));
        mvc.perform(post("/processed-cases").with(user("used-up-lot-user")).with(csrf())
                        .param("casingLot", lot.getId().toString()).param("quantity", "50").param("timesFired", "0"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Dieses Los ist verladen.")));
        mvc.perform(post(url).with(user("used-up-lot-user")).with(csrf())
                        .param("product", lapuaCreedmoor.toString()).param("lotNumber", "CHANGED"))
                .andExpect(status().isOk());
        assertThat(casingLotRepository.findById(lot.getId()).orElseThrow().getLotNumber()).isEqualTo("U-1");

        // back in stock
        mvc.perform(post(url + "/in-stock").with(user("used-up-lot-user")).with(csrf()))
                .andExpect(redirectedUrl(url + "/edit"));
        assertThat(casingLotRepository.findById(lot.getId()).orElseThrow().isUsedUp()).isFalse();
        register("used-up-stranger");
        mvc.perform(post(url + "/used-up").with(user("used-up-stranger")).with(csrf()))
                .andExpect(status().isForbidden());
    }
}
