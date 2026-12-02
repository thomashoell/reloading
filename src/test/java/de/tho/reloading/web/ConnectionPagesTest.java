package de.tho.reloading.web;

import de.tho.reloading.entity.CartridgeBatch;
import de.tho.reloading.entity.Load;
import de.tho.reloading.repository.CartridgeBatchRepository;
import de.tho.reloading.repository.ProcessedCaseRepository;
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
 * The page of an entry links what it is made of and what was made of it, see Connections.
 * The tests share one database and are not rolled back, so every test uses its own users.
 */
@SpringBootTest
@Testcontainers
@Import(Bench.class)
class ConnectionPagesTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private Bench bench;

    @Autowired
    private ProcessedCaseRepository cases;

    @Autowired
    private CartridgeBatchRepository batches;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void shouldLinkWhatIsMadeOfWhat() throws Exception {
        Bench.Setup setup = bench.setup("connection-user");
        Load load = bench.loadOfLots(setup, "42.5");
        CartridgeBatch batch = bench.batch(setup, load, LocalDate.of(2026, 11, 1));
        // the code is made by the database: read back
        String code = "P-" + batches.findById(batch.getId()).orElseThrow().getCode();
        String caseCode = "H-" + cases.findById(setup.caseBatch()).orElseThrow().getCode();

        // a cartridge batch leads to its load, case batch and lots
        mvc.perform(get("/cartridge-batches/" + batch.getId() + "/edit").with(user("connection-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Verknüpfungen")))
                .andExpect(content().string(containsString("Gemacht aus")))
                .andExpect(content().string(containsString("href=\"/loads/" + load.getId() + "/edit\"")))
                .andExpect(content().string(containsString("href=\"/processed-cases/" + setup.caseBatch() + "/edit\"><code class=\"lb-code\">" + caseCode + "</code></a>")))
                .andExpect(content().string(containsString("href=\"/bullet-lots/" + setup.bulletLot() + "/edit\"><span>B-connection-user</span></a>")))
                .andExpect(content().string(containsString("href=\"/powder-lots/" + setup.powderLot() + "/edit\"")))
                .andExpect(content().string(containsString("href=\"/primer-lots/" + setup.primerLot() + "/edit\"")));

        // a lot to the loads and cartridge batches made of it
        mvc.perform(get("/bullet-lots/" + setup.bulletLot() + "/edit").with(user("connection-user")))
                .andExpect(content().string(containsString("Verwendet in")))
                .andExpect(content().string(containsString("href=\"/loads/" + load.getId() + "/edit\"")))
                .andExpect(content().string(containsString("href=\"/cartridge-batches/" + batch.getId() + "/edit\"><code class=\"lb-code\">" + code + "</code></a>")));
        // a casing lot to its case batches and what was made of them
        mvc.perform(get("/casing-lots/" + setup.casingLot() + "/edit").with(user("connection-user")))
                .andExpect(content().string(containsString("href=\"/processed-cases/" + setup.caseBatch() + "/edit\"")))
                .andExpect(content().string(containsString("href=\"/cartridge-batches/" + batch.getId() + "/edit\"")));
        // a case batch to its casing lot and what was made of it
        mvc.perform(get("/processed-cases/" + setup.caseBatch() + "/edit").with(user("connection-user")))
                .andExpect(content().string(containsString("href=\"/casing-lots/" + setup.casingLot() + "/edit\"")))
                .andExpect(content().string(containsString("href=\"/loads/" + load.getId() + "/edit\"")))
                .andExpect(content().string(containsString("href=\"/cartridge-batches/" + batch.getId() + "/edit\"")));
        // a load to its lots and cartridges
        mvc.perform(get("/loads/" + load.getId() + "/edit").with(user("connection-user")))
                .andExpect(content().string(containsString("href=\"/bullet-lots/" + setup.bulletLot() + "/edit\"")))
                .andExpect(content().string(containsString("href=\"/cartridge-batches/" + batch.getId() + "/edit\"")));

        // a lot nothing was made of has nothing to show
        java.util.UUID unused = bench.bulletLot(setup.owner(), bench.bullet(), "B-unused-connection-user");
        mvc.perform(get("/bullet-lots/" + unused + "/edit").with(user("connection-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("Verknüpfungen"))));
        // somebody else may look at it, the links are the ones of its owner
        bench.register("connection-stranger");
        mvc.perform(get("/cartridge-batches/" + batch.getId() + "/edit").with(user("connection-stranger")))
                .andExpect(content().string(containsString("href=\"/loads/" + load.getId() + "/edit\"")));
    }
}
