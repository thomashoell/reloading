package de.tho.reloading.web;

import de.tho.reloading.entity.LandsMeasurement;
import de.tho.reloading.entity.Load;
import de.tho.reloading.repository.LandsMeasurementRepository;
import de.tho.reloading.repository.LoadRepository;
import de.tho.reloading.service.TrashService;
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
import java.util.UUID;

import static de.tho.reloading.Logins.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Where a bullet touches the lands of a rifle, and the warning for loads that come closer than the minimum jump.
 * The tests share one database and are not rolled back, so every test uses its own users.
 */
@SpringBootTest
@Testcontainers
@Import(Bench.class)
class LandsMeasurementPagesTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private Bench bench;

    @Autowired
    private LandsMeasurementRepository repository;

    @Autowired
    private LoadRepository loads;

    @Autowired
    private TrashService trash;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    /** A measurement of the rifle and the bullet of the setup, at a CBTO of 56 mm, minimum jump 1.2 mm. */
    private MockHttpServletRequestBuilder form(String url, Bench.Setup setup, String... changes) {
        java.util.Map<String, String> params = new java.util.LinkedHashMap<>();
        params.put("rifle", setup.rifle().toString());
        params.put("bullet", bench.bullet().toString());
        params.put("casingLot", setup.casingLot().toString());
        params.put("timesFired", "1");
        params.put("measuredOn", "2026-11-20");
        params.put("baseToOgive", "56.0");
        params.put("overallLength", "73.0");
        params.put("baseToShoulder", "39.10");
        params.put("minJump", "1.2");
        for (int i = 0; i < changes.length; i += 2) {
            params.put(changes[i], changes[i + 1]);
        }
        MockHttpServletRequestBuilder request = post(url).with(user(setup.subject())).with(csrf());
        params.forEach(request::param);
        return request;
    }

    private LandsMeasurement only(UUID owner) {
        assertThat(repository.findByOwner(owner)).hasSize(1);
        return repository.findByOwner(owner).getFirst();
    }

    /** A load of the setup for its rifle, at this CBTO in mm (null for none) and a COAL of 71.12 mm. */
    private Load load(Bench.Setup setup, String grains, String baseToOgive) {
        Load load = bench.loadOfLots(setup, grains);
        load.setRifle(setup.rifle());
        load.setBaseToOgive(baseToOgive == null ? null : new BigDecimal(baseToOgive).movePointLeft(3));
        return loads.save(load);
    }

    @Test
    void shouldStoreAMeasurementAndTellTheReference() throws Exception {
        Bench.Setup setup = bench.setup("lands-user");

        mvc.perform(get("/lands-measurements/new").param("rifle", setup.rifle().toString())
                        .with(user("lands-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Feldkontakt messen")))
                .andExpect(content().string(containsString("value=\"1.2\"")));

        mvc.perform(form("/lands-measurements", setup))
                .andExpect(redirectedUrlPattern("/lands-measurements/*/edit"));
        LandsMeasurement measurement = only(setup.owner());
        assertThat(measurement.getBaseToOgive()).isEqualByComparingTo("0.056");
        assertThat(measurement.getOverallLength()).isEqualByComparingTo("0.073");
        assertThat(measurement.getBaseToShoulder()).isEqualByComparingTo("0.0391");
        assertThat(measurement.getMinJump()).isEqualByComparingTo("0.0012");
        assertThat(measurement.getTimesFired()).isEqualTo(1);
        assertThat(measurement.getMeasuredOn()).isEqualTo(LocalDate.of(2026, 11, 20));

        mvc.perform(get("/lands-measurements/" + measurement.getId() + "/edit").with(user("lands-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Bezug für die Ladungsentwicklung")))
                // 56 - 1.2
                .andExpect(content().string(containsString("54.80 mm")))
                // 1 to 2 mm behind
                .andExpect(content().string(containsString("54.00 mm – 55.00 mm")));
        mvc.perform(get("/lands-measurements").with(user("lands-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("TRG lands-user")));
    }

    @Test
    void shouldRejectWhatDoesNotFitTheRifle() throws Exception {
        Bench.Setup setup = bench.setup("strict-lands-user");
        Bench.Setup other = bench.setup("other-lands-user");

        // .224 in a 6.5 Creedmoor
        mvc.perform(form("/lands-measurements", setup, "bullet", bench.bullet("73").toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Dieses Geschoss passt nicht zum Kaliber der Waffe.")));
        // somebody else's
        mvc.perform(form("/lands-measurements", setup, "rifle", other.rifle().toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Bitte eine Waffe aus der Liste wählen.")));
        mvc.perform(form("/lands-measurements", setup, "casingLot", other.casingLot().toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Bitte ein Hülsen-Los aus der Liste wählen.")));
        // the cases of another caliber
        UUID winchester = bench.casingLot(setup.owner(), bench.casing("Lapua", ".308 Winchester"), "W-strict");
        mvc.perform(form("/lands-measurements", setup, "casingLot", winchester.toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Diese Hülsen haben nicht das Kaliber der Waffe.")));
        mvc.perform(form("/lands-measurements", setup, "baseToOgive", ""))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Bitte die CBTO am Feldkontakt angeben.")));
        assertThat(repository.findByOwner(setup.owner())).isEmpty();
    }

    @Test
    void shouldWarnALoadThatComesTooCloseToTheLands() throws Exception {
        Bench.Setup setup = bench.setup("jump-user");
        mvc.perform(form("/lands-measurements", setup)).andExpect(status().is3xxRedirection());

        // 0.5 mm behind the lands
        Load close = load(setup, "42.5", "55.5");
        mvc.perform(get("/loads/" + close.getId() + "/edit").with(user("jump-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Achtung: nur 0.50 mm Abstand zu den Feldern, mindestens 1.20 mm")))
                .andExpect(content().string(containsString("CBTO höchstens 54.80 mm")));
        // 0.3 mm into them
        Load jammed = load(setup, "42.6", "56.3");
        mvc.perform(get("/loads/" + jammed.getId() + "/edit").with(user("jump-user")))
                .andExpect(content().string(containsString("Das Geschoss sitzt 0.30 mm in den Feldern")));
        // far enough
        Load fine = load(setup, "42.7", "54.5");
        mvc.perform(get("/loads/" + fine.getId() + "/edit").with(user("jump-user")))
                .andExpect(content().string(containsString("1.50 mm Abstand zu den Feldern")))
                .andExpect(content().string(not(containsString("Achtung: nur"))));
        // without CBTO by the overall length: 73 - 71.12
        Load overall = load(setup, "42.8", null);
        mvc.perform(get("/loads/" + overall.getId() + "/edit").with(user("jump-user")))
                .andExpect(content().string(containsString("1.88 mm Abstand zu den Feldern (Patronenlänge höchstens 71.80 mm)")))
                .andExpect(content().string(containsString("Über die Patronenlänge verglichen")));

        // saved all the same, with a warning
        mvc.perform(post("/loads").with(user("jump-user")).with(csrf())
                        .param("processedCase", setup.caseBatch().toString())
                        .param("bulletLot", setup.bulletLot().toString())
                        .param("powderLot", setup.powderLot().toString())
                        .param("primerLot", setup.primerLot().toString())
                        .param("rifle", setup.rifle().toString())
                        .param("powderCharge", "43.0")
                        .param("overallLength", "71.12")
                        .param("baseToOgive", "55.8"))
                .andExpect(redirectedUrl("/loads"))
                .andExpect(flash().attribute("warning", containsString("Achtung: nur 0.20 mm Abstand zu den Feldern")));
    }

    @Test
    void shouldTakeTheLatestMeasurementAndTellOtherCases() throws Exception {
        Bench.Setup setup = bench.setup("worn-user");
        mvc.perform(form("/lands-measurements", setup, "measuredOn", "2026-01-10", "baseToOgive", "55.6"))
                .andExpect(status().is3xxRedirection());
        // the throat wore: the lands moved forward
        UUID newCases = bench.casingLot(setup.owner(), bench.casing("Lapua"), "C2-worn-user");
        mvc.perform(form("/lands-measurements", setup, "measuredOn", "2026-11-10", "baseToOgive", "56.2",
                        "casingLot", newCases.toString(), "timesFired", "0"))
                .andExpect(status().is3xxRedirection());

        // both lots are of the same casing as the load: the latest measurement counts
        Load load = load(setup, "42.5", "54.7");
        mvc.perform(get("/loads/" + load.getId() + "/edit").with(user("worn-user")))
                .andExpect(content().string(containsString("1.50 mm Abstand zu den Feldern")))
                // the cases of the load are new, and so was the case of the dummy: no hint
                .andExpect(content().string(not(containsString("verschossenen Hülse"))));

        // free factory ammunition cases: another product
        UUID factory = bench.factoryLot(setup.owner(), "RWS", "6.5 Creedmoor", "Speed Tip Pro");
        UUID factoryCases = bench.caseBatch(setup.owner(), factory, true, null, setup.rifle());
        Load other = bench.loadOfLots(setup, "42.9");
        other.setProcessedCase(factoryCases);
        other.setRifle(setup.rifle());
        other.setBaseToOgive(new BigDecimal("0.0547"));
        loads.save(other);
        mvc.perform(get("/loads/" + other.getId() + "/edit").with(user("worn-user")))
                .andExpect(content().string(containsString("Gemessen mit anderen Hülsen")))
                .andExpect(content().string(containsString("Gemessen mit einer neuen Hülse, die Ladung hat schon verschossene")));
    }

    @Test
    void shouldGoToTheTrashWithItsRifle() throws Exception {
        Bench.Setup setup = bench.setup("lands-trash-user");
        UUID spare = bench.rifle(setup.owner(), "Spare lands");
        mvc.perform(form("/lands-measurements", setup, "rifle", spare.toString()))
                .andExpect(status().is3xxRedirection());
        LandsMeasurement measurement = only(setup.owner());

        mvc.perform(post("/rifles/" + spare + "/delete").with(user("lands-trash-user")).with(csrf()))
                .andExpect(flash().attribute("success", containsString("Papierkorb")));
        assertThat(repository.findByOwner(setup.owner())).isEmpty();
        // only the rifle shows in the trash; the measurement comes back with it
        assertThat(trash.list(setup.owner())).extracting(entry -> entry.ref().kind())
                .containsExactly(TrashService.Kind.RIFLE);
        trash.restore(new TrashService.Ref(TrashService.Kind.RIFLE, spare), setup.owner());
        assertThat(repository.findById(measurement.getId())).isPresent();

        mvc.perform(post("/lands-measurements/" + measurement.getId() + "/delete").with(user("lands-trash-user")).with(csrf()))
                .andExpect(redirectedUrl("/lands-measurements"));
        assertThat(repository.findById(measurement.getId())).isEmpty();
    }
}
