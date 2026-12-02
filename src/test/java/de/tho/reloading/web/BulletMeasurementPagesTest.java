package de.tho.reloading.web;

import de.tho.reloading.entity.Load;
import de.tho.reloading.repository.StatisticsRepository;
import de.tho.reloading.service.BulletMeasurementService;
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
import java.util.UUID;

import static de.tho.reloading.Logins.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Bullets of a bullet lot are weighed and measured; the medians are calculated from the series and feed the
 * gyroscopic stability of the loads made from the lot.
 * The tests share one database and are not rolled back, so every test uses its own users.
 */
@SpringBootTest
@Testcontainers
@Import(Bench.class)
class BulletMeasurementPagesTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private Bench bench;

    @Autowired
    private BulletMeasurementService service;

    @Autowired
    private StatisticsRepository statistics;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void shouldStoreBothSeriesInSiUnitsAndShowTheirMedians() throws Exception {
        Bench.Setup setup = bench.setup("measure-user");
        String url = "/bullet-lots/" + setup.bulletLot();

        // grains and millimeters, the units of a new user
        mvc.perform(post(url + "/measurements").with(user("measure-user")).with(csrf())
                        .param("weights", "140.1 140.3\n139.9")
                        .param("lengths", "35,02; 35.06"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl(url + "/edit#measurements"));

        StatisticsRepository.BulletFigures figures = statistics.ofBulletLot(setup.owner(), setup.bulletLot());
        assertThat(figures.weights()).isEqualTo(3);
        assertThat(figures.weight().doubleValue()).isCloseTo(140.1 * 0.00006479891, within(1e-9));
        assertThat(figures.lengths()).isEqualTo(2);
        assertThat(figures.length().doubleValue()).isCloseTo(0.03504, within(1e-9));
        assertThat(service.weights(setup.owner(), setup.bulletLot())).hasSize(3);
        assertThat(service.lengths(setup.owner(), setup.bulletLot())).hasSize(2);

        // a second series, of today; the medians are over both
        mvc.perform(post(url + "/measurements").with(user("measure-user")).with(csrf())
                        .param("weights", "140.5 140.7"))
                .andExpect(status().is3xxRedirection());
        List<BulletMeasurementService.Series> series = service.series(setup.owner(), setup.bulletLot());
        assertThat(series).hasSize(2);
        assertThat(series.get(1).createdOn()).isEqualTo(LocalDate.now());
        assertThat(series.get(1).lengths()).isEmpty();
        assertThat(statistics.ofBulletLot(setup.owner(), setup.bulletLot()).weights()).isEqualTo(5);

        mvc.perform(get(url + "/edit").with(user("measure-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("2 Messreihen · 5 Messpunkte · Median 140.30 gr, 35.04 mm")))
                .andExpect(content().string(containsString("3 Messpunkte")))
                .andExpect(content().string(containsString(">140.1\n140.3\n139.9</textarea>")));
        mvc.perform(get(url + "/measurements").with(user("measure-user")))
                .andExpect(redirectedUrl(url + "/edit#measurements"));

        // changed, emptied and deleted
        String first = url + "/measurements/" + series.getFirst().id();
        mvc.perform(post(first).with(user("measure-user")).with(csrf()).param("weights", "140").param("lengths", ""))
                .andExpect(status().is3xxRedirection());
        assertThat(service.series(setup.owner(), setup.bulletLot()).getFirst().weights()).hasSize(1);
        assertThat(service.lengths(setup.owner(), setup.bulletLot())).isEmpty();
        mvc.perform(post(first).with(user("measure-user")).with(csrf()).param("weights", "").param("lengths", ""))
                .andExpect(status().is3xxRedirection());
        assertThat(service.series(setup.owner(), setup.bulletLot())).hasSize(1);
        mvc.perform(post(url + "/measurements/" + series.get(1).id() + "/delete").with(user("measure-user")).with(csrf()))
                .andExpect(status().is3xxRedirection());
        assertThat(service.series(setup.owner(), setup.bulletLot())).isEmpty();
        mvc.perform(get(url + "/edit").with(user("measure-user")))
                .andExpect(content().string(containsString("Noch keine Messreihe")));
    }

    @Test
    void shouldRejectWhatIsNoMeasurementAndLeaveForeignLotsAlone() throws Exception {
        Bench.Setup setup = bench.setup("strict-measure-user");
        bench.register("measure-stranger");
        String url = "/bullet-lots/" + setup.bulletLot() + "/measurements";

        mvc.perform(post(url).with(user("strict-measure-user")).with(csrf()).param("weights", "140.1 abc"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("seriesError", containsString("Kein Messwert: abc")))
                .andExpect(flash().attribute("seriesOpen", "new"))
                .andExpect(flash().attribute("seriesValues", List.of("140.1 abc", "")));
        mvc.perform(post(url).with(user("strict-measure-user")).with(csrf()).param("lengths", "0"))
                .andExpect(flash().attribute("seriesError", containsString("Jede Länge muss")));
        mvc.perform(post(url).with(user("strict-measure-user")).with(csrf()))
                .andExpect(flash().attribute("seriesError", containsString("mindestens einen Messwert")));
        mvc.perform(post(url).with(user("measure-stranger")).with(csrf()).param("weights", "140.1"))
                .andExpect(status().isForbidden());

        // a series of another lot is not found under this one
        UUID otherLot = bench.bulletLot(setup.owner(), bench.bullet(), "B2-strict-measure-user");
        UUID foreign = service.add(setup.owner(), otherLot, LocalDate.now(),
                List.of(new BigDecimal("0.009")), List.of()).getId();
        mvc.perform(post(url + "/" + foreign + "/delete").with(user("strict-measure-user")).with(csrf()))
                .andExpect(status().isNotFound());

        assertThat(statistics.ofBulletLot(setup.owner(), setup.bulletLot()).weights()).isZero();
    }

    @Test
    void shouldTakeTheBulletsOfTheLotsALoadWasLoadedFrom() throws Exception {
        Bench.Setup setup = bench.setup("stability-user");
        UUID otherLot = bench.bulletLot(setup.owner(), bench.bullet(), "B2-stability-user");
        service.add(setup.owner(), setup.bulletLot(), LocalDate.now(), List.of(), List.of(new BigDecimal("0.035")));
        service.add(setup.owner(), otherLot, LocalDate.now(), List.of(), List.of(new BigDecimal("0.036")));
        Load load = bench.load(setup, "42.5");

        // not loaded yet: all lots of the bullet
        StatisticsRepository.BulletFigures all = statistics.bulletsOfLoad(setup.owner(), load.getId(), load.getBullet());
        assertThat(all.lots()).isEqualTo(2);
        assertThat(all.length().doubleValue()).isCloseTo(0.0355, within(1e-9));
        assertThat(all.weight()).isNull();

        // loaded from one of them: only that lot counts
        bench.batch(setup, load, LocalDate.of(2026, 11, 1));
        StatisticsRepository.BulletFigures used = statistics.bulletsOfLoad(setup.owner(), load.getId(), load.getBullet());
        assertThat(used.lots()).isEqualTo(1);
        assertThat(used.length().doubleValue()).isCloseTo(0.035, within(1e-9));

        // the load of the bench has no rifle, so there is no factor yet
        mvc.perform(get("/loads/" + load.getId() + "/edit").with(user("stability-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Drallstabilität")))
                .andExpect(content().string(containsString("Median aus 1")))
                .andExpect(content().string(containsString("eine Waffe an dieser Ladung")));
    }
}
