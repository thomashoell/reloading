package de.tho.reloading.web;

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

import static de.tho.reloading.Logins.viewer;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The search behind the select boxes of master data: words that all have to occur, an optional caliber for
 * casings and bullets, the first 20 matches and how many there are. Every user who is logged in may search.
 */
@SpringBootTest
@Testcontainers
@Import(Bench.class)
class SearchPagesTest {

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
        bench.register("search-user");
    }

    @Test
    void shouldFindBulletsByWordsInTheUnitOfTheUser() throws Exception {
        mvc.perform(get("/search/bullets").param("q", "eld 264 140").with(viewer("search-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("\"text\":\"Hornady ELD Match, .264 in (6.71 mm), 140 gr (9.1 g)\"")))
                .andExpect(content().string(containsString("\"total\":1")));
        // without words the first 20 of all 150
        mvc.perform(get("/search/bullets").with(viewer("search-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("\"total\":150")));
    }

    @Test
    void shouldOfferOnlyWhatFitsTheCaliber() throws Exception {
        String creedmoor = bench.creedmoor().toString();

        mvc.perform(get("/search/bullets").param("q", "168").param("caliber", creedmoor).with(viewer("search-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("\"total\":0")));
        // the caliber is clear, so a casing is only its manufacturer and model
        mvc.perform(get("/search/casings").param("caliber", creedmoor).with(viewer("search-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("\"text\":\"Lapua Match\"")))
                .andExpect(content().string(not(containsString("Creedmoor"))));
        // without a caliber casings carry theirs; "6.5" leaves out the 6 mm Creedmoor
        mvc.perform(get("/search/casings").param("q", "lapua 6.5 creedmoor").with(viewer("search-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("\"text\":\"Lapua Match 6.5 Creedmoor\"")))
                .andExpect(content().string(not(containsString("6 mm Creedmoor"))));
    }

    @Test
    void shouldFindCalibersByOtherNamesAndTheOtherProducts() throws Exception {
        mvc.perform(get("/search/calibers").param("q", "308 Win.").with(viewer("search-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("\"text\":\".308 Winchester\"")));
        mvc.perform(get("/search/powders").param("q", "n55").with(viewer("search-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("\"text\":\"Vihtavuori N555\"")));
        mvc.perform(get("/search/primers").param("q", "br-4").with(viewer("search-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("\"text\":\"CCI BR-4 (Small Rifle)\"")));
        mvc.perform(get("/search/rifles").with(viewer("search-user")))
                .andExpect(status().isNotFound());
    }
}
