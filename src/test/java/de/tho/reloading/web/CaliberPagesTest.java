package de.tho.reloading.web;

import de.tho.reloading.repository.CaliberRepository;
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

import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The list of calibers and the page of one caliber, with the rows of the seed changesets: 145 calibers, 141 of
 * them with figures. The list only carries the columns it shows, the rest is on the page of the caliber.
 */
@SpringBootTest
@Testcontainers
class CaliberPagesTest {

    private static final String USER = "caliber-subject";

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserService userService;

    @Autowired
    private CaliberRepository caliberRepository;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        userService.register(USER, "caliber");
    }

    private UUID id(String name) {
        return caliberRepository.findByName(name).orElseThrow().getId();
    }

    @Test
    void shouldListCalibersWithTheirMainFigures() throws Exception {
        mvc.perform(get("/calibers").param("q", ".204").with(user(USER)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("href=\"/calibers/" + id(".204 Ruger") + "\">.204 Ruger</a>")))
                .andExpect(content().string(containsString(">Büchse</td>")))
                .andExpect(content().string(containsString(">.204 in (5.18 mm)</td>")))
                .andExpect(content().string(containsString(">47 mm (1.85 in)</td>")))
                .andExpect(content().string(containsString(">4050 bar</td>")))
                .andExpect(content().string(containsString("Einträge 1–1 von 1")))
                // what the list does not show is not sent either
                .andExpect(content().string(not(containsString("Small Rifle"))));
    }

    @Test
    void shouldPageCalibersInTheDatabase() throws Exception {
        mvc.perform(get("/calibers").with(user(USER)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Einträge 1–20 von 145")))
                .andExpect(content().string(containsString("href=\"/calibers?page=8\"")));
        mvc.perform(get("/calibers").param("page", "8").with(user(USER)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Einträge 141–145 von 145")));
        // a page beyond the end shows the last one
        mvc.perform(get("/calibers").param("page", "99").with(user(USER)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Einträge 141–145 von 145")));
    }

    @Test
    void shouldFilterCalibersByNameOtherNameAndKind() throws Exception {
        // "9x19" is another name of the 9 mm Luger
        mvc.perform(get("/calibers").param("q", "9X19").with(user(USER)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(">9 mm Luger</a>")))
                .andExpect(content().string(containsString("Einträge 1–1 von 1")));
        mvc.perform(get("/calibers").param("category", "HANDGUN").param("size", "50").with(user(USER)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(">.45 ACP</a>")))
                .andExpect(content().string(not(containsString(">6.5 Creedmoor</a>"))))
                .andExpect(content().string(containsString("Einträge 1–33 von 33")));
        mvc.perform(get("/calibers").param("q", "magnum").param("category", "HANDGUN").with(user(USER)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(">.357 Magnum</a>")))
                .andExpect(content().string(not(containsString(">.300 Winchester Magnum</a>"))));
        // nothing in the search text is a wildcard
        mvc.perform(get("/calibers").param("q", "%").with(user(USER)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Keine Einträge gefunden.")));
        // an unknown kind is no filter
        mvc.perform(get("/calibers").param("category", "nonsense").with(user(USER)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("von 145")));
    }

    @Test
    void shouldShowEverythingAboutOneCaliber() throws Exception {
        mvc.perform(get("/calibers/" + id("6.5 Creedmoor")).with(user(USER)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<h1>6.5 Creedmoor</h1>")))
                .andExpect(content().string(containsString(">Büchse<")))
                .andExpect(content().string(containsString(">.264 in (6.71 mm)<")))
                .andExpect(content().string(containsString(">48.77 mm (1.92 in)<")))
                .andExpect(content().string(containsString(">randlos<")))
                .andExpect(content().string(containsString(">Maximaler Gasdruck C.I.P.<")))
                .andExpect(content().string(containsString(">4350 bar (63091 psi)<")))
                .andExpect(content().string(not(containsString("SAAMI"))))
                .andExpect(content().string(containsString(">45.79 gr H₂O (2.967 cm³)<")))
                .andExpect(content().string(not(containsString("geschätzt"))))
                .andExpect(content().string(containsString(">Large Rifle<")))
                .andExpect(content().string(containsString(">2007<")));
    }

    @Test
    void shouldShowOtherNamesAndMarkEstimates() throws Exception {
        mvc.perform(get("/calibers/" + id("9 mm Luger")).with(user(USER)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("9x19mm Parabellum")));
        mvc.perform(get("/calibers/" + id(".17 Hornady Magnum Rimfire")).with(user(USER)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(">Randfeuer<")))
                .andExpect(content().string(containsString("geschätzt, ohne Quelle")));
    }

    @Test
    void shouldShowACaliberThatIsOnlyKnownByName() throws Exception {
        mvc.perform(get("/calibers/" + id("6 mm GT")).with(user(USER)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<h1>6 mm GT</h1>")))
                .andExpect(content().string(containsString("Zu diesem Kaliber sind keine Werte hinterlegt.")));
    }

    @Test
    void shouldAnswerNotFoundForAnUnknownCaliber() throws Exception {
        mvc.perform(get("/calibers/" + UUID.randomUUID()).with(user(USER)))
                .andExpect(status().isNotFound());
    }
}
