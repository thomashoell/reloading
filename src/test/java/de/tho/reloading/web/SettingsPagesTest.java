package de.tho.reloading.web;

import de.tho.reloading.utility.UserRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static de.tho.reloading.Logins.user;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Users are shown with their names from the identity provider, and dates in the format they chose.
 * The tests share one database and are not rolled back, so every test uses its own users.
 */
@SpringBootTest
@Testcontainers
@Import(Bench.class)
class SettingsPagesTest {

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

    /** A login through the identity provider, with names. */
    private static RequestPostProcessor oidc(String subject, String givenName, String familyName) {
        return SecurityMockMvcRequestPostProcessors.oidcLogin()
                .idToken(token -> token.subject(subject).claim("preferred_username", subject)
                        .claim("given_name", givenName).claim("family_name", familyName))
                .authorities(UserRole.EDITOR.authorities().stream()
                        .<org.springframework.security.core.GrantedAuthority>map(SimpleGrantedAuthority::new).toList());
    }

    @Test
    void shouldShowTheNameAndNotTheUserName() throws Exception {
        mvc.perform(get("/").with(oidc("anna-oidc", "Anna", "Schmidt")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<span>Anna Schmidt</span>")))
                .andExpect(content().string(not(containsString("<span>anna-oidc</span>"))));
        mvc.perform(get("/settings").with(oidc("anna-oidc", "Anna", "Schmidt")))
                .andExpect(content().string(containsString(">Anna Schmidt</dd>")))
                .andExpect(content().string(containsString(">anna-oidc</dd>")));
        // renamed there, renamed here
        mvc.perform(get("/").with(oidc("anna-oidc", "Anna", "Meier")))
                .andExpect(content().string(containsString("<span>Anna Meier</span>")));
    }

    @Test
    void shouldShowDatesInTheFormatOfTheUser() throws Exception {
        bench.setup("date-format-user");

        // German by default
        mvc.perform(get("/processed-cases").with(user("date-format-user")))
                .andExpect(content().string(containsString(">01.10.2026</td>")))
                .andExpect(content().string(containsString("name=\"lb-date-format\" content=\"dd.MM.yyyy\" data-placeholder=\"TT.MM.JJJJ\"")));
        mvc.perform(get("/settings").with(user("date-format-user")))
                .andExpect(content().string(containsString(">Deutsch (31.12.2026)<")))
                .andExpect(content().string(containsString(">ISO 8601 (2026-12-31)<")));

        mvc.perform(post("/settings").with(user("date-format-user")).with(csrf())
                        .param("weightUnit", "GRAIN").param("lengthUnit", "MILLIMETER").param("dateFormat", "ISO"))
                .andExpect(redirectedUrl("/settings"));
        mvc.perform(get("/processed-cases").with(user("date-format-user")))
                .andExpect(content().string(containsString(">2026-10-01</td>")))
                .andExpect(content().string(containsString("content=\"yyyy-MM-dd\" data-placeholder=\"JJJJ-MM-TT\"")));
        // somebody else keeps theirs
        bench.setup("date-format-other");
        mvc.perform(get("/processed-cases").with(user("date-format-other")))
                .andExpect(content().string(containsString(">01.10.2026</td>")));

        // saved without a format, it stays
        mvc.perform(post("/settings").with(user("date-format-user")).with(csrf())
                        .param("weightUnit", "GRAM").param("lengthUnit", "MILLIMETER"))
                .andExpect(redirectedUrl("/settings"));
        mvc.perform(get("/processed-cases").with(user("date-format-user")))
                .andExpect(content().string(containsString(">2026-10-01</td>")));
    }
}
