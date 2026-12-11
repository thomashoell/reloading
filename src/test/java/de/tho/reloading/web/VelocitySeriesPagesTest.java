package de.tho.reloading.web;

import de.tho.reloading.entity.CartridgeBatch;
import de.tho.reloading.entity.Load;
import de.tho.reloading.entity.VelocitySeries;
import de.tho.reloading.repository.CartridgeBatchRepository;
import de.tho.reloading.repository.StatisticsRepository;
import de.tho.reloading.repository.VelocitySeriesRepository;
import de.tho.reloading.service.VelocitySeriesService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static de.tho.reloading.Logins.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Velocity series are user data: every user only sees and changes their own. A series belongs to a load and a
 * rifle; its velocities are typed in or read from the file of a Garmin Xero, and its figures are calculated
 * from them. The list is paged in the database.
 * The tests share one database and are not rolled back, so every test uses its own users.
 */
@SpringBootTest
@Testcontainers
@Import(Bench.class)
class VelocitySeriesPagesTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private Bench bench;

    @Autowired
    private VelocitySeriesRepository repository;

    @Autowired
    private VelocitySeriesService service;

    @Autowired
    private StatisticsRepository statistics;

    @Autowired
    private CartridgeBatchRepository batchRepository;


    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    /** @param changes pairs of parameter name and value that replace or extend the defaults */
    private static MockHttpServletRequestBuilder send(MockHttpServletRequestBuilder request, String subject,
                                                      Map<String, String> defaults, String... changes) {
        Map<String, String> params = new LinkedHashMap<>(defaults);
        for (int i = 0; i < changes.length; i += 2) {
            params.put(changes[i], changes[i + 1]);
        }
        request.with(user(subject)).with(csrf());
        params.forEach(request::param);
        return request;
    }

    /** The export of the German ShotView app, as it comes from the device: with the values Garmin derived. */
    private static final String GARMIN_CSV = """
            Gewehrkugel 165,0 gr
            ﻿#,Tempo (MPS),Δ Durchschnitt (MPS),KE (J),Leistungsfaktor (N⋅s),Zeit,Ölschuss,Erstschuss,Schussnotizen
            1,"864,8","1,3","3.998,4","9,2",16:45:08,,,
            2,"863,6","0,1","3.986,9","9,2",16:45:43,,,
            3,"862,7","-0,8","3.978,8","9,2",16:47:18,,,
            4,"867,9","4,4","4.027,1","9,3",16:47:58,,,
            -,,,,,,
            Ø GESCHWINDIG​KEIT,"999,9",,,,,
            STANDARDABWEICHUNG,"99,9",,,,,
            STREUUNG,"99,9",,,,,
            Gewicht des Projektils (GRAN),"165,0",,,,,
            Datum,"OKTOBER 23, 2026 16:42",,,,,
            """;

    private static MockMultipartFile csv(String content) {
        return new MockMultipartFile("file", "Gewehrkugel.csv", "text/csv", content.getBytes(StandardCharsets.UTF_8));
    }

    /** The cartridge batch of the load that the tests shoot; made the first time it is asked for. */
    private CartridgeBatch batchOf(Bench.Setup setup, Load load) {
        return batchRepository.findByOwnerAndLoad(setup.owner(), load.getId()).stream().findFirst()
                .orElseGet(() -> bench.batch(setup, load, LocalDate.of(2026, 11, 1)));
    }

    private Map<String, String> defaults(Bench.Setup setup, Load load) {
        Map<String, String> defaults = new LinkedHashMap<>();
        defaults.put("cartridgeBatch", batchOf(setup, load).getId().toString());
        defaults.put("rifle", setup.rifle().toString());
        defaults.put("measuredOn", "2026-11-20");
        defaults.put("velocities", "850 852 848");
        return defaults;
    }

    /** A valid form: three shots of a cartridge batch of the load from the rifle of the setup. */
    private MockHttpServletRequestBuilder form(String url, Bench.Setup setup, Load load, String... changes) {
        return send(post(url), setup.subject(), defaults(setup, load), changes);
    }

    /** The same form with a file. */
    private RequestBuilder upload(String url, Bench.Setup setup, Load load, String content, String... changes) {
        Map<String, String> params = defaults(setup, load);
        for (int i = 0; i < changes.length; i += 2) {
            params.put(changes[i], changes[i + 1]);
        }
        MockMultipartHttpServletRequestBuilder request = multipart(url).file(csv(content));
        request.with(user(setup.subject())).with(csrf());
        params.forEach(request::param);
        return request;
    }

    private String code(Bench.Setup setup, Load load) {
        return batchRepository.findByIdAndOwner(batchOf(setup, load).getId(), setup.owner()).orElseThrow().getCode();
    }

    /** Calculated from the shots when asked for; nothing of it is stored. */
    private StatisticsRepository.VelocityFigures figures(UUID owner, VelocitySeries series) {
        return statistics.ofSeries(owner, series.getId());
    }

    private VelocitySeries only(UUID owner) {
        assertThat(repository.findByOwner(owner)).hasSize(1);
        return repository.findByOwner(owner).getFirst();
    }

    private List<String> velocities(UUID owner, UUID series) {
        return service.velocities(owner, series).stream()
                .map(velocity -> velocity.stripTrailingZeros().toPlainString())
                .toList();
    }

    @Test
    void shouldShowEmptyListAndPointToWhatIsMissing() throws Exception {
        bench.register("empty-series-user");

        mvc.perform(get("/velocity-series").with(user("empty-series-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Noch keine Messreihe.")))
                .andExpect(content().string(containsString("href=\"/velocity-series/new?from=/velocity-series\"")))
                .andExpect(content().string(containsString("aria-current=\"page\">V0-Messreihen<")));
        mvc.perform(get("/velocity-series/new").with(user("empty-series-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Messreihe anlegen")))
                .andExpect(content().string(containsString("Eine Messreihe braucht eine Patronencharge und eine Waffe.")))
                .andExpect(content().string(containsString("href=\"/cartridge-batches/new\"")))
                .andExpect(content().string(containsString("href=\"/rifles/new\"")))
                .andExpect(content().string(containsString("enctype=\"multipart/form-data\"")))
                .andExpect(content().string(containsString(">SD</abbr>")))
                .andExpect(content().string(not(containsString("In den Papierkorb"))));
    }

    @Test
    void shouldCalculateTheFiguresOfATypedSeries() throws Exception {
        Bench.Setup setup = bench.setup("series-user");
        Load load = bench.load(setup, "42.5");

        // decimal comma and point, blanks and line breaks; the owner in the request is ignored
        mvc.perform(form("/velocity-series", setup, load, "owner", UUID.randomUUID().toString(),
                        "velocities", " 864,8 863.6\r\n862,7\n867.9 ", "temperature", "-3.5"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/velocity-series"))
                .andExpect(flash().attribute("success", "Die Messreihe wurde gespeichert. "
                        + "4 Schüsse, Mittelwert 864.75 m/s, SD 1.97 m/s, ES 5.2 m/s."));

        VelocitySeries series = only(setup.owner());
        UUID id = series.getId();
        assertThat(series.getOwner()).isEqualTo(setup.owner());
        assertThat(series.getLoad()).isEqualTo(load.getId());
        assertThat(series.getRifle()).isEqualTo(setup.rifle());
        // the series belongs to the batch; its load is the one of the batch
        assertThat(series.getCartridgeBatch()).isEqualTo(batchOf(setup, load).getId());
        assertThat(series.getMeasuredOn()).isEqualTo(LocalDate.of(2026, 11, 20));
        assertThat(figures(setup.owner(), series).count()).isEqualTo(4);
        assertThat(figures(setup.owner(), series).mean()).isEqualByComparingTo("864.75");
        assertThat(figures(setup.owner(), series).standardDeviation()).isEqualByComparingTo("1.97");
        assertThat(figures(setup.owner(), series).extremeSpread()).isEqualByComparingTo("5.2");
        // -3.5 °C in kelvin
        assertThat(series.getTemperature()).isEqualByComparingTo("269.65");
        assertThat(velocities(setup.owner(), id)).containsExactly("864.8", "863.6", "862.7", "867.9");

        mvc.perform(get("/velocity-series").with(user("series-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("20.11.2026")))
                .andExpect(content().string(containsString("href=\"/cartridge-batches/" + batchOf(setup, load).getId()
                        + "/edit\"><code class=\"lb-code\">P-" + code(setup, load) + "</code></a>")))
                .andExpect(content().string(containsString(">42.5 gr Vihtavuori N555, Hornady ELD Match 140 gr (9.1 g), Lapua Match 6.5 Creedmoor</div>")))
                .andExpect(content().string(containsString(">TRG series-user (6.5 Creedmoor)</div>")))
                .andExpect(content().string(containsString(">4 Schüsse · -3.5 °C</div>")))
                .andExpect(content().string(containsString(">864.75 m/s</span>")))
                .andExpect(content().string(containsString(">1.97</td>")))
                .andExpect(content().string(containsString(">5.2</td>")))
                .andExpect(content().string(containsString("Einträge 1–1 von 1")));

        mvc.perform(get("/velocity-series/" + id + "/edit").with(user("series-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Messreihe bearbeiten")))
                .andExpect(content().string(containsString(">864.8\n863.6\n862.7\n867.9</textarea>")))
                .andExpect(content().string(containsString("4 Schüsse, Mittelwert 864.75 m/s, SD 1.97 m/s, ES 5.2 m/s")))
                .andExpect(content().string(containsString("value=\"2026-11-20\"")))
                .andExpect(content().string(containsString("value=\"-3.5\"")))
                // remarks are comments now, below the form
                .andExpect(content().string(containsString("action=\"/velocity-series/" + id + "/comments\"")))
                .andExpect(content().string(containsString("In den Papierkorb")));

        // one shot less, no temperature, no comment
        mvc.perform(form("/velocity-series/" + id, setup, load, "velocities", "864.8\n863.6\n862.7", "measuredOn", "2026-11-21"))
                .andExpect(status().is3xxRedirection());
        series = only(setup.owner());
        assertThat(series.getId()).isEqualTo(id);
        assertThat(figures(setup.owner(), series).count()).isEqualTo(3);
        assertThat(figures(setup.owner(), series).mean()).isEqualByComparingTo("863.7");
        assertThat(series.getTemperature()).isNull();
        assertThat(velocities(setup.owner(), id)).containsExactly("864.8", "863.6", "862.7");

        // a series always has shots
        mvc.perform(form("/velocity-series/" + id, setup, load, "velocities", ""))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Bitte mindestens eine Geschwindigkeit eintragen")));
        assertThat(velocities(setup.owner(), id)).hasSize(3);

        mvc.perform(post("/velocity-series/" + id + "/delete").with(user("series-user")).with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/velocity-series"));
        assertThat(repository.findByOwner(setup.owner())).isEmpty();
        // in the trash the shots stay with the series; deleted for good they go with it
        assertThat(velocities(setup.owner(), id)).hasSize(3);
        mvc.perform(post("/trash/purge").param("ref", "VELOCITY_SERIES:" + id).with(user("series-user")).with(csrf()))
                .andExpect(redirectedUrl("/trash"));
        assertThat(velocities(setup.owner(), id)).isEmpty();
    }

    @Test
    void shouldReadOnlyTheVelocitiesFromAGarminFile() throws Exception {
        Bench.Setup setup = bench.setup("garmin-user");
        Load load = bench.load(setup, "42.5");

        // the file wins over the text field
        mvc.perform(upload("/velocity-series", setup, load, GARMIN_CSV, "measuredOn", "2026-10-25", "temperature", "12"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("success", containsString("4 Schüsse, Mittelwert 864.75 m/s")));

        VelocitySeries series = only(setup.owner());
        UUID id = series.getId();
        assertThat(velocities(setup.owner(), id)).containsExactly("864.8", "863.6", "862.7", "867.9");
        // calculated here, not taken from the file
        assertThat(figures(setup.owner(), series).count()).isEqualTo(4);
        assertThat(figures(setup.owner(), series).mean()).isEqualByComparingTo("864.75");
        assertThat(figures(setup.owner(), series).standardDeviation()).isEqualByComparingTo("1.97");
        assertThat(figures(setup.owner(), series).extremeSpread()).isEqualByComparingTo("5.2");
        // nothing else of the file is used: not its date, not its bullet weight
        assertThat(series.getMeasuredOn()).isEqualTo(LocalDate.of(2026, 10, 25));
        assertThat(series.getTemperature()).isEqualByComparingTo("285.15");

        // a new file replaces the shots; feet per second are converted
        mvc.perform(upload("/velocity-series/" + id, setup, load, "Rifle\n#,Speed (FPS)\n1,\"2,800.0\"\n2,2810.0\n-,,\n"))
                .andExpect(status().is3xxRedirection());
        assertThat(velocities(setup.owner(), id)).containsExactly("853.44", "856.488");
        assertThat(figures(setup.owner(), series).mean()).isEqualByComparingTo("854.96");
        assertThat(figures(setup.owner(), series).count()).isEqualTo(2);
    }

    @Test
    void shouldRejectFilesThatAreNoShotList() throws Exception {
        Bench.Setup setup = bench.setup("bad-file-user");
        Load load = bench.load(setup, "42.5");

        mvc.perform(upload("/velocity-series", setup, load, "a,b\n1,2\n"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Nichts aus der Datei übernommen.")));
        mvc.perform(upload("/velocity-series", setup, load, "x".repeat(300_000)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Die Datei ist zu groß für eine Schussliste.")));
        // one bad shot and nothing is taken; what the file said is shown escaped
        mvc.perform(upload("/velocity-series", setup, load, "#,Tempo (MPS)\n1,\"864,8\"\n2,<script>\n"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Schuss 2")))
                .andExpect(content().string(not(containsString("2,<script>"))))
                .andExpect(content().string(not(containsString("keine lesbare Geschwindigkeit: <script>"))));
        assertThat(repository.findByOwner(setup.owner())).isEmpty();

        // a good file with a mistake elsewhere in the form: its velocities are kept in the text field
        mvc.perform(upload("/velocity-series", setup, load, GARMIN_CSV, "measuredOn", ""))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Bitte das Datum angeben.")))
                .andExpect(content().string(containsString(">864.8\n863.6\n862.7\n867.9</textarea>")));
        // an empty file is no file: the text field counts
        mvc.perform(upload("/velocity-series", setup, load, ""))
                .andExpect(status().is3xxRedirection());
        assertThat(velocities(setup.owner(), only(setup.owner()).getId())).containsExactly("850", "852", "848");

        mvc.perform(multipart("/velocity-series").file(csv(GARMIN_CSV)).with(user("bad-file-user"))
                        .param("cartridgeBatch", batchOf(setup, load).getId().toString()))
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldBelongToACartridgeBatchAndTakeItsLoad() throws Exception {
        Bench.Setup setup = bench.setup("prefill-series-user");
        Load load = bench.load(setup, "42.5");
        Load heavier = bench.load(setup, "43");
        CartridgeBatch older = bench.batch(setup, load, LocalDate.of(2026, 10, 1));
        CartridgeBatch batch = bench.batch(setup, load, LocalDate.of(2026, 11, 1));
        Bench.Setup stranger = bench.setup("prefill-series-stranger");
        CartridgeBatch foreign = bench.batch(stranger, bench.load(stranger, "42.5"), LocalDate.of(2026, 11, 2));

        // there is no field for the load any more
        mvc.perform(get("/velocity-series/new").with(user("prefill-series-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("name=\"load\""))))
                .andExpect(content().string(not(containsString("selected=\"selected\">01.11.2026"))));
        // the batch brings its rifle
        mvc.perform(get("/velocity-series/new").param("batch", older.getId().toString()).with(user("prefill-series-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("selected=\"selected\">01.10.2026, 20 Stück, 42.5 gr Vihtavuori N555")))
                .andExpect(content().string(containsString("selected=\"selected\">TRG prefill-series-user (6.5 Creedmoor)<")));
        // from a load: its newest batch; a load without batches selects nothing
        mvc.perform(get("/velocity-series/new").param("load", load.getId().toString()).with(user("prefill-series-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("selected=\"selected\">01.11.2026, 20 Stück, 42.5 gr Vihtavuori N555")));
        mvc.perform(get("/velocity-series/new").param("load", heavier.getId().toString()).with(user("prefill-series-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("selected=\"selected\">01."))));
        // ids of another user are ignored
        mvc.perform(get("/velocity-series/new").param("batch", foreign.getId().toString()).with(user("prefill-series-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("selected=\"selected\">01.11.2026"))))
                .andExpect(content().string(not(containsString("02.11.2026"))));

        // the load is the one of the batch, whatever the request says
        mvc.perform(form("/velocity-series", setup, load, "cartridgeBatch", batch.getId().toString(),
                        "load", heavier.getId().toString()))
                .andExpect(status().is3xxRedirection());
        VelocitySeries series = only(setup.owner());
        assertThat(series.getCartridgeBatch()).isEqualTo(batch.getId());
        assertThat(series.getLoad()).isEqualTo(load.getId());

        // moved to a batch of another load, the series moves to that load
        CartridgeBatch heavy = bench.batch(setup, heavier, LocalDate.of(2026, 11, 3));
        mvc.perform(form("/velocity-series/" + series.getId(), setup, load, "cartridgeBatch", heavy.getId().toString()))
                .andExpect(status().is3xxRedirection());
        assertThat(only(setup.owner()).getCartridgeBatch()).isEqualTo(heavy.getId());
        assertThat(only(setup.owner()).getLoad()).isEqualTo(heavier.getId());

        // batch and rifle must be the user's own
        mvc.perform(form("/velocity-series", setup, load, "cartridgeBatch", foreign.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Bitte eine Patronencharge aus der Liste wählen.")));
        mvc.perform(form("/velocity-series", setup, load, "rifle", stranger.rifle().toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Bitte eine Waffe aus der Liste wählen.")))
                .andExpect(content().string(not(containsString("prefill-series-stranger"))));
        assertThat(repository.findByOwner(setup.owner())).hasSize(1);
    }

    @Test
    void shouldKeepABatchThatHasSeries() throws Exception {
        Bench.Setup setup = bench.setup("kept-batch-user");
        Load load = bench.load(setup, "42.5");
        CartridgeBatch batch = batchOf(setup, load);
        mvc.perform(form("/velocity-series", setup, load))
                .andExpect(status().is3xxRedirection());
        UUID id = only(setup.owner()).getId();

        mvc.perform(post("/cartridge-batches/" + batch.getId() + "/delete").with(user("kept-batch-user")).with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/cartridge-batches/" + batch.getId() + "/edit"))
                .andExpect(flash().attribute("error", containsString("hat Messreihen und kann nicht gelöscht werden")));
        assertThat(batchRepository.findByIdAndOwner(batch.getId(), setup.owner())).isPresent();

        // without its series it can go
        mvc.perform(post("/velocity-series/" + id + "/delete").with(user("kept-batch-user")).with(csrf()))
                .andExpect(status().is3xxRedirection());
        mvc.perform(post("/cartridge-batches/" + batch.getId() + "/delete").with(user("kept-batch-user")).with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/cartridge-batches"));
        assertThat(batchRepository.findByIdAndOwner(batch.getId(), setup.owner())).isEmpty();
    }

    @Test
    void shouldHideSeriesFromOtherUsers() throws Exception {
        Bench.Setup setup = bench.setup("series-owner-a");
        Load load = bench.load(setup, "42.5");
        mvc.perform(form("/velocity-series", setup, load))
                .andExpect(status().is3xxRedirection());
        UUID id = only(setup.owner()).getId();
        Bench.Setup other = bench.setup("series-owner-b");
        Load otherLoad = bench.load(other, "42.5");

        mvc.perform(get("/velocity-series").with(user("series-owner-b")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Noch keine Messreihe.")));
        // the series of everybody, with whose they are; and the ones of a load of somebody else
        mvc.perform(get("/velocity-series").param("scope", "all").with(user("series-owner-b")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("20.11.2026")))
                .andExpect(content().string(containsString(">series-owner-a</td>")))
                .andExpect(content().string(containsString("title=\"Ansehen\"")))
                .andExpect(content().string(containsString("href=\"/velocity-series?scope=all\"")));
        mvc.perform(get("/velocity-series").param("load", load.getId().toString()).with(user("series-owner-b")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Nur Ladung")))
                .andExpect(content().string(containsString("20.11.2026")))
                .andExpect(content().string(containsString(">Median 850 m/s<")));
        mvc.perform(get("/velocity-series/" + id + "/edit").with(user("series-owner-b")))
                .andExpect(status().isOk())
                // everybody may look at it, only its owner or an administrator may change it
                .andExpect(content().string(containsString("Du kannst ihn ansehen, aber nicht ändern.")));
        mvc.perform(form("/velocity-series/" + id, other, otherLoad))
                .andExpect(status().isForbidden());
        mvc.perform(upload("/velocity-series/" + id, other, otherLoad, GARMIN_CSV))
                .andExpect(status().isForbidden());
        mvc.perform(post("/velocity-series/" + id + "/delete").with(user("series-owner-b")).with(csrf()))
                .andExpect(status().isForbidden());

        assertThat(only(setup.owner()).getId()).isEqualTo(id);
        assertThat(velocities(setup.owner(), id)).hasSize(3);
        assertThat(repository.findByOwner(other.owner())).isEmpty();
    }

    @Test
    void shouldRejectInvalidSeries() throws Exception {
        Bench.Setup setup = bench.setup("strict-series-user");
        Load load = bench.load(setup, "42.5");

        mvc.perform(post("/velocity-series").with(user("strict-series-user")).with(csrf())
                        .param("cartridgeBatch", "").param("rifle", "").param("measuredOn", "").param("velocities", ""))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Bitte eine Patronencharge wählen.")))
                .andExpect(content().string(containsString("Bitte eine Waffe wählen.")))
                .andExpect(content().string(containsString("Bitte das Datum angeben.")))
                .andExpect(content().string(containsString("Bitte mindestens eine Geschwindigkeit eintragen")));

        mvc.perform(form("/velocity-series", setup, load, "velocities", "850 abc", "temperature", "-273.15"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Keine Geschwindigkeit: abc.")))
                .andExpect(content().string(containsString("Die Temperatur muss über")))
                // what was typed is kept
                .andExpect(content().string(containsString(">850 abc</textarea>")));
        mvc.perform(form("/velocity-series", setup, load, "velocities", "850 0"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Jede Geschwindigkeit muss größer als 0")));
        mvc.perform(form("/velocity-series", setup, load, "velocities", "850 3001"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("höchstens 3000 m/s")));

        mvc.perform(post("/velocity-series").with(user("strict-series-user"))
                        .param("cartridgeBatch", batchOf(setup, load).getId().toString())
                        .param("rifle", setup.rifle().toString())
                        .param("measuredOn", "2026-11-20").param("velocities", "850"))
                .andExpect(status().isForbidden());

        assertThat(repository.findByOwner(setup.owner())).isEmpty();
    }

    @Test
    void shouldFilterByLoadAndPageInTheDatabaseNewestFirst() throws Exception {
        Bench.Setup setup = bench.setup("paging-series-user");
        Load load = bench.load(setup, "42.5");
        Load heavier = bench.load(setup, "43");
        for (int day = 1; day <= 22; day++) {
            VelocitySeries series = new VelocitySeries();
            series.setOwner(setup.owner());
            series.setLoad(load.getId());
            series.setRifle(setup.rifle());
            series.setCartridgeBatch(batchOf(setup, load).getId());
            series.setMeasuredOn(LocalDate.of(2026, 1, day));
            service.save(series, List.of(new BigDecimal("850"), new BigDecimal("852")));
        }
        mvc.perform(form("/velocity-series", setup, heavier, "measuredOn", "2026-02-14"))
                .andExpect(status().is3xxRedirection());

        String first = mvc.perform(get("/velocity-series").with(user("paging-series-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Einträge 1–20 von 23")))
                .andExpect(content().string(containsString("href=\"/velocity-series?page=2\"")))
                .andReturn().getResponse().getContentAsString();
        assertThat(first).contains("14.02.2026", "22.01.2026", "04.01.2026").doesNotContain("03.01.2026", "01.01.2026");
        assertThat(first.indexOf("14.02.2026")).isLessThan(first.indexOf("22.01.2026"));

        // only the series of one load; the filter stays in the links
        String filtered = mvc.perform(get("/velocity-series").param("load", load.getId().toString())
                        .with(user("paging-series-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Einträge 1–20 von 22")))
                .andExpect(content().string(containsString("Nur Ladung")))
                .andExpect(content().string(containsString("href=\"/velocity-series?page=2&amp;load=" + load.getId() + "\"")))
                .andExpect(content().string(containsString("href=\"/velocity-series/new?load=" + load.getId() + "&amp;from=/velocity-series")))
                .andReturn().getResponse().getContentAsString();
        assertThat(filtered).contains("22.01.2026").doesNotContain("14.02.2026");

        String second = mvc.perform(get("/velocity-series").param("load", load.getId().toString()).param("page", "2")
                        .with(user("paging-series-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Einträge 21–22 von 22")))
                .andReturn().getResponse().getContentAsString();
        assertThat(second).contains("02.01.2026", "01.01.2026").doesNotContain("03.01.2026");

        mvc.perform(get("/velocity-series").param("load", heavier.getId().toString()).with(user("paging-series-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Einträge 1–1 von 1")))
                .andExpect(content().string(containsString("14.02.2026")));
    }

    @Test
    void shouldSumUpAllSeriesOfALoadAndChartVelocityOverTemperature() throws Exception {
        Bench.Setup setup = bench.setup("summary-user");
        Load load = bench.load(setup, "42.5");
        Load other = bench.load(setup, "43");

        // one series, no temperature: figures, but nothing to chart
        mvc.perform(form("/velocity-series", setup, load, "velocities", "860 862 861"))
                .andExpect(status().is3xxRedirection());
        mvc.perform(get("/velocity-series").param("load", load.getId().toString()).with(user("summary-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(">Median 861 m/s<")))
                .andExpect(content().string(containsString(">SD 0.82 m/s<")))
                .andExpect(content().string(containsString(">aus 3 Schüssen in 1 Messreihe<")))
                .andExpect(content().string(not(containsString("<svg role=\"img\""))));

        // two more with temperatures, and one of another load that must not count
        mvc.perform(form("/velocity-series", setup, load, "velocities", "850 852", "temperature", "5",
                        "measuredOn", "2026-11-21"))
                .andExpect(status().is3xxRedirection());
        mvc.perform(form("/velocity-series", setup, load, "velocities", "870 872 990", "temperature", "25",
                        "measuredOn", "2026-11-22"))
                .andExpect(status().is3xxRedirection());
        mvc.perform(form("/velocity-series", setup, other, "velocities", "700 701", "temperature", "15"))
                .andExpect(status().is3xxRedirection());

        // all eight shots: 850 852 860 861 862 870 872 990; the outlier moves the median little
        mvc.perform(get("/velocity-series").param("load", load.getId().toString()).with(user("summary-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(">Median 861.5 m/s<")))
                .andExpect(content().string(containsString(">SD 43.25 m/s<")))
                .andExpect(content().string(containsString(">aus 8 Schüssen in 3 Messreihen<")))
                // the two series with a temperature: 851 m/s at 5 °C, 910.67 m/s at 25 °C
                .andExpect(content().string(containsString("<svg role=\"img\"")))
                .andExpect(content().string(containsString("Trend +2.98 m/s je °C")))
                .andExpect(content().string(containsString("21.11.2026, TRG summary-user (6.5 Creedmoor): 5 °C, 851 m/s")))
                .andExpect(content().string(containsString("22.11.2026, TRG summary-user (6.5 Creedmoor): 25 °C, 910.67 m/s")))
                .andExpect(content().string(not(containsString("15 °C, 700.5 m/s"))));

        // without the filter there is no summary
        mvc.perform(get("/velocity-series").with(user("summary-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("Alle Messreihen dieser Ladung"))));
        // everybody may read it: somebody else gets the same figures for this load, and may only look
        bench.register("summary-stranger");
        mvc.perform(get("/velocity-series").param("load", load.getId().toString()).with(user("summary-stranger")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(">Median 861.5 m/s<")))
                .andExpect(content().string(containsString(">aus 8 Schüssen in 3 Messreihen<")))
                .andExpect(content().string(containsString("title=\"Ansehen\"")))
                .andExpect(content().string(not(containsString("title=\"Bearbeiten\""))));
    }
}
