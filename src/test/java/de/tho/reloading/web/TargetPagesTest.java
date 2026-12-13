package de.tho.reloading.web;

import de.tho.reloading.entity.CartridgeBatch;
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

import java.time.LocalDate;

import static de.tho.reloading.Logins.user;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Sighting-in targets to print: the form that takes rifle, caliber and load from what the user has, and the sheet.
 * The geometry is tested in TargetSheetTest.
 * The tests share one database and are not rolled back, so every test uses its own users.
 */
@SpringBootTest
@Testcontainers
@Import(Bench.class)
class TargetPagesTest {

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
    void shouldFillTheFormFromACartridgeBatchOrARifle() throws Exception {
        Bench.Setup setup = bench.setup("target-user");
        CartridgeBatch batch = bench.batch(setup, bench.loadOfLots(setup, "42.5"), LocalDate.of(2026, 11, 30));

        // empty to begin with: 100 m in clicks of 1/10 MIL
        mvc.perform(get("/targets").with(user("target-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("name=\"rifle\" value=\"\"")))
                .andExpect(content().string(containsString("<option value=\"MIL\" selected=\"selected\">1/10 MIL</option>")))
                .andExpect(content().string(containsString("<option value=\"100\" selected=\"selected\">100 m</option>")))
                .andExpect(content().string(containsString("<option value=\"1000\">1000 m</option>")))
                .andExpect(content().string(containsString("aria-current=\"page\">Anschussscheibe<")));
        // from the page of a cartridge batch, and its list
        mvc.perform(get("/cartridge-batches").with(user("target-user")))
                .andExpect(content().string(containsString("href=\"/targets?batch=" + batch.getId() + "\"")));
        mvc.perform(get("/cartridge-batches/" + batch.getId() + "/edit").with(user("target-user")))
                .andExpect(content().string(containsString("href=\"/targets?batch=" + batch.getId() + "\">Anschussscheibe")));
        mvc.perform(get("/targets").param("batch", batch.getId().toString()).with(user("target-user")))
                .andExpect(content().string(containsString("name=\"rifle\" value=\"TRG target-user\"")))
                .andExpect(content().string(containsString("name=\"caliber\" value=\"6.5 Creedmoor\"")))
                // of the cartridges only their code
                .andExpect(content().string(containsString("name=\"cartridges\" value=\"P-")))
                .andExpect(content().string(not(containsString("Vihtavuori N555, Hornady ELD Match 140 gr (9.1 g) &middot; P-"))))
                .andExpect(content().string(not(containsString("Zielfernrohr"))));
        mvc.perform(get("/targets").param("rifle", setup.rifle().toString()).with(user("target-user")))
                .andExpect(content().string(containsString("name=\"rifle\" value=\"TRG target-user\"")))
                .andExpect(content().string(containsString("name=\"caliber\" value=\"6.5 Creedmoor\"")))
                .andExpect(content().string(containsString("name=\"cartridges\" value=\"\"")));

        // somebody else's is not taken
        bench.register("target-stranger");
        mvc.perform(get("/targets").param("batch", batch.getId().toString()).with(user("target-stranger")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("name=\"rifle\" value=\"\"")))
                .andExpect(content().string(not(containsString("TRG target-user"))));
    }

    @Test
    void shouldDrawTheSheet() throws Exception {
        bench.register("sheet-user");

        mvc.perform(get("/targets/sheet").param("raster", "MIL").param("distance", "100")
                        .param("rifle", "TRG <b>22</b>").param("caliber", "6.5 Creedmoor").param("cartridges", "P-4MT9X")
                        .with(user("sheet-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("viewBox=\"0 0 194.0 281.0\"")))
                .andExpect(content().string(containsString("1 Kästchen = 1 Klick (1/10 MIL) = 10 mm auf 100 m")))
                .andExpect(content().string(containsString("GEE: 4 cm hoch auf 100 m")))
                .andExpect(content().string(containsString("class=\"lb-target-gee\"")))
                .andExpect(content().string(not(containsString("class=\"lb-target-sub\""))))
                // what was typed is text on the sheet, nothing else
                .andExpect(content().string(containsString("<dd>TRG &lt;b&gt;22&lt;/b&gt;</dd>")))
                .andExpect(content().string(containsString("<dt>Patronencharge:</dt>")))
                .andExpect(content().string(containsString("<dd>P-4MT9X</dd>")))
                .andExpect(content().string(not(containsString("Zielfernrohr"))))
                .andExpect(content().string(containsString("<dd>100 m</dd>")))
                .andExpect(content().string(containsString("<dd class=\"lb-target-blank\"></dd>")))
                .andExpect(content().string(containsString("Kontrollmaß 50 mm")));

        // farther away: larger cells, the clicks of 100 m dashed in between, no line for 100 m
        mvc.perform(get("/targets/sheet").param("raster", "MOA").param("distance", "300").with(user("sheet-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("1 Kästchen = 1 Klick (1/4 MOA) = 21.82 mm auf 300 m")))
                .andExpect(content().string(containsString("Gestrichelt: 7.27 mm, die Breite eines Klicks auf 100 m")))
                .andExpect(content().string(containsString("class=\"lb-target-sub\"")))
                .andExpect(content().string(not(containsString("class=\"lb-target-gee\""))))
                .andExpect(content().string(containsString("<dd>300 m</dd>")));

        // without anything said, and with a distance there is none for: 100 m, 1/10 MIL
        mvc.perform(get("/targets/sheet").param("distance", "150").with(user("sheet-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("= 10 mm auf 100 m")));
        mvc.perform(get("/targets/sheet").param("raster", "FURLONG").with(user("sheet-user")))
                .andExpect(status().isBadRequest());
    }
}
