package de.tho.reloading.web;

import de.tho.reloading.entity.CartridgeBatch;
import de.tho.reloading.entity.Load;
import de.tho.reloading.entity.ProcessedCase;
import de.tho.reloading.entity.Rifle;
import de.tho.reloading.entity.VelocitySeries;
import de.tho.reloading.repository.CartridgeBatchRepository;
import de.tho.reloading.repository.PowderLotRepository;
import de.tho.reloading.repository.ProcessedCaseRepository;
import de.tho.reloading.repository.RifleRepository;
import de.tho.reloading.service.VelocitySeriesService;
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

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static de.tho.reloading.Logins.user;
import static org.assertj.core.api.Assertions.assertThat;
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
 * What a cartridge batch was made of stays as it was, so that it can be traced back: lots and case batches it
 * used, the batch itself once it has velocity series or its cases were collected, and caliber, barrel and twist
 * of the rifle it was loaded for. Before that everything can still be corrected.
 * The tests share one database and are not rolled back, so every test uses its own users.
 */
@SpringBootTest
@Testcontainers
@Import(Bench.class)
class LockPagesTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

    @Autowired
    private CaseSources caseSources;

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private Bench bench;

    @Autowired
    private PowderLotRepository powderLotRepository;

    @Autowired
    private ProcessedCaseRepository processedCaseRepository;

    @Autowired
    private CartridgeBatchRepository cartridgeBatchRepository;

    @Autowired
    private RifleRepository rifleRepository;

    @Autowired
    private VelocitySeriesService velocitySeriesService;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void shouldKeepLotsThatCartridgesWereLoadedFrom() throws Exception {
        Bench.Setup setup = bench.setup("lock-lot-user");
        String url = "/powder-lots/" + setup.powderLot();

        // not used yet: can be corrected
        mvc.perform(get(url + "/edit").with(user("lock-lot-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("bleibt es, wie es ist"))));

        bench.batch(setup, bench.load(setup, "42.5"), LocalDate.of(2026, 11, 1));
        mvc.perform(get(url + "/edit").with(user("lock-lot-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("bleibt es, wie es ist")))
                .andExpect(content().string(not(containsString("In den Papierkorb"))));
        // only the size of the package can still be told
        mvc.perform(post(url).with(user("lock-lot-user")).with(csrf())
                        .param("product", bench.powder().toString()).param("lotNumber", "CHANGED")
                        .param("packageSize", "453.6"))
                .andExpect(status().is3xxRedirection());
        assertThat(powderLotRepository.findById(setup.powderLot()).orElseThrow()).satisfies(lot -> {
            assertThat(lot.getLotNumber()).isEqualTo("P-lock-lot-user");
            assertThat(lot.getPackageWeight()).isEqualByComparingTo("0.4536");
        });

        // the casing lot, through its case batch
        mvc.perform(get("/casing-lots/" + setup.casingLot() + "/edit").with(user("lock-lot-user")))
                .andExpect(content().string(containsString("bleibt es, wie es ist")));
        // measuring more bullets of a lot only tells more about it
        mvc.perform(post("/bullet-lots/" + setup.bulletLot() + "/measurements").with(user("lock-lot-user")).with(csrf())
                        .param("weights", "140.1"))
                .andExpect(status().is3xxRedirection());
    }

    @Test
    void shouldKeepCaseBatchesThatCartridgesWereLoadedFrom() throws Exception {
        Bench.Setup setup = bench.setup("lock-cases-user");
        bench.batch(setup, bench.load(setup, "42.5"), LocalDate.of(2026, 11, 1));
        String url = "/processed-cases/" + setup.caseBatch();

        mvc.perform(get(url + "/edit").with(user("lock-cases-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Aus dieser Charge sind schon Patronen geladen.")))
                .andExpect(content().string(not(containsString("In den Papierkorb"))));
        mvc.perform(post(url).with(user("lock-cases-user")).with(csrf())
                        .param("casingLot", setup.casingLot().toString()).param("quantity", "50")
                        .param("timesFired", "0").param("caseLength", "48.40"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Die Charge ist schon geladen.")));
        assertThat(processedCaseRepository.findById(setup.caseBatch()).orElseThrow().getQuantity()).isEqualTo(100);
    }

    @Test
    void shouldKeepCartridgeBatchesOnceTheyAreMeasuredOrTheirCasesCollected() throws Exception {
        Bench.Setup setup = bench.setup("lock-batch-user");
        Load load = bench.load(setup, "42.5");
        CartridgeBatch measured = bench.batch(setup, load, LocalDate.of(2026, 11, 1));
        CartridgeBatch collected = bench.batch(setup, load, LocalDate.of(2026, 11, 2));
        CartridgeBatch fresh = bench.batch(setup, load, LocalDate.of(2026, 11, 3));

        VelocitySeries series = new VelocitySeries();
        series.setOwner(setup.owner());
        series.setLoad(load.getId());
        series.setRifle(setup.rifle());
        series.setCartridgeBatch(measured.getId());
        series.setMeasuredOn(LocalDate.of(2026, 11, 4));
        velocitySeriesService.save(series, List.of(new BigDecimal("812.4")));
        ProcessedCase fired = processedCaseRepository.findById(
                bench.caseBatch(setup.owner(), setup.casingLot(), false, null, setup.rifle())).orElseThrow();
        caseSources.link(setup.owner(), fired.getId(), collected.getId());

        for (CartridgeBatch locked : List.of(measured, collected)) {
            mvc.perform(get("/cartridge-batches/" + locked.getId() + "/edit").with(user("lock-batch-user")))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("Zu dieser Charge gibt es Messreihen oder gesammelte Hülsen.")))
                    .andExpect(content().string(not(containsString("In den Papierkorb"))));
            mvc.perform(post("/cartridge-batches/" + locked.getId() + "/delete").with(user("lock-batch-user")).with(csrf()))
                    .andExpect(redirectedUrl("/cartridge-batches/" + locked.getId() + "/edit"));
        }
        assertThat(cartridgeBatchRepository.findById(collected.getId())).isPresent();
        mvc.perform(get("/cartridge-batches/" + fresh.getId() + "/edit").with(user("lock-batch-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("Zu dieser Charge gibt es Messreihen"))));
    }

    @Test
    void shouldKeepCaliberBarrelAndTwistOfARifleThatWasUsed() throws Exception {
        Bench.Setup setup = bench.setup("lock-rifle-user");
        Rifle rifle = rifleRepository.findById(setup.rifle()).orElseThrow();
        rifle.setLengthOfTwist(new BigDecimal("0.2032"));
        rifleRepository.save(rifle);
        bench.batch(setup, bench.load(setup, "42.5"), LocalDate.of(2026, 11, 1));

        mvc.perform(get("/rifles/" + rifle.getId() + "/edit").with(user("lock-rifle-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Kaliber, Lauf- und Dralllänge bleiben")));
        // name and weight change, the twist in the request is ignored
        mvc.perform(post("/rifles/" + rifle.getId()).with(user("lock-rifle-user")).with(csrf())
                        .param("name", "TRG renamed").param("manufacturer", bench.manufacturer("Sako").toString())
                        .param("caliber", bench.creedmoor().toString()).param("lengthOfTwist", "254")
                        .param("weight", "5.2"))
                .andExpect(status().is3xxRedirection());

        Rifle changed = rifleRepository.findById(rifle.getId()).orElseThrow();
        assertThat(changed.getName()).isEqualTo("TRG renamed");
        assertThat(changed.getWeight()).isEqualByComparingTo("5.2");
        assertThat(changed.getLengthOfTwist()).isEqualByComparingTo("0.2032");
    }
}
