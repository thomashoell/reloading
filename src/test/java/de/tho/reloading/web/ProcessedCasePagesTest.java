package de.tho.reloading.web;

import de.tho.reloading.entity.Rifle;
import de.tho.reloading.entity.CartridgeBatch;
import de.tho.reloading.entity.CasingLot;
import de.tho.reloading.entity.Load;
import de.tho.reloading.entity.ProcessedCase;
import de.tho.reloading.repository.CaliberRepository;
import de.tho.reloading.repository.CartridgeBatchRepository;
import de.tho.reloading.repository.CasingLotRepository;
import de.tho.reloading.repository.CasingRepository;
import de.tho.reloading.repository.LoadRepository;
import de.tho.reloading.repository.ManufacturerRepository;
import de.tho.reloading.repository.ProcessedCaseRepository;
import de.tho.reloading.service.ProcessedCaseService;
import de.tho.reloading.utility.CaseStep;
import de.tho.reloading.repository.RifleRepository;
import de.tho.reloading.repository.StatisticsRepository;
import de.tho.reloading.utility.Calibration;
import de.tho.reloading.utility.DieKind;
import de.tho.reloading.utility.DiePartKind;
import de.tho.reloading.entity.DiePart;
import de.tho.reloading.repository.DiePartRepository;
import de.tho.reloading.user.UserService;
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

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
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
 * Case batches are user data: every user only sees and changes their own, and a batch can only use a casing lot
 * and a rifle of the same user.
 * The tests share one database and are not rolled back, so every test uses its own users.
 */
