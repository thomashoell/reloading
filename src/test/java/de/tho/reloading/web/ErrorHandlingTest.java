package de.tho.reloading.web;

import jakarta.servlet.RequestDispatcher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * What a user sees when something goes wrong: a text of the application, never a technical one.
 * <p>
 * The error pages are asked for directly at /error with the status the container would hand over. That shows
 * which page belongs to which status and what is on it; it does not show that a failing request ends there,
 * because MockMvc has no container that forwards it.
 */
@SpringBootTest
@Testcontainers
@Import(Bench.class)
class ErrorHandlingTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private Bench bench;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void shouldSayInPlainWordsWhatCanNotBeRead() throws Exception {
        Bench.Setup setup = bench.setup("mismatch-user");

        // letters where a number, a date or an id belongs
        mvc.perform(post("/processed-cases").with(user("mismatch-user")).with(csrf())
                        .param("casingLot", "kein-los").param("quantity", "viele").param("processedOn", "gestern")
                        .param("timesFired", "0").param("caseLength", "lang"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Bitte einen Eintrag aus der Liste wählen.")))
                .andExpect(content().string(containsString("Bitte eine ganze Zahl eingeben.")))
                .andExpect(content().string(containsString("Bitte ein Datum eingeben.")))
                .andExpect(content().string(containsString("Bitte eine Zahl eingeben.")))
                .andExpect(content().string(not(containsString("Failed to convert"))))
                .andExpect(content().string(not(containsString("java."))));
        // a unit that does not exist
        mvc.perform(post("/settings").with(user("mismatch-user")).with(csrf())
                        .param("weightUnit", "STONE").param("lengthUnit", "MILLIMETER"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Dieser Wert ist nicht lesbar.")))
                .andExpect(content().string(not(containsString("Failed to convert"))));
    }

    @Test
    void shouldAnswerNotFoundForWhatIsNotThereOrNotOurs() throws Exception {
        bench.register("lost-user");

        mvc.perform(get("/loads/" + UUID.randomUUID() + "/edit").with(user("lost-user")))
                .andExpect(status().isNotFound());
        mvc.perform(get("/no-such-page").with(user("lost-user")))
                .andExpect(status().isNotFound());
        // not an id at all
        mvc.perform(get("/loads/abc/edit").with(user("lost-user")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldHaveAPageOfItsOwnForEveryKindOfError() throws Exception {
        bench.register("error-page-user");

        errorPage(404, "Nicht gefunden");
        errorPage(403, "Nicht erlaubt");
        errorPage(413, "Datei zu groß");
        errorPage(400, "Ungültige Anfrage");
        errorPage(500, "Das hat nicht geklappt");
    }

    private void errorPage(int status, String title) throws Exception {
        mvc.perform(get("/error").requestAttr(RequestDispatcher.ERROR_STATUS_CODE, status)
                        .requestAttr(RequestDispatcher.ERROR_MESSAGE, "INTERNAL-DETAIL")
                        .accept(MediaType.TEXT_HTML).with(user("error-page-user")))
                .andExpect(status().is(status))
                .andExpect(content().string(containsString("<h1>" + title + "</h1>")))
                .andExpect(content().string(containsString("Fehler " + status)))
                .andExpect(content().string(containsString("Zur Startseite")))
                // nothing of the failure itself
                .andExpect(content().string(not(containsString("INTERNAL-DETAIL"))))
                .andExpect(content().string(not(containsString("Whitelabel"))));
    }
}
