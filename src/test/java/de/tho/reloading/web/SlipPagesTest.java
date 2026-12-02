package de.tho.reloading.web;

import de.tho.reloading.entity.CartridgeBatch;
import de.tho.reloading.entity.Comment;
import de.tho.reloading.entity.Load;
import de.tho.reloading.entity.ProcessedCase;
import de.tho.reloading.repository.CartridgeBatchRepository;
import de.tho.reloading.repository.CommentRepository;
import de.tho.reloading.repository.ProcessedCaseRepository;
import de.tho.reloading.service.ProcessedCaseService;
import de.tho.reloading.utility.Calibration;
import de.tho.reloading.utility.CaseStep;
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

import java.time.Instant;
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
 * Slips to print and the short codes on them: every case batch and cartridge batch has a code, the code
 * opens it for its owner only, and the slip shows what is known and leaves room for the rest.
 * The tests share one database and are not rolled back, so every test uses its own users.
 */
@SpringBootTest
@Testcontainers
@Import(Bench.class)
class SlipPagesTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private Bench bench;

    @Autowired
    private ProcessedCaseRepository processedCaseRepository;

    @Autowired
    private CartridgeBatchRepository cartridgeBatchRepository;

    @Autowired
    private CommentRepository commentRepository;

    @Autowired
    private ProcessedCaseService processedCaseService;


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

    private static final String CODE = "[2-9A-HJ-NP-Z]{5}";

    private ProcessedCase cases(Bench.Setup setup) {
        return processedCaseRepository.findByIdAndOwner(setup.caseBatch(), setup.owner()).orElseThrow();
    }

    private CartridgeBatch cartridges(Bench.Setup setup, CartridgeBatch batch) {
        return cartridgeBatchRepository.findByIdAndOwner(batch.getId(), setup.owner()).orElseThrow();
    }

    @Test
    void shouldGiveEveryBatchACodeOfItsOwn() throws Exception {
        Bench.Setup setup = bench.setup("code-user");
        Load load = bench.load(setup, "42.5");
        CartridgeBatch first = cartridges(setup, bench.batch(setup, load, LocalDate.of(2026, 11, 1)));
        CartridgeBatch second = cartridges(setup, bench.batch(setup, load, LocalDate.of(2026, 11, 2)));
        ProcessedCase cases = cases(setup);

        // made by the database, without characters that are easily mixed up
        assertThat(cases.getCode()).matches(CODE);
        assertThat(first.getCode()).matches(CODE);
        assertThat(second.getCode()).matches(CODE).isNotEqualTo(first.getCode());

        // saving again does not change it
        cases.setQuantity(99);
        processedCaseService.save(cases, Map.of(), List.of());
        assertThat(cases(setup).getCode()).isEqualTo(cases.getCode());
        mvc.perform(send(post("/cartridge-batches/" + first.getId()), "code-user", Map.of(
                        "load", load.getId().toString(),
                        "processedCase", setup.caseBatch().toString(), "bulletLot", setup.bulletLot().toString(),
                        "powderLot", setup.powderLot().toString(), "primerLot", setup.primerLot().toString(),
                        "quantity", "19", "loadedOn", "2026-11-01", "code", "AAAAA")))
                .andExpect(status().is3xxRedirection());
        assertThat(cartridges(setup, first).getQuantity()).isEqualTo(19);
        assertThat(cartridges(setup, first).getCode()).isEqualTo(first.getCode());

        // lists and forms show it
        mvc.perform(get("/processed-cases").with(user("code-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(">H-" + cases.getCode() + "</code>")))
                .andExpect(content().string(containsString("href=\"/processed-cases/" + cases.getId() + "/slip\"")));
        mvc.perform(get("/cartridge-batches").with(user("code-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(">P-" + first.getCode() + "</code>")))
                .andExpect(content().string(containsString("href=\"/cartridge-batches/" + first.getId() + "/label\"")));
        mvc.perform(get("/processed-cases/" + cases.getId() + "/edit").with(user("code-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(">H-" + cases.getCode() + "</code>")))
                .andExpect(content().string(containsString("Laufzettel drucken")));
        mvc.perform(get("/cartridge-batches/" + first.getId() + "/edit").with(user("code-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(">P-" + first.getCode() + "</code>")))
                .andExpect(content().string(containsString("Etikett drucken")));
        // a new one has none yet
        mvc.perform(get("/processed-cases/new").with(user("code-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("name=\"q\"")))
                .andExpect(content().string(not(containsString("Laufzettel drucken"))));
    }

    @Test
    void shouldOpenABatchByItsCode() throws Exception {
        Bench.Setup setup = bench.setup("open-user");
        CartridgeBatch batch = cartridges(setup, bench.batch(setup, bench.load(setup, "42.5"), LocalDate.of(2026, 11, 1)));
        ProcessedCase cases = cases(setup);
        String caseTarget = "/processed-cases/" + cases.getId() + "/edit";
        String batchTarget = "/cartridge-batches/" + batch.getId() + "/edit";

        // as printed, as typed carelessly, and without the letter
        mvc.perform(get("/code").param("q", "H-" + cases.getCode()).with(user("open-user")))
                .andExpect(redirectedUrl(caseTarget));
        mvc.perform(get("/code").param("q", " h " + cases.getCode().toLowerCase() + " ").with(user("open-user")))
                .andExpect(redirectedUrl(caseTarget));
        mvc.perform(get("/code").param("q", cases.getCode()).with(user("open-user")))
                .andExpect(redirectedUrl(caseTarget));
        mvc.perform(get("/code").param("q", "P-" + batch.getCode()).with(user("open-user")))
                .andExpect(redirectedUrl(batchTarget));
        mvc.perform(get("/code").param("q", "p" + batch.getCode().toLowerCase()).with(user("open-user")))
                .andExpect(redirectedUrl(batchTarget));

        // the wrong kind, no code at all, nothing
        mvc.perform(get("/code").param("q", "P-" + cases.getCode()).with(user("open-user")))
                .andExpect(redirectedUrl("/"))
                .andExpect(flash().attribute("error", "Zu diesem Code gibt es keinen Eintrag."));
        mvc.perform(get("/code").param("q", "https://example.org/").with(user("open-user")))
                .andExpect(redirectedUrl("/"));
        mvc.perform(get("/code").with(user("open-user")))
                .andExpect(redirectedUrl("/"));

        // everybody may read: the code and the slips work for the batches of others as well
        bench.register("open-stranger");
        mvc.perform(get("/code").param("q", "H-" + cases.getCode()).with(user("open-stranger")))
                .andExpect(redirectedUrl(caseTarget));
        mvc.perform(get("/processed-cases/" + cases.getId() + "/slip").with(user("open-stranger")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(">H-" + cases.getCode() + "</span>")));
        mvc.perform(get("/cartridge-batches/" + batch.getId() + "/label").with(user("open-stranger")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(">P-" + batch.getCode() + "</span>")));
    }

    @Test
    void shouldPrintWhatIsKnownOfACaseBatchAndLeaveRoomForTheRest() throws Exception {
        Bench.Setup setup = bench.setup("slip-user");
        // fired once from the rifle, cleaned, neck sized; not trimmed, not measured, not completed
        UUID lot = bench.casingLot(setup.owner(), bench.casing(), "C-SLIP");
        UUID id = bench.caseBatch(setup.owner(), lot, false, Calibration.NECK, setup.rifle());
        ProcessedCase cases = processedCaseRepository.findByIdAndOwner(id, setup.owner()).orElseThrow();
        cases.setCaseLength(null);
        processedCaseService.save(cases, Map.of(CaseStep.CLEAN, LocalDate.of(2026, 10, 3)), List.of());
        String code = "H-" + cases.getCode();

        String page = mvc.perform(get("/processed-cases/" + id + "/slip").with(user("slip-user")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        // four copies, each with the code
        assertThat(page.split("<article class=\"lb-slip\"", -1)).hasSize(5);
        assertThat(page.split(">" + code + "</span>", -1)).hasSize(5);
        assertThat(page).contains("<title>Hülsencharge " + code + " – Ladebuch</title>", "data-print",
                "href=\"/processed-cases/" + id + "/edit\"");
        // no navigation on paper
        assertThat(page).doesNotContain("Hauptnavigation");
        // known: printed
        assertThat(page).contains(
                ">Lapua Match 6.5 Creedmoor</span>", ">C-SLIP</span>", ">100</span>", ">1×</span>",
                ">TRG slip-user (6.5 Creedmoor)</span>", ">01.10.2026</span>", ">03.10.2026</span>",
                ">Hornady SIZING NECK, 6.5 Creedmoor (Halskalibriert)</span>");
        // done and not done: one box is ticked for the step, one for the sizing
        assertThat(page.split("lb-slip-box lb-slip-box-checked", -1)).hasSize(1 + 4 * 2);
        assertThat(page).contains(">Waschen</span>", ">Aufweiten</span>", ">Wollwischer</span>", ">Trimmen</span>", ">Zündern</span>",
                ">Halskalibriert</span>");
        // unknown: room to write for length, capacity, day of completion and the eight open steps, among others
        assertThat(page.split("lb-slip-value lb-slip-blank", -1).length).isGreaterThan(4 * 10);
    }

    @Test
    void shouldPrintWhatIsInTheCartridgesOnTheLabel() throws Exception {
        Bench.Setup setup = bench.setup("label-user");
        CartridgeBatch batch = bench.batch(setup, bench.load(setup, "42.5"), LocalDate.of(2026, 11, 1));
        // the first comment is the note of the label
        for (String text : List.of("Leiter, Stufe 3", "später: 300 m enger")) {
            Comment comment = new Comment();
            comment.setAuthor(setup.owner());
            comment.setCreatedAt(Instant.now());
            comment.setText(text);
            comment.setCartridgeBatch(batch.getId());
            commentRepository.save(comment);
        }
        String code = "P-" + cartridges(setup, batch).getCode();

        String page = mvc.perform(get("/cartridge-batches/" + batch.getId() + "/label").with(user("label-user")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(page.split("<article class=\"lb-slip\"", -1)).hasSize(5);
        assertThat(page.split(">" + code + "</span>", -1)).hasSize(5);
        assertThat(page).contains("<title>Patronencharge " + code + " – Ladebuch</title>",
                "href=\"/cartridge-batches/" + batch.getId() + "/edit\"");
        assertThat(page).contains(
                ">6.5 Creedmoor</span>", ">Hornady ELD Match, 140 gr</span>", ">Vihtavuori N555</span>", ">42.5 gr</span>",
                ">CCI BR-4</span>", ">Lapua Match, 0× verschossen</span>", ">71.12 mm (2.800 in)</span>",
                ">20</span>", ">01.11.2026</span>", ">TRG label-user (6.5 Creedmoor)</span>",
                ">B-label-user</span>", ">P-label-user</span>", ">Z-label-user</span>",
                ">C-label-user, Charge H-" + cases(setup).getCode() + "</span>", ">Leiter, Stufe 3</span>");
        // room to write when they were shot
        assertThat(page).contains(">Verschossen am</span>");
    }
}