@SpringBootTest
@Testcontainers
@Import(Bench.class)
class ProcessedCasePagesTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

    @Autowired
    private CaseSources caseSources;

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
    private CasingLotRepository casingLotRepository;

    @Autowired
    private RifleRepository rifleRepository;

    @Autowired
    private ProcessedCaseRepository repository;

    @Autowired
    private ProcessedCaseService service;

    @Autowired
    private StatisticsRepository statistics;

    @Autowired
    private Bench bench;

    @Autowired
    private DiePartRepository diePartRepository;

    @Autowired
    private LoadRepository loadRepository;

    @Autowired
    private CartridgeBatchRepository cartridgeBatchRepository;

    private MockMvc mvc;
    private UUID lapua;
    private UUID creedmoor;
    private UUID lapuaCreedmoor;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lapua = manufacturerRepository.findByName("Lapua").orElseThrow().getId();
        creedmoor = caliberRepository.findByName("6.5 Creedmoor").orElseThrow().getId();
        lapuaCreedmoor = casingRepository.findByManufacturer(lapua).stream()
                .filter(casing -> casing.getCaliber().equals(creedmoor))
                .findFirst().orElseThrow().getId();
    }

    private UUID register(String subject) {
        return userService.register(subject, subject).getId();
    }

    private UUID casingLot(UUID owner, String lotNumber) {
        CasingLot lot = new CasingLot();
        lot.setOwner(owner);
        lot.setCasing(lapuaCreedmoor);
        lot.setLotNumber(lotNumber);
        return casingLotRepository.save(lot).getId();
    }

    private UUID rifle(UUID owner, String name) {
        Rifle rifle = new Rifle();
        rifle.setOwner(owner);
        rifle.setName(name);
        rifle.setManufacturer(lapua);
        rifle.setCaliber(creedmoor);
        return rifleRepository.save(rifle).getId();
    }

    /**
     * A valid form for new, unfired cases.
     *
     * @param changes pairs of parameter name and value that replace or extend the defaults
     */
    private MockHttpServletRequestBuilder form(String url, String subject, UUID lot, String... changes) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("casingLot", lot.toString());
        params.put("quantity", "50");
        params.put("timesFired", "0");
        params.put("caseLength", "48.51");
        for (int i = 0; i < changes.length; i += 2) {
            params.put(changes[i], changes[i + 1]);
        }
        MockHttpServletRequestBuilder request = post(url).with(user(subject)).with(csrf());
        params.forEach(request::param);
        return request;
    }

    private ProcessedCase only(UUID owner) {
        assertThat(repository.findByOwner(owner)).hasSize(1);
        return repository.findByOwner(owner).getFirst();
    }

    @Test
    void shouldShowEmptyListAndPointToLotsWhenThereAreNone() throws Exception {
        register("empty-batch-user");

        mvc.perform(get("/processed-cases").with(user("empty-batch-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Du hast noch keine Hülsencharge angelegt.")))
                .andExpect(content().string(containsString("aria-current=\"page\">Hülsenchargen<")));
        mvc.perform(get("/processed-cases/new").with(user("empty-batch-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Hülsencharge anlegen")))
                .andExpect(content().string(containsString("href=\"/casing-lots/new\"")))
                // the method comes from a sizing die; without dies there is only "not sized" and a way to one
                .andExpect(content().string(containsString(">Nicht kalibriert<")))
                .andExpect(content().string(containsString("href=\"/dies/new?kind=SIZING\"")))
                .andExpect(content().string(not(containsString("In den Papierkorb"))));
        mvc.perform(get("/").with(user("empty-batch-user")))
                .andExpect(content().string(containsString("href=\"/processed-cases\"")));
    }

    @Test
    void shouldCreateNewCasesAndStoreMeters() throws Exception {
        UUID owner = register("batch-user");
        UUID lot = casingLot(owner, "B-LOT-1");

        mvc.perform(get("/processed-cases/new").with(user("batch-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<optgroup label=\"Lapua Match 6.5 Creedmoor\">")))
                .andExpect(content().string(containsString(">B-LOT-1<")))
                .andExpect(content().string(not(containsString("href=\"/casing-lots/new\""))));

        // the owner in the request is ignored
        mvc.perform(form("/processed-cases", "batch-user", lot, "owner", UUID.randomUUID().toString()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/processed-cases"));

        ProcessedCase batch = only(owner);
        assertThat(batch.getOwner()).isEqualTo(owner);
        assertThat(batch.getCasingLot()).isEqualTo(lot);
        assertThat(batch.getQuantity()).isEqualTo(50);
        // without a step it is begun on the day it is created
        assertThat(batch.getProcessedOn()).isEqualTo(LocalDate.now());
        assertThat(batch.getTimesFired()).isZero();
        assertThat(batch.getFiredFrom()).isNull();
        // not completed: the batch is in progress
        assertThat(batch.getCompletedOn()).isNull();
        assertThat(caseSources.of(batch)).isEmpty();
        assertThat(batch.getCaseLength()).isEqualByComparingTo("0.04851");
        assertThat(batch.getCalibrationMethod()).isNull();
        assertThat(batch.getBushing()).isNull();
        assertThat(batch.getMandrel()).isNull();

        mvc.perform(get("/processed-cases").with(user("batch-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(today())))
                .andExpect(content().string(containsString("<span>Lapua Match 6.5 Creedmoor</span>")))
                .andExpect(content().string(containsString(">Los B-LOT-1</div>")))
                // length, trimming and sizing are on the batch, not in the list
                .andExpect(content().string(not(containsString("48.51 mm (1.91 in)"))))
                .andExpect(content().string(not(containsString("getrimmt"))))
                .andExpect(content().string(containsString(">in Bearbeitung</span>")))
                .andExpect(content().string(containsString("Einträge 1–1 von 1")));
    }

    @Test
    void shouldTakeABatchWithoutCount() throws Exception {
        UUID owner = register("uncounted-batch-user");
        UUID lot = casingLot(owner, "UNCOUNTED-1");

        mvc.perform(form("/processed-cases", "uncounted-batch-user", lot, "quantity", ""))
                .andExpect(redirectedUrl("/processed-cases"));
        ProcessedCase batch = only(owner);
        assertThat(batch.getQuantity()).isNull();

        mvc.perform(get("/processed-cases").with(user("uncounted-batch-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(">Los UNCOUNTED-1</div>")));
        mvc.perform(get("/processed-cases/{id}/edit", batch.getId()).with(user("uncounted-batch-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("name=\"quantity\" value=\"\"")));
        // left blank on the slip, to be written in
        mvc.perform(get("/processed-cases/{id}/slip", batch.getId()).with(user("uncounted-batch-user")))
                .andExpect(status().isOk());
    }

    @Test
    void shouldEditAndDeleteFiredAndSizedCases() throws Exception {
        UUID owner = register("sized-batch-user");
        UUID lot = casingLot(owner, "S-LOT-1");
        UUID rifle = rifle(owner, "TRG");

        mvc.perform(form("/processed-cases", "sized-batch-user", lot))
                .andExpect(status().is3xxRedirection());
        UUID id = only(owner).getId();

        UUID sizingDie = bench.die(owner, DieKind.SIZING, Calibration.SHOULDER_AND_NECK, true);
        UUID expanderDie = bench.die(owner, DieKind.EXPANDER, null, false);
        UUID bushing = bench.diePart(owner, DiePartKind.BUSHING, "7.34");
        UUID mandrel = bench.diePart(owner, DiePartKind.MANDREL, "6.668");
        mvc.perform(post("/processed-cases/" + id).with(user("sized-batch-user")).with(csrf())
                        .param("casingLot", lot.toString())
                        .param("quantity", "48")
                        .param("timesFired", "2")
                        .param("firedFrom", rifle.toString())
                        .param("complete", "true")
                        .param("steps[0].step", "DEPRIME").param("steps[0].doneOn", "2026-11-15")
                        .param("steps[3].step", "SIZE").param("steps[3].doneOn", "2026-11-15")
                        .param("steps[6].step", "TRIM").param("steps[6].doneOn", "2026-11-15")
                        .param("steps[8].step", "PRIME").param("steps[8].doneOn", "2026-11-16")
                        .param("caseLength", "48.6")
                        .param("sizingDie", sizingDie.toString())
                        .param("bushing", bushing.toString())
                        .param("expanderDie", expanderDie.toString())
                        .param("mandrel", mandrel.toString()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/processed-cases"));

        ProcessedCase batch = only(owner);
        assertThat(batch.getId()).isEqualTo(id);
        assertThat(batch.getQuantity()).isEqualTo(48);
        assertThat(batch.getTimesFired()).isEqualTo(2);
        assertThat(batch.getFiredFrom()).isEqualTo(rifle);
        // begun with its earliest step, completed when it was reported so
        assertThat(batch.getProcessedOn()).isEqualTo(LocalDate.of(2026, 11, 15));
        assertThat(batch.getCompletedOn()).isEqualTo(LocalDate.now());
        assertThat(batch.getCaseLength()).isEqualByComparingTo("0.0486");
        // the capacity is measured in series of its own, see shouldTakeTheMedianOfTheCapacityMeasurements
        assertThat(batch.getCalibrationMethod()).isEqualTo(Calibration.SHOULDER_AND_NECK);
        // the method comes from the die
        assertThat(batch.getSizingDie()).isEqualTo(sizingDie);
        assertThat(batch.getExpanderDie()).isEqualTo(expanderDie);
        assertThat(batch.getBushing()).isEqualTo(bushing);
        assertThat(batch.getMandrel()).isEqualTo(mandrel);

        mvc.perform(get("/processed-cases").with(user("sized-batch-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("15.11.2026")))
                // the rifle under the times fired
                .andExpect(content().string(containsString(">TRG (6.5 Creedmoor)</div>")))
                .andExpect(content().string(containsString(">fertig " + today() + "</span>")))
                .andExpect(content().string(not(containsString("Schulter und Hals"))));

        mvc.perform(get("/processed-cases/" + id + "/edit").with(user("sized-batch-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Hülsencharge bearbeiten")))
                .andExpect(content().string(containsString("value=\"2026-11-15\"")))
                .andExpect(content().string(containsString("selected=\"selected\">Hornady SIZING SHOULDER_AND_NECK Bushing, 6.5 Creedmoor (Schulter und Hals, Bushing)<")))
                // the bushing is asked for with a die that takes one, the mandrel with an expander die
                .andExpect(content().string(containsString("data-takes=\"bushing\"")))
                .andExpect(content().string(containsString("data-part-field=\"sizingDie\" data-part-takes=\"bushing\"")))
                .andExpect(content().string(containsString("data-part-field=\"expanderDie\"")))
                .andExpect(content().string(containsString("Noch keine Messreihe")))
                .andExpect(content().string(containsString("selected=\"selected\">S-LOT-1<")))
                .andExpect(content().string(containsString("selected=\"selected\">TRG (6.5 Creedmoor)<")))
                .andExpect(content().string(containsString("selected=\"selected\">Hornady EXPANDER<")))
                .andExpect(content().string(containsString("In den Papierkorb")));

        // a completed batch keeps the steps it needs
        mvc.perform(form("/processed-cases/" + id, "sized-batch-user", lot))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Zum Fertigmelden fehlt noch das Datum für")));

        // a mandrel belongs to an expander die
        mvc.perform(form("/processed-cases/" + id, "sized-batch-user", lot, "mandrel", mandrel.toString(),
                        "steps[0].step", "DEPRIME", "steps[0].doneOn", "2026-11-15",
                        "steps[3].step", "SIZE", "steps[3].doneOn", "2026-11-15",
                        "steps[8].step", "PRIME", "steps[8].doneOn", "2026-11-16"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Ein Aufweitdorn gehört zu einer Dornmatrize.")));
        mvc.perform(form("/processed-cases/" + id, "sized-batch-user", lot,
                        "steps[0].step", "DEPRIME", "steps[0].doneOn", "2026-11-15",
                        "steps[3].step", "SIZE", "steps[3].doneOn", "2026-11-15",
                        "steps[8].step", "PRIME", "steps[8].doneOn", "2026-11-16"))
                .andExpect(status().is3xxRedirection());
        assertThat(only(owner).getCompletedOn()).isEqualTo(LocalDate.now());
        assertThat(only(owner).getMandrel()).isNull();
        assertThat(only(owner).getBushing()).isNull();

        mvc.perform(post("/processed-cases/" + id + "/delete").with(user("sized-batch-user")).with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/processed-cases"));
        assertThat(repository.findByOwner(owner)).isEmpty();
    }

    @Test
    void shouldHideBatchesFromOtherUsers() throws Exception {
        UUID owner = register("batch-owner-a");
        UUID lot = casingLot(owner, "SECRET-LOT");
        mvc.perform(form("/processed-cases", "batch-owner-a", lot))
                .andExpect(status().is3xxRedirection());
        UUID id = only(owner).getId();
        UUID other = register("batch-owner-b");
        UUID otherLot = casingLot(other, "OTHER-LOT");

        mvc.perform(get("/processed-cases").with(user("batch-owner-b")))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("SECRET-LOT"))));
        mvc.perform(get("/processed-cases/new").with(user("batch-owner-b")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(">OTHER-LOT<")))
                .andExpect(content().string(not(containsString("SECRET-LOT"))));
        mvc.perform(get("/processed-cases/" + id + "/edit").with(user("batch-owner-b")))
                .andExpect(status().isOk())
                // everybody may look at it, only its owner or an administrator may change it
                .andExpect(content().string(containsString("Du kannst ihn ansehen, aber nicht ändern.")));
        mvc.perform(form("/processed-cases/" + id, "batch-owner-b", otherLot))
                .andExpect(status().isForbidden());
        mvc.perform(post("/processed-cases/" + id + "/delete").with(user("batch-owner-b")).with(csrf()))
                .andExpect(status().isForbidden());

        assertThat(only(owner).getCasingLot()).isEqualTo(lot);
        assertThat(repository.findByOwner(other)).isEmpty();
    }

    @Test
    void shouldRejectLotAndRifleOfAnotherUser() throws Exception {
        UUID owner = register("honest-batch-user");
        UUID lot = casingLot(owner, "MINE-1");
        UUID stranger = register("batch-stranger");
        UUID foreignLot = casingLot(stranger, "FOREIGN-1");
        UUID foreignRifle = rifle(stranger, "Foreign rifle");

        mvc.perform(form("/processed-cases", "honest-batch-user", foreignLot))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Bitte ein Hülsen-Los aus der Liste wählen.")));
        mvc.perform(form("/processed-cases", "honest-batch-user", lot,
                        "timesFired", "1", "firedFrom", foreignRifle.toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Bitte eine Waffe aus der Liste wählen.")))
                .andExpect(content().string(not(containsString("Foreign rifle"))));

        assertThat(repository.findByOwner(owner)).isEmpty();
    }

    @Test
    void shouldTakeCasesOfFactoryAmmunitionAsFiredOnce() throws Exception {
        UUID owner = register("factory-batch-user");
        CasingLot factory = casingLotRepository.findById(casingLot(owner, "FACTORY")).orElseThrow();
        factory.setLotNumber(null);
        factory.setFactoryAmmunition(true);
        casingLotRepository.save(factory);
        UUID rifle = rifle(owner, "Factory rifle");

        mvc.perform(get("/processed-cases/new").with(user("factory-batch-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("data-factory=\"true\"")))
                .andExpect(content().string(containsString(">Werksmunition<")));
        mvc.perform(form("/processed-cases", "factory-batch-user", factory.getId()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Hülsen aus Werksmunition sind mindestens 1 mal verschossen.")));
        mvc.perform(form("/processed-cases", "factory-batch-user", factory.getId(),
                        "timesFired", "1", "firedFrom", rifle.toString()))
                .andExpect(status().is3xxRedirection());

        assertThat(only(owner).getTimesFired()).isEqualTo(1);
    }

    @Test
    void shouldRejectInvalidBatches() throws Exception {
        UUID owner = register("strict-batch-user");
        UUID lot = casingLot(owner, "STRICT-1");

        mvc.perform(post("/processed-cases").with(user("strict-batch-user")).with(csrf())
                        .param("casingLot", "").param("quantity", "0")
                        .param("timesFired", "-1").param("caseLength", ""))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Bitte ein Hülsen-Los wählen.")))
                .andExpect(content().string(containsString("Die Anzahl muss größer als 0 sein.")))
                .andExpect(content().string(containsString("Die Schusszahl darf nicht negativ sein.")));

        // a completed batch needs its length and no step after the day it is completed
        mvc.perform(form("/processed-cases", "strict-batch-user", lot,
                        "caseLength", "", "complete", "true", "steps[1].step", "CLEAN", "steps[1].doneOn", "2099-01-01"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Eine fertige Charge braucht die Hülsenlänge.")))
                .andExpect(content().string(containsString("Ein Arbeitsschritt liegt nach dem Tag")));

        // and every step that is not optional; the optional ones do not count
        mvc.perform(form("/processed-cases", "strict-batch-user", lot, "complete", "true",
                        "steps[0].step", "DEPRIME", "steps[0].doneOn", "2026-11-01",
                        "steps[1].step", "CLEAN", "steps[1].doneOn", "2026-11-02",
                        "steps[6].step", "TRIM", "steps[6].doneOn", "2026-11-03"))
                .andExpect(status().isOk())
                // new cases need no sizing
                .andExpect(content().string(containsString("Zum Fertigmelden fehlt noch das Datum für: Zündern.")))
                // what was entered is kept
                .andExpect(content().string(containsString("name=\"steps[1].doneOn\" value=\"2026-11-02\"")));

        // fired cases need the rifle, a bushing a die that takes bushings, an expander die its mandrel
        UUID fullDie = bench.die(owner, DieKind.SIZING, Calibration.FULL, false);
        UUID expanderDie = bench.die(owner, DieKind.EXPANDER, null, false);
        mvc.perform(form("/processed-cases", "strict-batch-user", lot,
                        "timesFired", "3",
                        "sizingDie", fullDie.toString(), "bushing", bench.diePart(owner, DiePartKind.BUSHING, "7.3").toString(),
                        "expanderDie", expanderDie.toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Bitte die Waffe wählen, aus der die Hülsen zuletzt verschossen wurden.")))
                .andExpect(content().string(containsString("Ein Bushing gibt es nur mit einer Kalibriermatrize, die Bushings nimmt.")))
                .andExpect(content().string(containsString("Bitte den Aufweitdorn wählen.")))
                // what was entered is kept
                .andExpect(content().string(containsString("selected=\"selected\">Hornady SIZING FULL, 6.5 Creedmoor (Vollkalibriert)<")));

        // only dies of the user and of their kind
        UUID seatingDie = bench.die(owner, DieKind.SEATING, null, false);
        mvc.perform(form("/processed-cases", "strict-batch-user", lot, "sizingDie", seatingDie.toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Bitte eine Kalibriermatrize aus der Liste wählen.")));

        // a bushing is a bushing, and a mandrel of another maker does not fit
        UUID otherMandrel = otherMakersMandrel(owner);
        mvc.perform(form("/processed-cases", "strict-batch-user", lot,
                        "expanderDie", expanderDie.toString(), "mandrel", otherMandrel.toString(),
                        "waterCapacities", "52.5 0"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Dieser Aufweitdorn ist von einem anderen Hersteller als die Dornmatrize.")))
                .andExpect(content().string(containsString("Jeder Messwert muss größer als 0")));

        mvc.perform(post("/processed-cases").with(user("strict-batch-user"))
                        .param("casingLot", lot.toString()).param("quantity", "50")
                        .param("timesFired", "0").param("caseLength", "48.51"))
                .andExpect(status().isForbidden());

        assertThat(repository.findByOwner(owner)).isEmpty();
    }

    @Test
    void shouldCompleteABatchOnceTheStepsThatAreNotOptionalAreDone() throws Exception {
        UUID owner = register("complete-batch-user");
        UUID lot = casingLot(owner, "COMPLETE-1");

        // in progress, nothing is required
        mvc.perform(form("/processed-cases", "complete-batch-user", lot))
                .andExpect(status().is3xxRedirection());
        mvc.perform(form("/processed-cases", "complete-batch-user", lot, "complete", "true",
                        "steps[0].step", "DEPRIME", "steps[0].doneOn", "2026-11-01",
                        "steps[3].step", "SIZE", "steps[3].doneOn", "2026-11-02",
                        "steps[8].step", "PRIME", "steps[8].doneOn", "2026-11-03"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("success", containsString("fertig")));
        assertThat(repository.findByOwner(owner)).hasSize(2);
        ProcessedCase completed = repository.findByOwner(owner).stream()
                .filter(batch -> batch.getCompletedOn() != null).findFirst().orElseThrow();
        assertThat(completed.getProcessedOn()).isEqualTo(LocalDate.of(2026, 11, 1));
        assertThat(completed.getCompletedOn()).isEqualTo(LocalDate.now());

        // saved again it stays completed on that day; nothing loaded from it yet, so it can be reopened
        String url = "/processed-cases/" + completed.getId();
        mvc.perform(get(url + "/edit").with(user("complete-batch-user")))
                .andExpect(content().string(containsString("fertig " + today())))
                .andExpect(content().string(containsString("Wieder in Bearbeitung nehmen")))
                .andExpect(content().string(not(containsString("Speichern und fertig melden"))));
        mvc.perform(post(url + "/reopen").with(user("complete-batch-user")).with(csrf()))
                .andExpect(redirectedUrl(url + "/edit"))
                .andExpect(flash().attribute("success", containsString("wieder in Bearbeitung")));
        assertThat(repository.findById(completed.getId()).orElseThrow().getCompletedOn()).isNull();
        mvc.perform(get(url + "/edit").with(user("complete-batch-user")))
                .andExpect(content().string(containsString("Speichern und fertig melden")));
        register("reopen-stranger");
        mvc.perform(post(url + "/reopen").with(user("reopen-stranger")).with(csrf()))
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldTakeTheDayOfCompletionAsTypedInAndCorrectItLater() throws Exception {
        UUID owner = register("completed-on-user");
        UUID lot = casingLot(owner, "COMPLETED-ON-1");
        String[] steps = {"steps[0].step", "DEPRIME", "steps[0].doneOn", "2026-11-01",
                "steps[3].step", "SIZE", "steps[3].doneOn", "2026-11-02",
                "steps[8].step", "PRIME", "steps[8].doneOn", "2026-11-03"};

        // entered later: completed on the day typed in, not today; not before a step, not in the future
        mvc.perform(form("/processed-cases", "completed-on-user", lot, concat(steps, "complete", "true",
                        "completedOn", "2026-11-02")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Ein Arbeitsschritt liegt nach dem Tag")));
        mvc.perform(form("/processed-cases", "completed-on-user", lot, concat(steps, "complete", "true",
                        "completedOn", LocalDate.now().plusDays(1).toString())))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Das Fertigstellungsdatum liegt in der Zukunft.")));
        mvc.perform(form("/processed-cases", "completed-on-user", lot, concat(steps, "complete", "true",
                        "completedOn", "2026-11-05")))
                .andExpect(status().is3xxRedirection());
        ProcessedCase batch = only(owner);
        assertThat(batch.getCompletedOn()).isEqualTo(LocalDate.of(2026, 11, 5));
        String url = "/processed-cases/" + batch.getId();
        mvc.perform(get(url + "/edit").with(user("completed-on-user")))
                .andExpect(content().string(containsString("fertig 05.11.2026")))
                .andExpect(content().string(containsString("name=\"completedOn\" value=\"2026-11-05\"")));

        // a completed batch can be corrected with the form, and saved without the day it keeps its own
        mvc.perform(form(url, "completed-on-user", lot, concat(steps, "completedOn", "2026-11-04")))
                .andExpect(status().is3xxRedirection());
        assertThat(only(owner).getCompletedOn()).isEqualTo(LocalDate.of(2026, 11, 4));
        mvc.perform(form(url, "completed-on-user", lot, steps))
                .andExpect(status().is3xxRedirection());
        assertThat(only(owner).getCompletedOn()).isEqualTo(LocalDate.of(2026, 11, 4));
    }

    @Test
    void shouldCorrectTheDayOfCompletionAlsoOnceLoaded() throws Exception {
        Bench.Setup setup = bench.setup("completed-loaded-user");
        bench.batch(setup, bench.load(setup, "42.5"), LocalDate.of(2026, 11, 1));
        String url = "/processed-cases/" + setup.caseBatch();

        mvc.perform(get(url + "/edit").with(user("completed-loaded-user")))
                .andExpect(content().string(containsString("action=\"" + url + "/completed-on\"")))
                .andExpect(content().string(containsString("value=\"2026-10-02\"")));
        mvc.perform(post(url + "/completed-on").with(user("completed-loaded-user")).with(csrf())
                        .param("completedOn", "2026-10-05"))
                .andExpect(redirectedUrl(url + "/edit"))
                .andExpect(flash().attribute("success", containsString("05.10.2026")));
        assertThat(repository.findById(setup.caseBatch()).orElseThrow().getCompletedOn())
                .isEqualTo(LocalDate.of(2026, 10, 5));
        mvc.perform(post(url + "/completed-on").with(user("completed-loaded-user")).with(csrf())
                        .param("completedOn", "2026-09-01"))
                .andExpect(flash().attribute("error", containsString("bevor sie begonnen wurde")));
        mvc.perform(post(url + "/completed-on").with(user("completed-loaded-user")).with(csrf())
                        .param("completedOn", LocalDate.now().plusDays(1).toString()))
                .andExpect(flash().attribute("error", "Das Fertigstellungsdatum liegt in der Zukunft."));
        register("completed-on-stranger");
        mvc.perform(post(url + "/completed-on").with(user("completed-on-stranger")).with(csrf())
                        .param("completedOn", "2026-10-03"))
                .andExpect(status().isForbidden());
        assertThat(repository.findById(setup.caseBatch()).orElseThrow().getCompletedOn())
                .isEqualTo(LocalDate.of(2026, 10, 5));
    }

    private static String[] concat(String[] first, String... more) {
        return java.util.stream.Stream.concat(java.util.Arrays.stream(first), java.util.Arrays.stream(more))
                .toArray(String[]::new);
    }

    @Test
    void shouldCompleteNewCasesWithoutDeprimingAndSizing() throws Exception {
        UUID owner = register("new-cases-user");
        UUID lot = casingLot(owner, "NEW-CASES-1");
        UUID rifle = bench.rifle(owner, "Fired new-cases-user");

        // fired cases need them
        mvc.perform(form("/processed-cases", "new-cases-user", lot, "complete", "true", "timesFired", "1",
                        "firedFrom", rifle.toString(), "steps[8].step", "PRIME", "steps[8].doneOn", "2026-11-03"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Zum Fertigmelden fehlt noch das Datum für: Entzündern, Kalibrieren.")));
        // new ones from the factory don't
        mvc.perform(get("/processed-cases/new").with(user("new-cases-user")))
                .andExpect(content().string(containsString("optional bei neuen Hülsen")));
        mvc.perform(form("/processed-cases", "new-cases-user", lot, "complete", "true",
                        "steps[8].step", "PRIME", "steps[8].doneOn", "2026-11-03"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("success", containsString("fertig")));
        assertThat(only(owner).getCompletedOn()).isNotNull();
    }

    private static String today() {
        return java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy").format(LocalDate.now());
    }

    @Test
    void shouldListNewestBatchFirst() throws Exception {
        UUID owner = register("sorted-batch-user");
        UUID lot = casingLot(owner, "SORT-1");
        // begun on the day of the earliest step
        mvc.perform(form("/processed-cases", "sorted-batch-user", lot,
                        "steps[1].step", "CLEAN", "steps[1].doneOn", "2026-01-05"))
                .andExpect(status().is3xxRedirection());
        mvc.perform(form("/processed-cases", "sorted-batch-user", lot,
                        "steps[0].step", "DEPRIME", "steps[0].doneOn", "2026-03-07",
                        "steps[1].step", "CLEAN", "steps[1].doneOn", "2026-03-09"))
                .andExpect(status().is3xxRedirection());

        String html = mvc.perform(get("/processed-cases").with(user("sorted-batch-user")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(html.indexOf("07.03.2026")).isPositive().isLessThan(html.indexOf("05.01.2026"));
    }

    @Test
    void shouldTrackWorkingStepsUntilTheBatchIsCompleted() throws Exception {
        UUID owner = register("step-user");
        UUID lot = casingLot(owner, "STEP-1");

        // first sitting: cases cleaned, nothing measured yet
        mvc.perform(get("/processed-cases/new").with(user("step-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(">Entzündern</span>")))
                .andExpect(content().string(containsString(">Zündglocke bearbeiten</span>")))
                .andExpect(content().string(not(containsString("Entgraten</span>"))))
                // in working order: the mops come after expanding and before trimming, priming is last
                .andExpect(content().string(containsString("name=\"steps[3].step\" value=\"SIZE\"")))
                .andExpect(content().string(containsString("name=\"steps[4].step\" value=\"EXPAND\"")))
                .andExpect(content().string(containsString("name=\"steps[5].step\" value=\"NECK_MOP\"")))
                .andExpect(content().string(containsString("name=\"steps[6].step\" value=\"TRIM\"")))
                .andExpect(content().string(containsString("name=\"steps[8].step\" value=\"PRIME\"")))
                .andExpect(content().string(containsString("name=\"steps[0].step\" value=\"DEPRIME\"")));
        mvc.perform(form("/processed-cases", "step-user", lot, "caseLength", "",
                        "steps[0].step", "DEPRIME", "steps[0].doneOn", "2026-11-01",
                        "steps[1].step", "CLEAN", "steps[1].doneOn", "2026-11-02",
                        "steps[2].step", "ANNEAL", "steps[2].doneOn", ""))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("success", containsString("in Bearbeitung")));

        ProcessedCase batch = only(owner);
        UUID id = batch.getId();
        assertThat(batch.getCompletedOn()).isNull();
        assertThat(batch.getCaseLength()).isNull();
        assertThat(service.steps(owner, id)).containsExactly(
                Map.entry(CaseStep.DEPRIME, LocalDate.of(2026, 11, 1)),
                Map.entry(CaseStep.CLEAN, LocalDate.of(2026, 11, 2)));

        mvc.perform(get("/processed-cases").with(user("step-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(">in Bearbeitung</span>")))
                .andExpect(content().string(containsString(">Waschen am 02.11.2026</div>")));
        mvc.perform(get("/processed-cases/" + id + "/edit").with(user("step-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("name=\"steps[1].doneOn\" value=\"2026-11-02\"")))
                .andExpect(content().string(not(containsString("name=\"steps[2].doneOn\" value=\"2026"))));

        // second sitting: sized, trimmed, primed and done; a step can also be taken back
        mvc.perform(form("/processed-cases/" + id, "step-user", lot, "caseLength", "48.5", "complete", "true",
                        "steps[0].step", "DEPRIME", "steps[0].doneOn", "2026-11-01",
                        "steps[1].step", "CLEAN", "steps[1].doneOn", "",
                        "steps[3].step", "SIZE", "steps[3].doneOn", "2026-11-08",
                        "steps[6].step", "TRIM", "steps[6].doneOn", "2026-11-09",
                        "steps[8].step", "PRIME", "steps[8].doneOn", "2026-11-09"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("success", containsString("fertig")));

        batch = only(owner);
        assertThat(batch.getCompletedOn()).isEqualTo(LocalDate.now());
        assertThat(batch.getProcessedOn()).isEqualTo(LocalDate.of(2026, 11, 1));
        assertThat(service.steps(owner, id)).containsOnlyKeys(CaseStep.DEPRIME, CaseStep.SIZE, CaseStep.TRIM, CaseStep.PRIME);
        mvc.perform(get("/processed-cases").with(user("step-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(">fertig " + today() + "</span>")));
    }

    @Test
    void shouldFilterBatchesByStatus() throws Exception {
        UUID owner = register("filter-batch-user");
        UUID lot = casingLot(owner, "FILTER-1");
        mvc.perform(form("/processed-cases", "filter-batch-user", lot,
                        "steps[1].step", "CLEAN", "steps[1].doneOn", "2026-02-02"))
                .andExpect(status().is3xxRedirection());
        mvc.perform(form("/processed-cases", "filter-batch-user", lot, "complete", "true",
                        "steps[0].step", "DEPRIME", "steps[0].doneOn", "2026-03-03",
                        "steps[3].step", "SIZE", "steps[3].doneOn", "2026-03-03",
                        "steps[8].step", "PRIME", "steps[8].doneOn", "2026-03-04"))
                .andExpect(status().is3xxRedirection());

        mvc.perform(get("/processed-cases").with(user("filter-batch-user")))
                .andExpect(content().string(containsString("02.02.2026")))
                .andExpect(content().string(containsString("03.03.2026")));
        mvc.perform(get("/processed-cases").param("status", "open").with(user("filter-batch-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("02.02.2026")))
                .andExpect(content().string(not(containsString("03.03.2026"))));
        mvc.perform(get("/processed-cases").param("status", "done").with(user("filter-batch-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("03.03.2026")))
                .andExpect(content().string(not(containsString("02.02.2026"))));
        // anything else shows all
        mvc.perform(get("/processed-cases").param("status", "x").with(user("filter-batch-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("02.02.2026")))
                .andExpect(content().string(containsString("03.03.2026")));
    }

    /**
     * A completed batch of 50 cases that was fired once from the rifle and measured to hold 52.4, 52.6 and 52.5
     * grains of water, and 20 cartridges made of it with 42.5 gr N555 behind the 140 gr ELD Match.
     */
    private CartridgeBatch cartridges(UUID owner, UUID lot, UUID rifle) {
        ProcessedCase cases = new ProcessedCase();
        cases.setOwner(owner);
        cases.setCasingLot(lot);
        cases.setQuantity(50);
        cases.setProcessedOn(LocalDate.of(2026, 10, 1));
        cases.setCompletedOn(LocalDate.of(2026, 10, 2));
        cases.setTimesFired(1);
        cases.setFiredFrom(rifle);
        cases.setCaseLength(new BigDecimal("0.04851"));
        cases = service.save(cases, Map.of(), List.of(new BigDecimal("0.003395462884"),
                new BigDecimal("0.003408422666"), new BigDecimal("0.003401942775")));

        Load load = new Load();
        load.setOwner(owner);
        load.setCasing(lapuaCreedmoor);
        load.setBullet(bench.bullet());
        load.setPowder(bench.powder());
        load.setPrimer(bench.primer());
        load.setPowderCharge(new BigDecimal("0.002753953675"));
        load.setOverallLength(new BigDecimal("0.07112"));
        load = loadRepository.save(load);

        CartridgeBatch batch = new CartridgeBatch();
        batch.setOwner(owner);
        batch.setLoad(load.getId());
        batch.setProcessedCase(cases.getId());
        batch.setBulletLot(bench.bulletLot(owner, bench.bullet(), "B-" + owner));
        batch.setPowderLot(bench.powderLot(owner, "P-" + owner));
        batch.setPrimerLot(bench.primerLot(owner, "Z-" + owner));
        batch.setQuantity(20);
        batch.setLoadedOn(LocalDate.of(2026, 11, 1));
        batch.setRifle(rifle);
        return cartridgeBatchRepository.save(batch);
    }

    /** 10 more cartridges of the same load, cases and lots, loaded a day later. */
    private CartridgeBatch another(CartridgeBatch like) {
        CartridgeBatch batch = new CartridgeBatch();
        batch.setOwner(like.getOwner());
        batch.setLoad(like.getLoad());
        batch.setProcessedCase(like.getProcessedCase());
        batch.setBulletLot(like.getBulletLot());
        batch.setPowderLot(like.getPowderLot());
        batch.setPrimerLot(like.getPrimerLot());
        batch.setQuantity(10);
        batch.setLoadedOn(like.getLoadedOn().plusDays(1));
        batch.setRifle(like.getRifle());
        return cartridgeBatchRepository.save(batch);
    }

    @Test
    void shouldCollectFiredCasesOfACartridgeBatchInANewBatch() throws Exception {
        UUID owner = register("collect-user");
        UUID lot = casingLot(owner, "COLLECT-1");
        UUID rifle = rifle(owner, "TRG collect");
        CartridgeBatch fired = cartridges(owner, lot, rifle);
        UUID before = fired.getProcessedCase();

        mvc.perform(get("/cartridge-batches").with(user("collect-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("href=\"/processed-cases/new?batch=" + fired.getId() + "\"")));

        // lot, number of cases, rifle and one more firing come from the cartridge batch,
        // the case capacity from its cases
        mvc.perform(get("/processed-cases/new").param("batch", fired.getId().toString()).with(user("collect-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Abgefeuerte Hülsen der <span>Patronencharge</span>")))
                .andExpect(content().string(containsString("01.11.2026, 20 Stück, 42.5 gr Vihtavuori N555")))
                .andExpect(content().string(containsString("name=\"sourceBatches\" value=\"" + fired.getId() + "\"")))
                .andExpect(content().string(containsString("selected=\"selected\">COLLECT-1<")))
                .andExpect(content().string(containsString("selected=\"selected\">TRG collect (6.5 Creedmoor)<")))
                // how many cases came back is counted later
                .andExpect(content().string(containsString("name=\"quantity\" value=\"\"")))
                .andExpect(content().string(containsString("name=\"timesFired\" value=\"2\"")))
                // only the median of the three measurements of the batch before, as one measurement
                .andExpect(content().string(containsString(">52.5</textarea>")))
                .andExpect(content().string(containsString("52.50 gr H₂O (Median aus 1 Messung)")));

        // two cases were lost, and the capacity was measured again
        mvc.perform(form("/processed-cases", "collect-user", lot, "caseLength", "",
                        "sourceBatches", fired.getId().toString(), "quantity", "18", "waterCapacities", "52.8",
                        "timesFired", "2", "firedFrom", rifle.toString()))
                .andExpect(status().is3xxRedirection());

        ProcessedCase collected = repository.findByOwner(owner).stream()
                .filter(batch -> !batch.getId().equals(before)).findFirst().orElseThrow();
        assertThat(caseSources.of(collected)).extracting(CartridgeBatch::getId).containsExactly(fired.getId());
        assertThat(collected.getQuantity()).isEqualTo(18);
        assertThat(collected.getTimesFired()).isEqualTo(2);
        assertThat(collected.getCompletedOn()).isNull();
        // 52.8 grains of water; the batch before keeps its own value
        assertThat(statistics.caseCapacity(owner, collected.getId())).isEqualByComparingTo("0.003421382448");
        assertThat(statistics.caseCapacity(owner, before)).isEqualByComparingTo("0.003401942775");
        assertThat(service.capacities(owner, before)).hasSize(3);

        // saving the batch leaves the links alone: they are set and taken back on their own
        mvc.perform(form("/processed-cases/" + collected.getId(), "collect-user", lot,
                        "timesFired", "2", "firedFrom", rifle.toString()))
                .andExpect(status().is3xxRedirection());
        assertThat(caseSources.of(collected)).extracting(CartridgeBatch::getId).containsExactly(fired.getId());
        mvc.perform(get("/processed-cases/" + collected.getId() + "/edit").with(user("collect-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Gesammelt aus Patronenchargen")))
                .andExpect(content().string(containsString("/cartridge-batches/" + fired.getId() + "/edit")));

        // more cartridges shot from the same rifle went into the same cases: linked later, from both pages
        CartridgeBatch other = another(fired);
        mvc.perform(post("/processed-cases/" + collected.getId() + "/sources").param("batch", other.getId().toString())
                        .with(user("collect-user")).with(csrf()))
                .andExpect(redirectedUrl("/processed-cases/" + collected.getId() + "/edit#sources"));
        assertThat(caseSources.of(collected)).extracting(CartridgeBatch::getId)
                .containsExactlyInAnyOrder(fired.getId(), other.getId());
        mvc.perform(get("/cartridge-batches/" + other.getId() + "/edit").with(user("collect-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Gesammelte Hülsen")))
                .andExpect(content().string(containsString("/processed-cases/" + collected.getId() + "/edit")));
        mvc.perform(post("/cartridge-batches/" + other.getId() + "/collected/" + collected.getId() + "/delete")
                        .with(user("collect-user")).with(csrf()))
                .andExpect(redirectedUrl("/cartridge-batches/" + other.getId() + "/edit#collected"));
        assertThat(caseSources.of(collected)).extracting(CartridgeBatch::getId).containsExactly(fired.getId());
        mvc.perform(post("/cartridge-batches/" + other.getId() + "/collected").param("cases", collected.getId().toString())
                        .with(user("collect-user")).with(csrf()))
                .andExpect(redirectedUrl("/cartridge-batches/" + other.getId() + "/edit#collected"));
        assertThat(caseSources.collectedFrom(other)).extracting(ProcessedCase::getId).containsExactly(collected.getId());
        // not the cases the cartridges were loaded into
        mvc.perform(post("/cartridge-batches/" + other.getId() + "/collected")
                        .param("cases", other.getProcessedCase().toString()).with(user("collect-user")).with(csrf()))
                .andExpect(flash().attribute("error", containsString("In diese Hülsen sind die Patronen geladen")));

        // cases of another rifle and of another lot in the batch: a warning, nothing is refused
        UUID second = rifle(owner, "TRG second");
        UUID otherLot = casingLot(owner, "COLLECT-2");
        ProcessedCase otherCases = repository.findById(bench.caseBatch(owner, otherLot, true, null, null)).orElseThrow();
        CartridgeBatch mixed = another(fired);
        mixed.setRifle(second);
        mixed.setProcessedCase(otherCases.getId());
        mixed = cartridgeBatchRepository.save(mixed);
        mvc.perform(get("/processed-cases/" + collected.getId() + "/edit").with(user("collect-user")))
                .andExpect(content().string(not(containsString("aus mehreren Waffen"))));
        mvc.perform(post("/processed-cases/" + collected.getId() + "/sources").param("batch", mixed.getId().toString())
                        .with(user("collect-user")).with(csrf()))
                .andExpect(redirectedUrl("/processed-cases/" + collected.getId() + "/edit#sources"))
                .andExpect(flash().attribute("warning", containsString("Sie müssen vollkalibriert werden")));
        mvc.perform(get("/processed-cases/" + collected.getId() + "/edit").with(user("collect-user")))
                .andExpect(content().string(containsString("Die Hülsen stammen aus mehreren Waffen (TRG collect (6.5 Creedmoor), TRG second (6.5 Creedmoor))")))
                .andExpect(content().string(containsString("Die Hülsen stammen aus unterschiedlichen Losen (COLLECT-1, COLLECT-2)")));
        mvc.perform(get("/processed-cases/" + collected.getId() + "/slip").with(user("collect-user")))
                .andExpect(content().string(containsString("Sie müssen vollkalibriert werden")));
        // another make of cases
        UUID hornadyLot = bench.casingLot(owner, bench.casing("Hornady"), "COLLECT-H");
        ProcessedCase hornadyCases = repository.findById(bench.caseBatch(owner, hornadyLot, true, null, null)).orElseThrow();
        CartridgeBatch otherMake = another(fired);
        otherMake.setProcessedCase(hornadyCases.getId());
        otherMake = cartridgeBatchRepository.save(otherMake);
        caseSources.link(owner, collected.getId(), otherMake.getId());
        mvc.perform(get("/processed-cases/" + collected.getId() + "/edit").with(user("collect-user")))
                .andExpect(content().string(containsString("Die Hülsen sind von unterschiedlichen Herstellern oder Modellen")));
        caseSources.unlink(owner, collected.getId(), otherMake.getId());
        caseSources.unlink(owner, collected.getId(), mixed.getId());

        // from the load: its cartridge batches whose cases are not collected yet
        CartridgeBatch open = another(fired);
        mvc.perform(get("/loads/" + open.getLoad() + "/edit").with(user("collect-user")))
                .andExpect(content().string(containsString("href=\"/processed-cases/new?load=" + open.getLoad() + "\"")));
        mvc.perform(get("/processed-cases/new").param("load", open.getLoad().toString()).with(user("collect-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("name=\"sourceBatches\" value=\"" + open.getId() + "\"")))
                .andExpect(content().string(containsString("name=\"timesFired\" value=\"2\"")));

        // cases and rifle are of one caliber, and so are cases and the cartridges they come from
        Rifle winchester = new Rifle();
        winchester.setOwner(owner);
        winchester.setName("Other caliber");
        winchester.setManufacturer(lapua);
        winchester.setCaliber(caliberRepository.findByName(".308 Winchester").orElseThrow().getId());
        UUID wrongRifle = rifleRepository.save(winchester).getId();
        mvc.perform(form("/processed-cases", "collect-user", lot, "timesFired", "1", "firedFrom", wrongRifle.toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Die Waffe hat nicht das Kaliber der Hülsen.")));
        UUID winchesterLot = bench.casingLot(owner, bench.casing("Lapua", ".308 Winchester"), "COLLECT-308");
        mvc.perform(form("/processed-cases", "collect-user", winchesterLot, "timesFired", "1",
                        "firedFrom", wrongRifle.toString(), "sourceBatches", fired.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("hat ein anderes Kaliber als die Hülsencharge")));

        // the cartridge batch of another user is ignored and rejected
        UUID strangerLot = casingLot(register("collect-stranger"), "STRANGER-1");
        mvc.perform(get("/processed-cases/new").param("batch", fired.getId().toString()).with(user("collect-stranger")))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("Abgefeuerte Hülsen der <span>Patronencharge</span>"))));
        mvc.perform(form("/processed-cases", "collect-stranger", strangerLot, "sourceBatches", fired.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("gibt es nicht")));
    }

    @Test
    void shouldKeepABatchCompletedOnceItIsLoaded() throws Exception {
        UUID owner = register("ready-user");
        UUID lot = casingLot(owner, "READY-1");
        UUID rifle = rifle(owner, "TRG ready");
        CartridgeBatch loaded = cartridges(owner, lot, rifle);

        String url = "/processed-cases/" + loaded.getProcessedCase();
        mvc.perform(get(url + "/edit").with(user("ready-user")))
                .andExpect(content().string(not(containsString("Wieder in Bearbeitung nehmen"))));
        mvc.perform(post(url + "/reopen").with(user("ready-user")).with(csrf()))
                .andExpect(redirectedUrl(url + "/edit"))
                .andExpect(flash().attribute("error", "Die Charge ist schon geladen und bleibt fertig."));
        assertThat(repository.findByIdAndOwner(loaded.getProcessedCase(), owner).orElseThrow().getCompletedOn())
                .isEqualTo(LocalDate.of(2026, 10, 2));
    }

    @Test
    void shouldNeedARifleForCasesThatAreNotSizedFully() throws Exception {
        UUID owner = register("neck-batch-user");
        UUID lot = casingLot(owner, "NECK-1");
        UUID rifle = rifle(owner, "TRG neck");

        mvc.perform(form("/processed-cases", "neck-batch-user", lot,
                        "sizingDie", bench.die(owner, DieKind.SIZING, Calibration.NECK, false).toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Teilkalibrierte Hülsen gehören zu einer Waffe.")));
        mvc.perform(form("/processed-cases", "neck-batch-user", lot,
                        "sizingDie", bench.die(owner, DieKind.SIZING, Calibration.SHOULDER_AND_NECK, false).toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Teilkalibrierte Hülsen gehören zu einer Waffe.")));
        assertThat(repository.findByOwner(owner)).isEmpty();

        // fully sized cases fit every chamber
        mvc.perform(form("/processed-cases", "neck-batch-user", lot,
                        "sizingDie", bench.die(owner, DieKind.SIZING, Calibration.FULL, false).toString()))
                .andExpect(status().is3xxRedirection());
        mvc.perform(form("/processed-cases", "neck-batch-user", lot,
                        "sizingDie", bench.die(owner, DieKind.SIZING, Calibration.NECK, false).toString(), "firedFrom", rifle.toString()))
                .andExpect(status().is3xxRedirection());
        assertThat(repository.findByOwner(owner)).hasSize(2);
    }

    @Test
    void shouldTakeTheMedianOfTheCapacityMeasurements() throws Exception {
        UUID owner = register("capacity-user");
        UUID lot = casingLot(owner, "CAP-1");

        // the first series comes with the new batch;
        // decimal comma and point, blanks, line breaks and semicolons; 55.0 is an outlier
        mvc.perform(form("/processed-cases", "capacity-user", lot,
                        "waterCapacities", " 52,4 52.6;52.5\r\n55.0\n52,3 "))
                .andExpect(status().is3xxRedirection());

        ProcessedCase batch = only(owner);
        UUID id = batch.getId();
        String capacities = "/processed-cases/" + id + "/capacities";
        // the median 52.5 gr, not the mean 52.96 gr
        assertThat(statistics.caseCapacity(batch.getOwner(), batch.getId())).isEqualByComparingTo("0.003401942775");
        assertThat(service.capacities(owner, id)).hasSize(5);
        assertThat(service.capacities(owner, id).get(3)).isEqualByComparingTo("0.00356394005");
        List<ProcessedCaseService.Series> series = service.capacitySeries(owner, id);
        assertThat(series).hasSize(1);
        assertThat(series.getFirst().createdOn()).isEqualTo(batch.getProcessedOn());

        // folded: the date, the number of measurements and the median of each series
        mvc.perform(get("/processed-cases/" + id + "/edit").with(user("capacity-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("1 Messreihe · 5 Messpunkte · Median 52.50 gr H₂O")))
                .andExpect(content().string(containsString(">52.4\n52.6\n52.5\n55\n52.3</textarea>")))
                .andExpect(content().string(not(containsString("name=\"waterCapacities\""))));

        // a second series; the median is over all ten measurements
        mvc.perform(post(capacities).with(user("capacity-user")).with(csrf()).param("values", "52.7 52.8 52.9 53 53.1"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/processed-cases/" + id + "/edit#measurements"));
        series = service.capacitySeries(owner, id);
        assertThat(series).hasSize(2);
        assertThat(series.get(1).createdOn()).isEqualTo(LocalDate.now());
        assertThat(service.capacities(owner, id)).hasSize(10);
        // 52.7 and 52.8 in the middle
        assertThat(statistics.caseCapacity(owner, id).doubleValue()).isCloseTo(52.75 * 0.00006479891, within(1e-12));

        // changing the first one; an even number of measurements: the mean of the two in the middle
        UUID first = series.getFirst().id();
        mvc.perform(post(capacities + "/" + first).with(user("capacity-user")).with(csrf()).param("values", "52.4\n52.6"))
                .andExpect(status().is3xxRedirection());
        assertThat(service.capacitySeries(owner, id).getFirst().values()).hasSize(2);
        assertThat(service.capacities(owner, id)).hasSize(7);

        // what is no number is rejected and kept in the field; nothing is changed
        mvc.perform(post(capacities + "/" + first).with(user("capacity-user")).with(csrf()).param("values", "52.4 abc"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("seriesError", containsString("Kein Messwert: abc.")))
                .andExpect(flash().attribute("seriesOpen", first.toString()));
        mvc.perform(post(capacities).with(user("capacity-user")).with(csrf()).param("values", ""))
                .andExpect(flash().attribute("seriesError", containsString("mindestens einen Messwert")));
        assertThat(service.capacities(owner, id)).hasSize(7);

        // a stranger can't add to it, and a series of another batch is not found under this one
        register("capacity-stranger");
        mvc.perform(post(capacities).with(user("capacity-stranger")).with(csrf()).param("values", "52.5"))
                .andExpect(status().isForbidden());
        UUID other = secondBatch(owner, id);
        mvc.perform(post("/processed-cases/" + other + "/capacities/" + first + "/delete")
                        .with(user("capacity-user")).with(csrf()))
                .andExpect(status().isNotFound());

        // emptied, a series goes; deleted as well
        mvc.perform(post(capacities + "/" + first).with(user("capacity-user")).with(csrf()).param("values", ""))
                .andExpect(status().is3xxRedirection());
        assertThat(service.capacitySeries(owner, id)).hasSize(1);
        UUID second = service.capacitySeries(owner, id).getFirst().id();
        mvc.perform(post(capacities + "/" + second + "/delete").with(user("capacity-user")).with(csrf()))
                .andExpect(status().is3xxRedirection());

        // no measurements, no capacity
        assertThat(statistics.caseCapacity(owner, id)).isNull();
        assertThat(service.capacities(owner, id)).isEmpty();
        mvc.perform(get("/processed-cases/" + id + "/edit").with(user("capacity-user")))
                .andExpect(content().string(containsString("Noch keine Messreihe")));
    }

    /** A second batch of the owner besides the given one. */
    private UUID secondBatch(UUID owner, UUID besides) throws Exception {
        UUID lot = casingLot(owner, "CAP-2");
        mvc.perform(form("/processed-cases", "capacity-user", lot)).andExpect(status().is3xxRedirection());
        return repository.findByOwner(owner).stream().map(ProcessedCase::getId)
                .filter(found -> !found.equals(besides)).findFirst().orElseThrow();
    }

    @Test
    void shouldPageInTheDatabaseNewestFirstAlsoWithAFilter() throws Exception {
        UUID owner = register("paging-batch-user");
        UUID lot = casingLot(owner, "PAGE-1");
        // 22 batches begun on 22 days; the ones of even days are completed
        for (int day = 1; day <= 22; day++) {
            ProcessedCase batch = new ProcessedCase();
            batch.setOwner(owner);
            batch.setCasingLot(lot);
            batch.setQuantity(10);
            batch.setProcessedOn(LocalDate.of(2026, 1, day));
            batch.setCompletedOn(day % 2 == 0 ? LocalDate.of(2026, 1, day) : null);
            batch.setTimesFired(0);
            batch.setCaseLength(new BigDecimal("0.04851"));
            service.save(batch, day == 1 ? Map.of(CaseStep.CLEAN, LocalDate.of(2026, 1, 1)) : Map.of(), List.of());
        }

        String first = mvc.perform(get("/processed-cases").with(user("paging-batch-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Einträge 1–20 von 22")))
                .andExpect(content().string(containsString("href=\"/processed-cases?page=2\"")))
                .andReturn().getResponse().getContentAsString();
        assertThat(first).contains("<td class=\"text-nowrap\">22.01.2026</td>", "<td class=\"text-nowrap\">03.01.2026</td>")
                .doesNotContain("<td class=\"text-nowrap\">02.01.2026</td>", "<td class=\"text-nowrap\">01.01.2026</td>");
        assertThat(first.indexOf("<td class=\"text-nowrap\">22.01.2026</td>"))
                .isLessThan(first.indexOf("<td class=\"text-nowrap\">21.01.2026</td>"));

        // the second page has the oldest two, with the step of the very first batch
        mvc.perform(get("/processed-cases").param("page", "2").with(user("paging-batch-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Einträge 21–22 von 22")))
                .andExpect(content().string(containsString("<td class=\"text-nowrap\">01.01.2026</td>")))
                .andExpect(content().string(containsString(">Waschen am 01.01.2026</div>")));

        // the filter counts and pages on its own, and stays in the links
        mvc.perform(get("/processed-cases").param("status", "open").param("size", "5").with(user("paging-batch-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Einträge 1–5 von 11")))
                .andExpect(content().string(containsString("href=\"/processed-cases?page=2&amp;size=5&amp;status=open\"")))
                .andExpect(content().string(containsString("<td class=\"text-nowrap\">21.01.2026</td>")))
                .andExpect(content().string(not(containsString("<td class=\"text-nowrap\">22.01.2026</td>"))));
        mvc.perform(get("/processed-cases").param("status", "done").param("size", "5").param("page", "3")
                        .with(user("paging-batch-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Einträge 11–11 von 11")))
                .andExpect(content().string(containsString("<td class=\"text-nowrap\">02.01.2026</td>")));
    }

    /** A mandrel of Lapua, not of Hornady, who makes the dies of the bench. */
    private UUID otherMakersMandrel(UUID owner) {
        DiePart part = new DiePart();
        part.setOwner(owner);
        part.setKind(DiePartKind.MANDREL);
        part.setManufacturer(lapua);
        part.setDiameter(new BigDecimal("0.0067"));
        return diePartRepository.save(part).getId();
    }
}
