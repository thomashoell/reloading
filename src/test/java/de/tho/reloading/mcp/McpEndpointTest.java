package de.tho.reloading.mcp;

import de.tho.reloading.entity.Load;
import de.tho.reloading.web.Bench;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static de.tho.reloading.Logins.user;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The MCP endpoint: only with an access token that has the scope to read, and only the data of its user.
 * The tests share one database and are not rolled back, so every test uses its own users.
 */
@SpringBootTest(properties = {
        "reloading.mcp.enabled=true",
        "reloading.mcp.resource=https://ladebuch.test/mcp",
        "reloading.mcp.issuer=https://idp.invalid/realms/test"})
@Testcontainers
@Import(Bench.class)
class McpEndpointTest {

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

    /** An access token of this user with the scope to read. */
    private static RequestPostProcessor token(String subject) {
        return jwt().jwt(token -> token.subject(subject).claim("preferred_username", subject))
                .authorities(new SimpleGrantedAuthority("SCOPE_reloading.read"));
    }

    private static MockHttpServletRequestBuilder rpc(String body) {
        return post("/mcp").contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON).content(body);
    }

    private static String call(String tool, String arguments) {
        return "{\"jsonrpc\":\"2.0\",\"id\":7,\"method\":\"tools/call\",\"params\":{\"name\":\"" + tool
                + "\",\"arguments\":" + arguments + "}}";
    }

    @Test
    void shouldTellWhereToGetATokenAndRefuseWithoutOne() throws Exception {
        mvc.perform(rpc("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", containsString(
                        "resource_metadata=\"https://ladebuch.test/.well-known/oauth-protected-resource/mcp\"")))
                .andExpect(header().string("WWW-Authenticate", containsString("scope=\"reloading.read\"")));
        mvc.perform(get("/.well-known/oauth-protected-resource/mcp"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resource", is("https://ladebuch.test/mcp")))
                .andExpect(jsonPath("$.authorization_servers", hasSize(1)))
                .andExpect(jsonPath("$.authorization_servers[0]", is("https://idp.invalid/realms/test")))
                .andExpect(jsonPath("$.scopes_supported", hasSize(1)))
                .andExpect(jsonPath("$.scopes_supported[0]", is("reloading.read")));

        // a token without the scope, and the login of the pages, are not enough
        bench.register("mcp-no-scope");
        mvc.perform(rpc("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}")
                        .with(jwt().jwt(token -> token.subject("mcp-no-scope"))))
                .andExpect(status().isForbidden());
        mvc.perform(rpc("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}").with(user("mcp-no-scope")))
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldSpeakTheProtocol() throws Exception {
        bench.register("mcp-protocol");
        mvc.perform(rpc("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{\"protocolVersion\":"
                        + "\"2025-06-18\",\"capabilities\":{},\"clientInfo\":{\"name\":\"test\",\"version\":\"1\"}}}")
                        .with(token("mcp-protocol")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id", is(1)))
                .andExpect(jsonPath("$.result.protocolVersion", is("2025-06-18")))
                .andExpect(jsonPath("$.result.serverInfo.name", is("reloading")))
                .andExpect(jsonPath("$.result.capabilities.tools").exists());
        // a revision this server does not speak: it offers its latest
        mvc.perform(rpc("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{\"protocolVersion\":\"1999-01-01\"}}")
                        .with(token("mcp-protocol")))
                .andExpect(jsonPath("$.result.protocolVersion", is(McpController.VERSIONS.getFirst())));
        mvc.perform(rpc("{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}").with(token("mcp-protocol")))
                .andExpect(status().isAccepted())
                .andExpect(content().string(""));
        mvc.perform(rpc("{\"jsonrpc\":\"2.0\",\"id\":\"a\",\"method\":\"ping\"}").with(token("mcp-protocol")))
                .andExpect(jsonPath("$.id", is("a")))
                .andExpect(jsonPath("$.result").exists());
        mvc.perform(rpc("{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"resources/list\"}").with(token("mcp-protocol")))
                .andExpect(jsonPath("$.error.code", is(-32601)));
        mvc.perform(get("/mcp").with(token("mcp-protocol")))
                .andExpect(status().isMethodNotAllowed());

        // every tool only reads
        mvc.perform(rpc("{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"tools/list\"}").with(token("mcp-protocol")))
                .andExpect(jsonPath("$.result.tools[*].name", hasItems("list_loads", "get_load", "list_rifles",
                        "list_cartridge_batches", "get_ladder", "find_by_code")))
                // no tricklers where the operator allows none
                .andExpect(jsonPath("$.result.tools[*].name", org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.hasItem("get_trickler_state"))))
                .andExpect(jsonPath("$.result.tools[*].annotations.readOnlyHint", everyItem(is(true))))
                .andExpect(jsonPath("$.result.tools[0].inputSchema.type", is("object")));
        mvc.perform(rpc(call("delete_everything", "{}")).with(token("mcp-protocol")))
                .andExpect(jsonPath("$.error.code", is(-32602)));
    }

    @Test
    void shouldOnlyReadTheDataOfTheUserOfTheToken() throws Exception {
        Bench.Setup setup = bench.setup("mcp-reader");
        Load load = bench.loadOfLots(setup, "42.5");
        bench.batch(setup, load, java.time.LocalDate.of(2026, 11, 30));
        Bench.Setup other = bench.setup("mcp-other");
        Load foreign = bench.loadOfLots(other, "43.1");

        mvc.perform(rpc(call("list_loads", "{}")).with(token("mcp-reader")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.isError", is(false)))
                .andExpect(jsonPath("$.result.structuredContent.loads", hasSize(1)))
                .andExpect(jsonPath("$.result.structuredContent.loads[0].id", is(load.getId().toString())))
                // the units are in the names
                .andExpect(jsonPath("$.result.structuredContent.loads[0].powder_charge_grains", is(42.5)))
                .andExpect(jsonPath("$.result.structuredContent.loads[0].overall_length_coal_mm", is(71.12)))
                .andExpect(jsonPath("$.result.structuredContent.loads[0].caliber", is("6.5 Creedmoor")))
                .andExpect(jsonPath("$.result.content[0].type", is("text")))
                .andExpect(jsonPath("$.result.content[0].text", containsString("\"powder_charge_grains\":42.50")));
        mvc.perform(rpc(call("get_load", "{\"id\":\"" + load.getId() + "\"}")).with(token("mcp-reader")))
                .andExpect(jsonPath("$.result.structuredContent.cartridge_batches", hasSize(1)))
                .andExpect(jsonPath("$.result.structuredContent.cartridge_batches[0].quantity", is(20)))
                .andExpect(jsonPath("$.result.structuredContent.made_of", hasSize(4)));
        mvc.perform(rpc(call("list_rifles", "{}")).with(token("mcp-reader")))
                .andExpect(jsonPath("$.result.structuredContent.rifles[*].name", hasItems("TRG mcp-reader")));
        mvc.perform(rpc(call("list_lots", "{\"kind\":\"bullet\"}")).with(token("mcp-reader")))
                .andExpect(jsonPath("$.result.structuredContent.lots[0].lot", is("B-mcp-reader")));

        // somebody else's load is not there for this user; the tool says so, as a result the assistant can read
        mvc.perform(rpc(call("get_load", "{\"id\":\"" + foreign.getId() + "\"}")).with(token("mcp-reader")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.isError", is(true)))
                .andExpect(jsonPath("$.result.content[0].text", containsString("no load with this id")));
        mvc.perform(rpc(call("get_load", "{\"id\":\"nonsense\"}")).with(token("mcp-reader")))
                .andExpect(jsonPath("$.result.isError", is(true)));
        mvc.perform(rpc(call("list_lots", "{}")).with(token("mcp-reader")))
                .andExpect(jsonPath("$.result.isError", is(true)));
    }
}
