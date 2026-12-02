package de.tho.reloading.web;

import de.tho.reloading.entity.Rifle;
import de.tho.reloading.repository.RifleRepository;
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

import static de.tho.reloading.Logins.admin;
import static de.tho.reloading.Logins.user;
import static de.tho.reloading.Logins.viewer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * What the roles allow: everybody reads the data of everybody, an editor creates data and changes their own,
 * an administrator also changes the data of others. The role comes with the
 * login, here from {@link de.tho.reloading.Logins}; how it is read from Keycloak is tested in KeycloakRolesTest.
 */
@SpringBootTest
@Testcontainers
@Import(Bench.class)
class RolePagesTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private Bench bench;

    @Autowired
    private RifleRepository rifleRepository;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void shouldLetAViewerReadButNotCreateOrChange() throws Exception {
        Bench.Setup setup = bench.setup("role-viewer");

        mvc.perform(get("/rifles").with(viewer("role-viewer")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("TRG role-viewer")))
                .andExpect(content().string(containsString(">Betrachter</span>")))
                // nothing is offered that would be refused
                .andExpect(content().string(not(containsString("href=\"/rifles/new\""))));
        mvc.perform(get("/loads").with(viewer("role-viewer")))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("href=\"/loads/new\""))));
        mvc.perform(get("/calibers").with(viewer("role-viewer")))
                .andExpect(status().isOk());

        mvc.perform(get("/rifles/new").with(viewer("role-viewer")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/cartridge-batches/new").with(viewer("role-viewer")))
                .andExpect(status().isForbidden());
        mvc.perform(post("/rifles").with(viewer("role-viewer")).with(csrf()).param("name", "Tikka"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/rifles/" + setup.rifle()).with(viewer("role-viewer")).with(csrf()).param("name", "Tikka"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/rifles/" + setup.rifle() + "/delete").with(viewer("role-viewer")).with(csrf()))
                .andExpect(status().isForbidden());
        assertThat(rifleRepository.findByOwner(setup.owner())).hasSize(1);
    }

    @Test
    void shouldLetAViewerChangeTheirOwnSettingsAndLogOut() throws Exception {
        bench.register("role-settings");

        mvc.perform(post("/settings").with(viewer("role-settings")).with(csrf())
                        .param("weightUnit", "GRAM").param("lengthUnit", "INCH"))
                .andExpect(status().is3xxRedirection());
        mvc.perform(post("/logout").with(viewer("role-settings")).with(csrf()))
                .andExpect(status().is3xxRedirection());
    }

    @Test
    void shouldLetEditorAndAdministratorCreateAndChange() throws Exception {
        bench.setup("role-editor");
        bench.setup("role-admin");

        mvc.perform(get("/rifles").with(user("role-editor")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(">Bearbeiter</span>")))
                .andExpect(content().string(containsString("href=\"/rifles/new\"")));
        mvc.perform(get("/rifles/new").with(user("role-editor")))
                .andExpect(status().isOk());
        mvc.perform(get("/rifles").with(admin("role-admin")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(">Administrator</span>")))
                .andExpect(content().string(containsString("href=\"/rifles/new\"")));
        // the request gets to the controller: a form with mistakes, not a refusal
        mvc.perform(post("/rifles").with(admin("role-admin")).with(csrf()).param("name", ""))
                .andExpect(status().isOk());
    }

    @Test
    void shouldLetOnlyAnAdministratorChangeTheDataOfOthers() throws Exception {
        Bench.Setup setup = bench.setup("role-owner");
        bench.register("role-colleague");
        bench.register("role-boss");
        Rifle rifle = rifleRepository.findByIdAndOwner(setup.rifle(), setup.owner()).orElseThrow();

        // another editor reads it and is refused when changing it
        mvc.perform(get("/rifles/" + rifle.getId() + "/edit").with(user("role-colleague")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Eintrag von <strong>role-owner</strong>")))
                .andExpect(content().string(containsString("Du kannst ihn ansehen, aber nicht ändern.")))
                .andExpect(content().string(containsString("<fieldset disabled=\"disabled\">")))
                .andExpect(content().string(not(containsString(">Speichern</button>"))))
                .andExpect(content().string(not(containsString("In den Papierkorb"))));
        mvc.perform(post("/rifles/" + rifle.getId()).with(user("role-colleague")).with(csrf())
                        .param("name", "Taken Over").param("manufacturer", rifle.getManufacturer().toString())
                        .param("caliber", rifle.getCaliber().toString()))
                .andExpect(status().isForbidden());
        mvc.perform(post("/rifles/" + rifle.getId() + "/delete").with(user("role-colleague")).with(csrf()))
                .andExpect(status().isForbidden());

        // an administrator changes it; it stays with its owner
        mvc.perform(get("/rifles/" + rifle.getId() + "/edit").with(admin("role-boss")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Du änderst ihn als Administrator")))
                .andExpect(content().string(containsString(">Speichern</button>")));
        mvc.perform(post("/rifles/" + rifle.getId()).with(admin("role-boss")).with(csrf())
                        .param("name", "Renamed By Boss").param("manufacturer", rifle.getManufacturer().toString())
                        .param("caliber", rifle.getCaliber().toString()))
                .andExpect(status().is3xxRedirection());
        Rifle changed = rifleRepository.findByIdAndOwner(rifle.getId(), setup.owner()).orElseThrow();
        assertThat(changed.getName()).isEqualTo("Renamed By Boss");
        assertThat(rifleRepository.findByOwner(bench.register("role-boss"))).isEmpty();

        // an administrator sees "Bearbeiten" on rows of others, an editor "Ansehen"
        mvc.perform(get("/rifles").param("scope", "all").with(admin("role-boss")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Renamed By Boss")))
                .andExpect(content().string(containsString(">role-owner</td>")));
    }

    @Test
    void shouldAnswerNotFoundAndNotForbiddenToAnEditorForWhatIsNotThere() throws Exception {
        bench.register("role-missing");

        mvc.perform(get("/rifles/" + UUID.randomUUID() + "/edit").with(user("role-missing")))
                .andExpect(status().isNotFound());
    }
}
