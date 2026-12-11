package de.tho.reloading.web;

import com.sun.net.httpserver.HttpServer;
import de.tho.reloading.entity.Load;
import de.tho.reloading.entity.Trickler;
import de.tho.reloading.repository.TricklerRepository;
import org.junit.jupiter.api.AfterEach;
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

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static de.tho.reloading.Logins.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Tricklers: a user adds their own by an address the operator allows, and sends it the charge of a load. The
 * device is a small HTTP server here that answers like a Robo-Trickler: changes only by POST with a form (all
 * firmware 2.15 takes; 2.14 takes it too), and "Value set." also for what it did not take (2.14).
 * The tests share one database and are not rolled back, so every test uses its own users.
 */
@SpringBootTest(properties = {
        "reloading.trickler.allowed-hosts=localhost",
        "reloading.mcp.enabled=true",
        "reloading.mcp.resource=https://ladebuch.test/mcp",
        "reloading.mcp.issuer=https://idp.invalid/realms/test"})
@Testcontainers
@Import(Bench.class)
class TricklerPagesTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private Bench bench;

    @Autowired
    private TricklerRepository repository;

    private MockMvc mvc;

    // the device
    private HttpServer device;
    private final List<String> profiles = List.of("avg", "calibrate");
    private final List<String> calls = new ArrayList<>();
    private volatile int profile = 1;
    private volatile String target = "40.000";
    private volatile boolean running;
    // like the real one, which answers "Value set." whatever happens: here it then keeps what it had
    private volatile boolean deaf;
    // what a firmware that names the unit of its scale says: "gn", "g" or ""; null for one that does not
    private volatile String unit;

    @BeforeEach
    void setUp() throws IOException {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        device = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        device.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            // what is to be changed comes as a form; told apart from what is read by the method
            boolean post = "POST".equals(exchange.getRequestMethod());
            String form = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String query = post ? form : "";
            calls.add(path + (query.isEmpty() ? "" : "?" + query));
            boolean change = path.startsWith("/set") || path.startsWith("/system/");
            String body = change != post || exchange.getRequestURI().getQuery() != null ? null : switch (path) {
                case "/getTricklerState" -> "{\"weight\":0.000,\"running\":" + running
                        + (unit == null ? "" : ",\"unit\":\"" + unit + "\"") + "}";
                case "/getTarget" -> target;
                case "/getProfile" -> profiles.get(profile);
                case "/getProfileList" -> "[\"avg\",\"calibrate\"]";
                case "/profiles/avg.txt" -> "{\"general\":{\"tolerance\":0.000},\"trickleMap\":[{\"diffWeight\":0.030,"
                        + "\"measurements\":15,\"stepper\":{\"id\":1,\"steps\":7}}]}";
                case "/setTarget" -> {
                    String value = query.substring("targetWeight=".length());
                    if (!deaf && Double.parseDouble(value) > 0) {
                        target = String.format(java.util.Locale.ROOT, "%.3f", Double.parseDouble(value));
                    }
                    yield "<html><body>Value set.</body></html>";
                }
                case "/setProfile" -> {
                    profile = Integer.parseInt(query.substring("profileNumber=".length()));
                    yield "<html><body>Value set.</body></html>";
                }
                case "/system/stop" -> {
                    running = false;
                    yield "<html><body>Stopped...</body></html>";
                }
                default -> null;
            };
            byte[] bytes = (body == null ? "not found" : body).getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(body == null ? 404 : 200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        device.start();
    }

    @AfterEach
    void tearDown() {
        device.stop(0);
    }

    private String address() {
        return "http://localhost:" + device.getAddress().getPort();
    }

    private Trickler create(String subject, String profileName) throws Exception {
        UUID owner = bench.register(subject);
        mvc.perform(post("/tricklers").with(user(subject)).with(csrf())
                        .param("name", "Robo " + subject).param("address", address() + "/"))
                .andExpect(status().is3xxRedirection());
        Trickler trickler = repository.findByOwner(owner).getFirst();
        if (profileName != null) {
            mvc.perform(post("/tricklers/" + trickler.getId()).with(user(subject)).with(csrf())
                            .param("name", trickler.getName()).param("address", trickler.getAddress())
                            .param("profile", profileName))
                    .andExpect(status().is3xxRedirection());
        }
        return repository.findById(trickler.getId()).orElseThrow();
    }

    @Test
    void shouldOnlyTakeAddressesTheOperatorAllows() throws Exception {
        UUID owner = bench.register("trickler-address-user");
        for (String refused : List.of("http://169.254.169.254", "http://keycloak.internal:8080",
                "http://localhost.evil.example", "http://sub.localhost", "ftp://localhost", "http://localhost/admin?x=1", "http://user@localhost",
                "nonsense")) {
            mvc.perform(post("/tricklers").with(user("trickler-address-user")).with(csrf())
                            .param("name", "Robo").param("address", refused))
                    .andExpect(status().isOk());
        }
        assertThat(repository.findByOwner(owner)).isEmpty();
        // nothing was called to find that out
        assertThat(calls).isEmpty();

        Trickler trickler = create("trickler-address-user", null);
        // stored without the slash
        assertThat(trickler.getAddress()).isEqualTo(address());
        assertThat(trickler.getProfile()).isNull();
    }

    @Test
    void shouldShowWhatTheDeviceSaysToItsOwnerOnly() throws Exception {
        Trickler trickler = create("trickler-owner", "avg");

        mvc.perform(get("/tricklers").with(user("trickler-owner")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Robo trickler-owner")));
        // the profiles come from the device
        mvc.perform(get("/tricklers/" + trickler.getId() + "/edit").with(user("trickler-owner")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<option value=\"calibrate\">calibrate</option>")))
                .andExpect(content().string(containsString("selected=\"selected\">avg</option>")));
        mvc.perform(get("/tricklers/" + trickler.getId() + "/state").with(user("trickler-owner")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reachable", is(true)))
                .andExpect(jsonPath("$.weight", is("0.000")))
                .andExpect(jsonPath("$.running", is(false)))
                .andExpect(jsonPath("$.target", is("40.000")))
                .andExpect(jsonPath("$.profile", is("calibrate")));

        // nobody else: not in the list, not by its id
        bench.register("trickler-stranger");
        mvc.perform(get("/tricklers").with(user("trickler-stranger")))
                .andExpect(content().string(not(containsString("Robo trickler-owner"))));
        mvc.perform(get("/tricklers/" + trickler.getId() + "/edit").with(user("trickler-stranger")))
                .andExpect(status().isNotFound());
        mvc.perform(get("/tricklers/" + trickler.getId() + "/state").with(user("trickler-stranger")))
                .andExpect(status().isNotFound());
        mvc.perform(post("/tricklers/" + trickler.getId() + "/stop").with(user("trickler-stranger")).with(csrf()))
                .andExpect(status().isNotFound());

        // a device that is gone is told, not an error
        device.stop(0);
        mvc.perform(get("/tricklers/" + trickler.getId() + "/state").with(user("trickler-owner")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reachable", is(false)));
        mvc.perform(get("/tricklers/" + trickler.getId() + "/edit").with(user("trickler-owner")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Die Profile lassen sich gerade nicht lesen.")));
    }

    @Test
    void shouldSetUpTheTricklerForALoadAndCheckThatItArrived() throws Exception {
        Bench.Setup setup = bench.setup("trickler-load-user");
        Load load = bench.loadOfLots(setup, "42.5");
        Trickler trickler = create("trickler-load-user", "avg");
        calls.clear();

        mvc.perform(get("/loads/" + load.getId() + "/edit").with(user("trickler-load-user")))
                .andExpect(content().string(containsString("An Trickler senden")))
                .andExpect(content().string(containsString("42.500 gr")));

        // the profile first, then the charge in grains, each read back; never a start
        mvc.perform(post("/loads/" + load.getId() + "/trickler").with(user("trickler-load-user")).with(csrf())
                        .param("trickler", trickler.getId().toString()))
                .andExpect(redirectedUrl("/loads/" + load.getId() + "/edit"))
                .andExpect(flash().attribute("success", containsString("Ziel 42.500 gr, Profil avg. Gestartet wird am Gerät.")));
        assertThat(profile).isZero();
        assertThat(target).isEqualTo("42.500");
        assertThat(calls).containsSubsequence("/getTricklerState", "/setProfile?profileNumber=0", "/getProfile",
                "/setTarget?targetWeight=42.500", "/getTarget");
        assertThat(calls).noneMatch(call -> call.contains("start"));

        // a firmware that names the unit of its scale gets the charge in that unit
        unit = "g";
        mvc.perform(post("/loads/" + load.getId() + "/trickler").with(user("trickler-load-user")).with(csrf()))
                .andExpect(flash().attribute("success", containsString("Ziel 2.754 g, Profil avg.")));
        assertThat(target).isEqualTo("2.754");
        mvc.perform(get("/tricklers/" + trickler.getId() + "/state").with(user("trickler-load-user")))
                .andExpect(jsonPath("$.unit", is("g")))
                .andExpect(jsonPath("$.unitKnown", is(true)));
        // a unit that is neither, or none: a number would be a wrong charge, so nothing is sent
        unit = "";
        calls.clear();
        mvc.perform(post("/loads/" + load.getId() + "/trickler").with(user("trickler-load-user")).with(csrf()))
                .andExpect(flash().attribute("error", containsString("keine Einheit, die das Ladebuch kennt")));
        assertThat(calls).noneMatch(call -> call.startsWith("/set"));
        mvc.perform(get("/tricklers/" + trickler.getId() + "/state").with(user("trickler-load-user")))
                .andExpect(jsonPath("$.unitKnown", is(false)));
        unit = "gn";
        mvc.perform(post("/loads/" + load.getId() + "/trickler").with(user("trickler-load-user")).with(csrf()))
                .andExpect(flash().attribute("success", containsString("Ziel 42.500 gr, Profil avg.")));
        assertThat(target).isEqualTo("42.500");

        // the device says "Value set." but keeps what it had: not set, and said so
        deaf = true;
        Load other = bench.loadOfLots(setup, "43.1");
        mvc.perform(post("/loads/" + other.getId() + "/trickler").with(user("trickler-load-user")).with(csrf()))
                .andExpect(flash().attribute("error", containsString("hat das Ziel nicht übernommen")))
                .andExpect(flash().attribute("error", containsString("42.500 gr statt 43.100 gr")));
        deaf = false;

        // not while it runs
        running = true;
        calls.clear();
        mvc.perform(post("/loads/" + other.getId() + "/trickler").with(user("trickler-load-user")).with(csrf()))
                .andExpect(flash().attribute("error", containsString("läuft gerade")));
        assertThat(calls).noneMatch(call -> call.startsWith("/set"));
        mvc.perform(post("/tricklers/" + trickler.getId() + "/stop").with(user("trickler-load-user")).with(csrf()))
                .andExpect(flash().attribute("success", containsString("ist gestoppt")));
        assertThat(running).isFalse();

        // a profile that is gone from the device
        trickler.setProfile("n140");
        repository.save(trickler);
        mvc.perform(post("/loads/" + other.getId() + "/trickler").with(user("trickler-load-user")).with(csrf()))
                .andExpect(flash().attribute("error", containsString("gibt es auf dem Trickler nicht")));
        assertThat(target).isEqualTo("42.500");

        // somebody else's load, and somebody else's trickler
        Bench.Setup stranger = bench.setup("trickler-load-stranger");
        Load foreign = bench.loadOfLots(stranger, "41.0");
        mvc.perform(post("/loads/" + foreign.getId() + "/trickler").with(user("trickler-load-user")).with(csrf()))
                .andExpect(status().isNotFound());
        mvc.perform(post("/loads/" + foreign.getId() + "/trickler").with(user("trickler-load-stranger")).with(csrf())
                        .param("trickler", trickler.getId().toString()))
                .andExpect(flash().attribute("error", "Bitte einen Trickler wählen."));
        assertThat(target).isEqualTo("42.500");
    }

    /** A tool of the MCP endpoint, called with a token of this user. */
    private org.springframework.test.web.servlet.ResultActions tool(String subject, String name, String arguments)
            throws Exception {
        return mvc.perform(post("/mcp").contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .accept(org.springframework.http.MediaType.APPLICATION_JSON)
                .content("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/call\",\"params\":{\"name\":\"" + name
                        + "\",\"arguments\":" + arguments + "}}")
                .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt()
                        .jwt(token -> token.subject(subject).claim("preferred_username", subject))
                        .authorities(new org.springframework.security.core.authority.SimpleGrantedAuthority(
                                "SCOPE_reloading.read"))));
    }

    @Test
    void shouldLetTheAssistantOfTheOwnerReadTheDeviceAndChangeNothing() throws Exception {
        Trickler trickler = create("trickler-mcp-user", "avg");
        unit = "g";
        calls.clear();
        String id = "{\"id\":\"" + trickler.getId() + "\"}";

        tool("trickler-mcp-user", "list_tricklers", "{}")
                .andExpect(jsonPath("$.result.structuredContent.tricklers[0].id", is(trickler.getId().toString())))
                .andExpect(jsonPath("$.result.structuredContent.tricklers[0].selected_profile", is("avg")))
                // where the device is in the network is nothing an assistant needs
                .andExpect(content().string(not(containsString("localhost"))));
        tool("trickler-mcp-user", "get_trickler_state", id)
                .andExpect(jsonPath("$.result.isError", is(false)))
                .andExpect(jsonPath("$.result.structuredContent.reachable", is(true)))
                .andExpect(jsonPath("$.result.structuredContent.unit", is("grams")))
                .andExpect(jsonPath("$.result.structuredContent.target", is(40.0)))
                .andExpect(jsonPath("$.result.structuredContent.running", is(false)))
                .andExpect(jsonPath("$.result.structuredContent.active_profile", is("calibrate")))
                .andExpect(jsonPath("$.result.structuredContent.profiles[0]", is("avg")));
        tool("trickler-mcp-user", "get_trickler_profile", "{\"id\":\"" + trickler.getId() + "\",\"profile\":\"avg\"}")
                .andExpect(jsonPath("$.result.structuredContent.content.trickleMap[0].stepper.steps", is(7)));
        // a name the device does not list never becomes a path
        tool("trickler-mcp-user", "get_trickler_profile",
                "{\"id\":\"" + trickler.getId() + "\",\"profile\":\"../config\"}")
                .andExpect(jsonPath("$.result.isError", is(true)));
        // only read: nothing was set, started or stopped
        assertThat(calls).allMatch(call -> call.startsWith("/get") || call.equals("/profiles/avg.txt"));

        // nobody else's
        bench.register("trickler-mcp-stranger");
        tool("trickler-mcp-stranger", "list_tricklers", "{}")
                .andExpect(jsonPath("$.result.structuredContent.tricklers").isEmpty());
        tool("trickler-mcp-stranger", "get_trickler_state", id)
                .andExpect(jsonPath("$.result.isError", is(true)));

        // gone: told, not an error
        device.stop(0);
        tool("trickler-mcp-user", "get_trickler_state", id)
                .andExpect(jsonPath("$.result.structuredContent.reachable", is(false)));
    }
}
