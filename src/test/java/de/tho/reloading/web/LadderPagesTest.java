package de.tho.reloading.web;

import de.tho.reloading.entity.CartridgeBatch;
import de.tho.reloading.entity.Ladder;
import de.tho.reloading.entity.Load;
import de.tho.reloading.repository.CartridgeBatchRepository;
import de.tho.reloading.repository.LadderRepository;
import de.tho.reloading.repository.LoadRepository;
import de.tho.reloading.utility.LadderVariable;
import de.tho.reloading.utility.WeightUnit;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static de.tho.reloading.Logins.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A ladder is a special cartridge batch: its steps are loads and cartridge batches of their own that differ in the
 * powder charge or the seating depth, and they stay out of the lists of loads and cartridge batches.
 * The tests share one database and are not rolled back, so every test uses its own users.
 */
@SpringBootTest
@Testcontainers
@Import(Bench.class)
class LadderPagesTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private Bench bench;

    @Autowired
    private LadderRepository repository;

    @Autowired
    private LoadRepository loadRepository;

    @Autowired
    private CartridgeBatchRepository batchRepository;

    @Autowired
    private de.tho.reloading.repository.VelocitySeriesRepository seriesRepository;

    @Autowired
    private de.tho.reloading.repository.BulletLotRepository bulletLots;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    private static MockHttpServletRequestBuilder send(String url, String subject, Map<String, String> defaults,
                                                      String... changes) {
        Map<String, String> params = new LinkedHashMap<>(defaults);
        for (int i = 0; i < changes.length; i += 2) {
            params.put(changes[i], changes[i + 1]);
        }
        MockHttpServletRequestBuilder request = post(url).with(user(subject)).with(csrf());
        params.forEach(request::param);
        return request;
    }

    /**
     * The recipe of the bench: N555, 140 gr ELD Match, Lapua, BR-4, 71.12 mm, made of the case batch and lots of
     * the setup, for its rifle.
     */
    private MockHttpServletRequestBuilder recipe(String url, Bench.Setup setup, String... changes) {
        Map<String, String> defaults = new LinkedHashMap<>();
        defaults.put("variable", "POWDER_CHARGE");
        defaults.put("processedCase", setup.caseBatch().toString());
        defaults.put("bulletLot", setup.bulletLot().toString());
        defaults.put("powderLot", setup.powderLot().toString());
        defaults.put("primerLot", setup.primerLot().toString());
        defaults.put("overallLength", "71.12");
        defaults.put("baseToOgive", "54.3");
        defaults.put("rifle", setup.rifle().toString());
        return send(url, setup.subject(), defaults, changes);
    }

    /** Steps loaded on 30.11.2026; they are made of the lots of the recipe. */
    private MockHttpServletRequestBuilder steps(UUID ladder, Bench.Setup setup, String values, String quantities) {
        Map<String, String> defaults = new LinkedHashMap<>();
        defaults.put("loadedOn", "2026-11-30");
        defaults.put("values", values);
        defaults.put("quantities", quantities);
        return send("/ladders/" + ladder + "/steps", setup.subject(), defaults);
    }

    private Ladder only(UUID owner) {
        assertThat(repository.findByOwner(owner)).hasSize(1);
        return repository.findByOwner(owner).getFirst();
    }

    @Test
    void shouldMakeStepsThatStayOutOfTheListsOfLoadsAndBatches() throws Exception {
        Bench.Setup setup = bench.setup("ladder-user");

        mvc.perform(recipe("/ladders", setup)).andExpect(status().is3xxRedirection());
        Ladder ladder = only(setup.owner());
        assertThat(ladder.getVariable()).isEqualTo(LadderVariable.POWDER_CHARGE);
        assertThat(ladder.getPowderCharge()).isNull();
        // made of the lots, the products come from them
        assertThat(ladder.getProcessedCase()).isEqualTo(setup.caseBatch());
        assertThat(ladder.getBulletLot()).isEqualTo(setup.bulletLot());
        assertThat(ladder.getBullet()).isEqualTo(bench.bullet());
        assertThat(ladder.getCasing()).isEqualTo(bench.casing());
        String page = "/ladders/" + ladder.getId() + "/edit";

        // typed in any order, one number of cartridges for all
        mvc.perform(steps(ladder.getId(), setup, "41.5\n41\n42,0", "3"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl(page));
        List<Load> loads = loadRepository.findByOwnerAndLadderOrderByLadderStep(setup.owner(), ladder.getId());
        assertThat(loads).extracting(Load::getLadderStep).containsExactly(1, 2, 3);
        assertThat(loads).extracting(load -> WeightUnit.GRAIN.fromSi(load.getPowderCharge()).doubleValue())
                .containsExactly(41.0, 41.5, 42.0);
        assertThat(loads).allSatisfy(load -> {
            assertThat(load.getOverallLength()).isEqualByComparingTo("0.07112");
            assertThat(load.getRifle()).isEqualTo(setup.rifle());
            assertThat(load.getPowderLot()).isEqualTo(setup.powderLot());
        });
        List<CartridgeBatch> batches = batchRepository.findByOwnerAndLadder(setup.owner(), ladder.getId());
        assertThat(batches).hasSize(3).allSatisfy(batch -> {
            assertThat(batch.getQuantity()).isEqualTo(3);
            assertThat(batch.getProcessedCase()).isEqualTo(setup.caseBatch());
            assertThat(batch.getBulletLot()).isEqualTo(setup.bulletLot());
            assertThat(batch.getPowderLot()).isEqualTo(setup.powderLot());
            assertThat(batch.getPrimerLot()).isEqualTo(setup.primerLot());
        });
        mvc.perform(get(page).with(user("ladder-user")))
                .andExpect(content().string(containsString("Geladen aus")))
                .andExpect(content().string(containsString("Pulver: Vihtavuori N555, Los P-ladder-user")))
                .andExpect(content().string(not(containsString("<select id=\"bulletLot\""))));

        // other lots in the recipe reach the cartridges of the steps
        UUID otherLot = bench.bulletLot(setup.owner(), bench.bullet(), "B2-ladder-user");
        mvc.perform(recipe("/ladders/" + ladder.getId() + "/recipe", setup, "bulletLot", otherLot.toString()))
                .andExpect(status().is3xxRedirection());
        assertThat(batchRepository.findByOwnerAndLadder(setup.owner(), ladder.getId()))
                .allSatisfy(batch -> assertThat(batch.getBulletLot()).isEqualTo(otherLot));
        assertThat(loadRepository.findByOwnerAndLadderOrderByLadderStep(setup.owner(), ladder.getId()))
                .allSatisfy(load -> assertThat(load.getBulletLot()).isEqualTo(otherLot));

        // not among the loads and batches, but with the ladder
        mvc.perform(get("/loads").with(user("ladder-user")))
                .andExpect(content().string(containsString("Du hast noch keine Ladung angelegt.")));
        mvc.perform(get("/cartridge-batches").with(user("ladder-user")))
                .andExpect(content().string(containsString("Du hast noch keine Patronencharge angelegt.")));
        mvc.perform(get("/ladders").with(user("ladder-user")))
                .andExpect(content().string(containsString("41 – 42 gr, 3 Stufen")));
        mvc.perform(get("/loads/" + loads.getFirst().getId() + "/edit").with(user("ladder-user")))
                .andExpect(redirectedUrl(page));
        mvc.perform(get("/cartridge-batches/" + batches.getFirst().getId() + "/edit").with(user("ladder-user")))
                .andExpect(redirectedUrl(page));
        mvc.perform(get("/code").param("q", batches.getFirst().getCode()).with(user("ladder-user")))
                .andExpect(redirectedUrl(page));
        mvc.perform(post("/loads/" + loads.getFirst().getId() + "/delete").with(user("ladder-user")).with(csrf()))
                .andExpect(status().isNotFound());

        // a step becomes a load of its own: the form starts from it
        mvc.perform(get("/loads/new").param("copy", loads.get(1).getId().toString()).with(user("ladder-user")))
                .andExpect(content().string(containsString("value=\"41.5\"")));

        // once there are steps, the form does not take others: they come and go one by one; it changes the date
        mvc.perform(get(page).with(user("ladder-user")))
                .andExpect(content().string(not(containsString("name=\"values\""))))
                .andExpect(content().string(containsString(">Speichern<")));
        List<String> codes = batchRepository.findByOwnerAndLadder(setup.owner(), ladder.getId()).stream()
                .map(CartridgeBatch::getCode).sorted().toList();
        mvc.perform(send("/ladders/" + ladder.getId() + "/steps", setup.subject(), Map.of(
                        "loadedOn", "2026-11-29", "values", "41.2 41.6", "quantities", "2 4")))
                .andExpect(status().is3xxRedirection());
        List<CartridgeBatch> same = batchRepository.findByOwnerAndLadder(setup.owner(), ladder.getId());
        assertThat(same).extracting(CartridgeBatch::getCode).containsExactlyInAnyOrderElementsOf(codes);
        assertThat(same).allSatisfy(batch -> assertThat(batch.getLoadedOn()).isEqualTo(java.time.LocalDate.of(2026, 11, 29)));
        assertThat(loadRepository.findByOwnerAndLadderOrderByLadderStep(setup.owner(), ladder.getId()))
                .extracting(load -> WeightUnit.GRAIN.fromSi(load.getPowderCharge()).doubleValue())
                .containsExactly(41.0, 41.5, 42.0);

        mvc.perform(post("/ladders/" + ladder.getId() + "/delete").with(user("ladder-user")).with(csrf()))
                .andExpect(redirectedUrl("/ladders"));
        assertThat(repository.findByOwner(setup.owner())).isEmpty();
        assertThat(loadRepository.findByOwner(setup.owner())).isEmpty();
    }

    @Test
    void shouldMoveTheOverallLengthWithTheSeatingDepth() throws Exception {
        Bench.Setup setup = bench.setup("depth-ladder-user");

        // the charge and the base to ogive of the overall length are needed
        mvc.perform(recipe("/ladders", setup, "variable", "BASE_TO_OGIVE", "baseToOgive", ""))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Bitte die Pulverladung angeben")))
                .andExpect(content().string(containsString("Bitte das Maß der Patronenlänge angeben")));
        mvc.perform(recipe("/ladders", setup, "variable", "BASE_TO_OGIVE", "powderCharge", "42.5"))
                .andExpect(status().is3xxRedirection());
        Ladder ladder = only(setup.owner());

        mvc.perform(steps(ladder.getId(), setup, "54.0 54.1 54.2", "3")).andExpect(status().is3xxRedirection());
        List<Load> loads = loadRepository.findByOwnerAndLadderOrderByLadderStep(setup.owner(), ladder.getId());
        assertThat(loads).extracting(Load::getBaseToOgive).usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("0.054"), new BigDecimal("0.0541"), new BigDecimal("0.0542"));
        // 0.3 mm deeper than the 71.12 mm at 54.3 mm
        assertThat(loads.getFirst().getOverallLength()).isEqualByComparingTo("0.07082");
        assertThat(loads).allSatisfy(load -> assertThat(load.getPowderCharge()).isEqualByComparingTo(ladder.getPowderCharge()));

        // a changed recipe reaches the steps
        mvc.perform(recipe("/ladders/" + ladder.getId() + "/recipe", setup, "variable", "BASE_TO_OGIVE",
                        "powderCharge", "42.5", "overallLength", "71.0"))
                .andExpect(status().is3xxRedirection());
        assertThat(loadRepository.findByOwnerAndLadderOrderByLadderStep(setup.owner(), ladder.getId()).getFirst()
                .getOverallLength()).isEqualByComparingTo("0.0707");

        // steps of something else mean nothing any more
        mvc.perform(recipe("/ladders/" + ladder.getId() + "/recipe", setup))
                .andExpect(status().is3xxRedirection());
        assertThat(loadRepository.findByOwnerAndLadderOrderByLadderStep(setup.owner(), ladder.getId())).isEmpty();
    }

    @Test
    void shouldRejectStepsThatMakeNoLadder() throws Exception {
        Bench.Setup setup = bench.setup("strict-ladder-user");
        mvc.perform(recipe("/ladders", setup)).andExpect(status().is3xxRedirection());
        UUID ladder = only(setup.owner()).getId();

        mvc.perform(steps(ladder, setup, "41", "3"))
                .andExpect(content().string(containsString("Eine Ladeleiter hat 2 bis 20 Stufen.")));
        mvc.perform(steps(ladder, setup, "41 41.0", "3"))
                .andExpect(content().string(containsString("Jede Stufe braucht einen anderen Wert.")));
        mvc.perform(steps(ladder, setup, "41 41.5 42", "3 3"))
                .andExpect(content().string(containsString("eine für alle")));
        mvc.perform(steps(ladder, setup, "41 abc", "3"))
                .andExpect(content().string(containsString("Keine Zahl: abc.")));
        mvc.perform(steps(ladder, setup, "41 41.5", "2.5"))
                .andExpect(content().string(containsString("ganze Zahl")));
        assertThat(loadRepository.findByOwner(setup.owner())).isEmpty();

        // a bullet that does not fit the cases
        UUID otherLot = bench.bulletLot(setup.owner(), bench.bullet("73"), "B73-strict-ladder-user");
        mvc.perform(recipe("/ladders/" + ladder + "/recipe", setup, "bulletLot", otherLot.toString()))
                .andExpect(content().string(containsString("Dieses Geschoss passt nicht zum Kaliber.")));
        // a lot used up since the recipe was saved makes no steps
        var lot = bulletLots.findById(setup.bulletLot()).orElseThrow();
        lot.setUsedUp(true);
        bulletLots.save(lot);
        mvc.perform(steps(ladder, setup, "41 41.5", "3"))
                .andExpect(content().string(containsString(RecipeChecks.USED_UP)));
        assertThat(loadRepository.findByOwner(setup.owner())).isEmpty();

        // somebody else's ladder is no business of a stranger
        bench.register("ladder-stranger");
        mvc.perform(get("/ladders/" + ladder + "/edit").with(user("ladder-stranger"))).andExpect(status().isOk())
                .andExpect(content().string(not(containsString("Stufen speichern"))));
        mvc.perform(send("/ladders/" + ladder + "/steps", "ladder-stranger", Map.of("values", "41 42", "quantities", "3")))
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldShowWhatTheStepsDidAndKeepAMeasuredLadder() throws Exception {
        Bench.Setup setup = bench.setup("measured-ladder-user");
        mvc.perform(recipe("/ladders", setup)).andExpect(status().is3xxRedirection());
        UUID ladder = only(setup.owner()).getId();
        mvc.perform(steps(ladder, setup, "41 41.5 42", "3")).andExpect(status().is3xxRedirection());
        List<Load> loads = loadRepository.findByOwnerAndLadderOrderByLadderStep(setup.owner(), ladder);
        Map<UUID, UUID> batches = new LinkedHashMap<>();
        batchRepository.findByOwnerAndLadder(setup.owner(), ladder).forEach(batch -> batches.put(batch.getLoad(), batch.getId()));

        String[] velocities = {"835 837 836", "848 851 849"};
        for (int i = 0; i < velocities.length; i++) {
            mvc.perform(multipart("/velocity-series").with(user("measured-ladder-user")).with(csrf())
                            .param("cartridgeBatch", batches.get(loads.get(i).getId()).toString())
                            .param("rifle", setup.rifle().toString())
                            .param("measuredOn", "2026-11-30")
                            .param("velocities", velocities[i]))
                    // the steps are measured one after the other: back to the ladder
                    .andExpect(redirectedUrl("/ladders/" + ladder + "/edit"));
        }

        mvc.perform(get("/ladders/" + ladder + "/edit").with(user("measured-ladder-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("836.00 m/s")))
                .andExpect(content().string(containsString("849.33 m/s")))
                .andExpect(content().string(containsString("+13.3")))
                .andExpect(content().string(containsString("noch nicht gemessen")))
                // the series of a step can be opened from it
                .andExpect(content().string(containsString("title=\"Messreihe vom 30.11.2026 bearbeiten\"")))
                .andExpect(content().string(containsString("<polyline")))
                .andExpect(content().string(not(containsString("Endgültig löschen"))));
        UUID series = seriesRepository.findByOwnerAndCartridgeBatchOrderByMeasuredOnAscIdAsc(setup.owner(),
                batches.get(loads.getFirst().getId())).getFirst().getId();
        mvc.perform(get("/ladders/" + ladder + "/edit").with(user("measured-ladder-user")))
                .andExpect(content().string(containsString("href=\"/velocity-series/" + series + "/edit\"")));
        // changed there, it leads back to the ladder
        mvc.perform(get("/velocity-series/" + series + "/edit").with(user("measured-ladder-user")))
                .andExpect(content().string(containsString("href=\"/ladders/" + ladder + "/edit\">Abbrechen<")));
        mvc.perform(multipart("/velocity-series/" + series).with(user("measured-ladder-user")).with(csrf())
                        .param("cartridgeBatch", batches.get(loads.getFirst().getId()).toString())
                        .param("rifle", setup.rifle().toString())
                        .param("measuredOn", "2026-11-30")
                        .param("velocities", "835 837 836 838"))
                .andExpect(redirectedUrl("/ladders/" + ladder + "/edit"));
        mvc.perform(get("/velocity-series").with(user("measured-ladder-user")))
                .andExpect(content().string(containsString("Ladeleiter, Stufe 2: 41.5 gr")));
        mvc.perform(get("/ladders").with(user("measured-ladder-user")))
                .andExpect(content().string(containsString("41 – 42 gr, 3 Stufen")))
                .andExpect(content().string(containsString("action=\"/ladders/" + ladder + "/continue\"")));

        // measured: the ladder stays as it is
        mvc.perform(steps(ladder, setup, "40 41", "3"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(LadderController.LOCKED)));
        mvc.perform(post("/ladders/" + ladder + "/delete").with(user("measured-ladder-user")).with(csrf()))
                .andExpect(redirectedUrl("/ladders/" + ladder + "/edit"));

        // the day of loading can still be corrected, for all steps; not by somebody else
        mvc.perform(get("/ladders/" + ladder + "/edit").with(user("measured-ladder-user")))
                .andExpect(content().string(containsString("action=\"/ladders/" + ladder + "/loaded-on\"")))
                .andExpect(content().string(containsString("value=\"2026-11-30\"")));
        mvc.perform(post("/ladders/" + ladder + "/loaded-on").with(user("measured-ladder-user")).with(csrf())
                        .param("loadedOn", "2026-11-28"))
                .andExpect(redirectedUrl("/ladders/" + ladder + "/edit"))
                .andExpect(flash().attribute("success", "Das Ladedatum wurde geändert."));
        assertThat(batchRepository.findByOwnerAndLadder(setup.owner(), ladder))
                .allSatisfy(batch -> assertThat(batch.getLoadedOn()).isEqualTo(java.time.LocalDate.of(2026, 11, 28)));
        mvc.perform(post("/ladders/" + ladder + "/loaded-on").with(user("measured-ladder-user")).with(csrf()))
                .andExpect(flash().attribute("error", containsString("Bitte das Datum angeben")));
        bench.register("loaded-on-stranger");
        mvc.perform(post("/ladders/" + ladder + "/loaded-on").with(user("loaded-on-stranger")).with(csrf())
                        .param("loadedOn", "2026-01-01"))
                .andExpect(status().isForbidden());
        assertThat(loadRepository.findByOwnerAndLadderOrderByLadderStep(setup.owner(), ladder)).hasSize(3);

        // comments on the ladder
        mvc.perform(post("/ladders/" + ladder + "/comments").with(user("measured-ladder-user")).with(csrf())
                        .param("text", "Stufe 3: Druckzeichen am Zündhütchen"))
                .andExpect(redirectedUrl("/ladders/" + ladder + "/edit#comments"));
        mvc.perform(get("/ladders/" + ladder + "/edit").with(user("measured-ladder-user")))
                .andExpect(content().string(containsString("Druckzeichen am Zündhütchen")));
    }

    @Test
    void shouldContinueALadderWhereItEnds() throws Exception {
        Bench.Setup setup = bench.setup("continue-ladder-user");
        mvc.perform(recipe("/ladders", setup)).andExpect(status().is3xxRedirection());
        Ladder ladder = only(setup.owner());
        mvc.perform(steps(ladder.getId(), setup, "41 41.5 42", "3 4 5")).andExpect(status().is3xxRedirection());

        // as many steps with as many cartridges, the same distance, one step above the highest
        mvc.perform(post("/ladders/" + ladder.getId() + "/continue").with(user("continue-ladder-user")).with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("success", containsString("von 42.5 bis 43.5 gr")));
        Ladder next = repository.findByOwner(setup.owner()).stream()
                .filter(found -> !found.getId().equals(ladder.getId())).findFirst().orElseThrow();
        assertThat(next.getBulletLot()).isEqualTo(setup.bulletLot());
        assertThat(next.getRifle()).isEqualTo(setup.rifle());
        List<Load> loads = loadRepository.findByOwnerAndLadderOrderByLadderStep(setup.owner(), next.getId());
        assertThat(loads).extracting(load -> WeightUnit.GRAIN.fromSi(load.getPowderCharge()).doubleValue())
                .containsExactly(42.5, 43.0, 43.5);
        List<CartridgeBatch> batches = batchRepository.findByOwnerAndLadder(setup.owner(), next.getId());
        assertThat(batches).extracting(CartridgeBatch::getQuantity).containsExactlyInAnyOrder(3, 4, 5);
        assertThat(batches).allSatisfy(batch -> {
            assertThat(batch.getLoadedOn()).isEqualTo(java.time.LocalDate.now());
            assertThat(batch.getPrimerLot()).isEqualTo(setup.primerLot());
        });

        // not with lots that are used up by now, and not a ladder of somebody else
        var lot = bulletLots.findById(setup.bulletLot()).orElseThrow();
        lot.setUsedUp(true);
        bulletLots.save(lot);
        mvc.perform(post("/ladders/" + ladder.getId() + "/continue").with(user("continue-ladder-user")).with(csrf()))
                .andExpect(redirectedUrl("/ladders"))
                .andExpect(flash().attribute("error", containsString(RecipeChecks.USED_UP)));
        bench.register("continue-ladder-stranger");
        mvc.perform(post("/ladders/" + ladder.getId() + "/continue").with(user("continue-ladder-stranger")).with(csrf()))
                .andExpect(status().isNotFound());
        assertThat(repository.findByOwner(setup.owner())).hasSize(2);
    }

    @Test
    void shouldAddAndRemoveSingleStepsAlsoOnceTheLadderWasMeasured() throws Exception {
        Bench.Setup setup = bench.setup("single-step-user");
        mvc.perform(recipe("/ladders", setup)).andExpect(status().is3xxRedirection());
        UUID ladder = only(setup.owner()).getId();
        mvc.perform(steps(ladder, setup, "41 41.5 42", "3 3 4")).andExpect(status().is3xxRedirection());
        String page = "/ladders/" + ladder + "/edit";
        // the first step was measured: the ladder stays as it is, single steps still come and go
        UUID first = batchRepository.findByOwnerAndLadder(setup.owner(), ladder).stream()
                .filter(batch -> loadRepository.findById(batch.getLoad()).orElseThrow().getLadderStep() == 1)
                .findFirst().orElseThrow().getId();
        mvc.perform(multipart("/velocity-series").with(user("single-step-user")).with(csrf())
                        .param("cartridgeBatch", first.toString()).param("rifle", setup.rifle().toString())
                        .param("measuredOn", "2026-11-30").param("velocities", "835 837"))
                .andExpect(redirectedUrl(page));

        mvc.perform(get(page).with(user("single-step-user")))
                .andExpect(content().string(containsString("style=\"width: 8rem\" value=\"42.5\"")))
                .andExpect(content().string(containsString("action=\"/ladders/" + ladder + "/steps/2/delete\"")))
                .andExpect(content().string(not(containsString("action=\"/ladders/" + ladder + "/steps/1/delete\""))));

        // on top: the distance of the two highest steps, as many cartridges as the highest
        mvc.perform(post("/ladders/" + ladder + "/steps/add").with(user("single-step-user")).with(csrf()))
                .andExpect(redirectedUrl(page))
                .andExpect(flash().attribute("success", "Stufe 4 mit 42.5 gr wurde hinzugefügt."));
        List<Load> loads = loadRepository.findByOwnerAndLadderOrderByLadderStep(setup.owner(), ladder);
        assertThat(loads).extracting(load -> WeightUnit.GRAIN.fromSi(load.getPowderCharge()).doubleValue())
                .containsExactly(41.0, 41.5, 42.0, 42.5);
        CartridgeBatch added = batchRepository.findByOwnerAndLadder(setup.owner(), ladder).stream()
                .filter(batch -> batch.getLoad().equals(loads.getLast().getId())).findFirst().orElseThrow();
        assertThat(added.getQuantity()).isEqualTo(4);
        assertThat(added.getBulletLot()).isEqualTo(setup.bulletLot());
        assertThat(added.getLoadedOn()).isEqualTo(java.time.LocalDate.of(2026, 11, 30));

        // a step in between goes, the ones above move down; a measured one stays
        mvc.perform(post("/ladders/" + ladder + "/steps/2/delete").with(user("single-step-user")).with(csrf()))
                .andExpect(redirectedUrl(page))
                .andExpect(flash().attribute("success", "Stufe 2 wurde entfernt."));
        assertThat(loadRepository.findByOwnerAndLadderOrderByLadderStep(setup.owner(), ladder))
                .extracting(Load::getLadderStep).containsExactly(1, 2, 3);
        assertThat(loadRepository.findByOwnerAndLadderOrderByLadderStep(setup.owner(), ladder))
                .extracting(load -> WeightUnit.GRAIN.fromSi(load.getPowderCharge()).doubleValue())
                .containsExactly(41.0, 42.0, 42.5);
        mvc.perform(post("/ladders/" + ladder + "/steps/1/delete").with(user("single-step-user")).with(csrf()))
                .andExpect(flash().attribute("error", containsString("schon gemessen")));
        // no fewer than two
        mvc.perform(post("/ladders/" + ladder + "/steps/3/delete").with(user("single-step-user")).with(csrf()))
                .andExpect(status().is3xxRedirection());
        mvc.perform(post("/ladders/" + ladder + "/steps/2/delete").with(user("single-step-user")).with(csrf()))
                .andExpect(flash().attribute("error", containsString("mindestens 2 Stufen")));
        mvc.perform(post("/ladders/" + ladder + "/steps/9/delete").with(user("single-step-user")).with(csrf()))
                .andExpect(status().isNotFound());

        bench.register("single-step-stranger");
        mvc.perform(post("/ladders/" + ladder + "/steps/add").with(user("single-step-stranger")).with(csrf()))
                .andExpect(status().isForbidden());
        assertThat(loadRepository.findByOwnerAndLadderOrderByLadderStep(setup.owner(), ladder)).hasSize(2);
    }

    @Test
    void shouldAddAStepBelowTheLowestOneInItsPlace() throws Exception {
        Bench.Setup setup = bench.setup("lower-step-user");
        mvc.perform(recipe("/ladders", setup)).andExpect(status().is3xxRedirection());
        UUID ladder = only(setup.owner()).getId();
        mvc.perform(steps(ladder, setup, "41 41.5 42", "3")).andExpect(status().is3xxRedirection());
        String page = "/ladders/" + ladder + "/edit";
        UUID lowest = loadRepository.findByOwnerAndLadderOrderByLadderStep(setup.owner(), ladder).getFirst().getId();

        // a typed value goes where it belongs: below the lowest, the others move up
        mvc.perform(post("/ladders/" + ladder + "/steps/add").with(user("lower-step-user")).with(csrf())
                        .param("value", "40.5").param("quantity", "2"))
                .andExpect(redirectedUrl(page))
                .andExpect(flash().attribute("success", "Stufe 1 mit 40.5 gr wurde hinzugefügt."));
        List<Load> loads = loadRepository.findByOwnerAndLadderOrderByLadderStep(setup.owner(), ladder);
        assertThat(loads).extracting(Load::getLadderStep).containsExactly(1, 2, 3, 4);
        assertThat(loads).extracting(load -> WeightUnit.GRAIN.fromSi(load.getPowderCharge()).doubleValue())
                .containsExactly(40.5, 41.0, 41.5, 42.0);
        assertThat(loads.get(1).getId()).isEqualTo(lowest);
        assertThat(batchRepository.findByOwnerAndLadder(setup.owner(), ladder).stream()
                .filter(batch -> batch.getLoad().equals(loads.getFirst().getId())).findFirst().orElseThrow()
                .getQuantity()).isEqualTo(2);
        // and in between
        mvc.perform(post("/ladders/" + ladder + "/steps/add").with(user("lower-step-user")).with(csrf())
                        .param("value", "41.2").param("quantity", "3"))
                .andExpect(flash().attribute("success", "Stufe 3 mit 41.2 gr wurde hinzugefügt."));

        // not twice the same, not nothing
        mvc.perform(post("/ladders/" + ladder + "/steps/add").with(user("lower-step-user")).with(csrf())
                        .param("value", "41.0").param("quantity", "3"))
                .andExpect(flash().attribute("error", "Eine Stufe mit 41 gr gibt es schon."));
        mvc.perform(post("/ladders/" + ladder + "/steps/add").with(user("lower-step-user")).with(csrf())
                        .param("value", "0").param("quantity", "3"))
                .andExpect(flash().attribute("error", containsString("größer als 0")));
        mvc.perform(post("/ladders/" + ladder + "/steps/add").with(user("lower-step-user")).with(csrf())
                        .param("value", "39").param("quantity", "0"))
                .andExpect(flash().attribute("error", containsString("ganze Zahl von 1 bis")));
        assertThat(loadRepository.findByOwnerAndLadderOrderByLadderStep(setup.owner(), ladder)).hasSize(5);
    }
}
