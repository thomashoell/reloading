package de.tho.reloading.web;

import de.tho.reloading.entity.CartridgeBatch;
import de.tho.reloading.entity.Load;
import de.tho.reloading.repository.CartridgeBatchRepository;
import de.tho.reloading.repository.CasingLotRepository;
import de.tho.reloading.repository.LoadRepository;
import de.tho.reloading.repository.RifleRepository;
import de.tho.reloading.service.TrashService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Deleting user data puts it to the trash of its owner, from where it is restored or deleted for good.
 * The tests share one database and are not rolled back, so every test uses its own users.
 */
@SpringBootTest
@Testcontainers
@Import(Bench.class)
class TrashPagesTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private Bench bench;

    @Autowired
    private RifleRepository rifles;

    @Autowired
    private LoadRepository loads;

    @Autowired
    private CartridgeBatchRepository batches;

    @Autowired
    private CasingLotRepository casingLots;

    @Autowired
    private TrashService trash;

    @Autowired
    private JdbcTemplate jdbc;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    private boolean stored(String table, UUID id) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM " + table + "_all WHERE id = ?)",
                Boolean.class, id));
    }

    @Test
    void shouldAskBeforeDeleting() throws Exception {
        UUID owner = bench.register("confirm-user");
        UUID rifle = bench.rifle(owner, "Confirm");
        mvc.perform(get("/rifles/" + rifle + "/edit").with(user("confirm-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("data-confirm=\"Waffe in den Papierkorb legen?")))
                .andExpect(content().string(containsString("/js/confirm.js")));
    }

    @Test
    void shouldPutToTheTrashAndRestore() throws Exception {
        UUID owner = bench.register("trash-user");
        UUID rifle = bench.rifle(owner, "Spare");

        mvc.perform(post("/rifles/" + rifle + "/delete").with(user("trash-user")).with(csrf()))
                .andExpect(redirectedUrl("/rifles"))
                .andExpect(flash().attribute("success", containsString("Papierkorb")));
        // gone from the pages, still in the database
        assertThat(rifles.findById(rifle)).isEmpty();
        assertThat(stored("rifle", rifle)).isTrue();
        mvc.perform(get("/rifles").with(user("trash-user")))
                .andExpect(content().string(not(containsString("Spare"))));
        mvc.perform(get("/rifles/" + rifle + "/edit").with(user("trash-user")))
                .andExpect(status().isNotFound());
        mvc.perform(get("/trash").with(user("trash-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(">Spare<")))
                .andExpect(content().string(containsString("value=\"RIFLE:" + rifle + "\"")));

        // nobody else's trash
        bench.register("trash-stranger");
        mvc.perform(get("/trash").with(user("trash-stranger")))
                .andExpect(content().string(not(containsString("Spare"))));
        mvc.perform(post("/trash/restore").param("ref", "RIFLE:" + rifle).with(user("trash-stranger")).with(csrf()))
                .andExpect(redirectedUrl("/trash"))
                .andExpect(flash().attribute("error", containsString("nicht im Papierkorb")));
        assertThat(rifles.findById(rifle)).isEmpty();

        mvc.perform(post("/trash/restore").param("ref", "RIFLE:" + rifle).with(user("trash-user")).with(csrf()))
                .andExpect(redirectedUrl("/trash"))
                .andExpect(flash().attribute("success", "1 Eintrag wiederhergestellt."));
        assertThat(rifles.findById(rifle)).isPresent();
    }

    @Test
    void shouldKeepWhatIsStillInUse() throws Exception {
        Bench.Setup setup = bench.setup("used-trash-user");

        // the case batch is made of it
        mvc.perform(post("/casing-lots/" + setup.casingLot() + "/delete").with(user("used-trash-user")).with(csrf()))
                .andExpect(flash().attribute("error", containsString("wird noch verwendet")));
        assertThat(casingLots.findById(setup.casingLot())).isPresent();
        mvc.perform(get("/trash").with(user("used-trash-user")))
                .andExpect(content().string(containsString("Der Papierkorb ist leer.")));
    }

    @Test
    void shouldRestoreAndPurgeInTheOrderThatWorks() throws Exception {
        Bench.Setup setup = bench.setup("order-trash-user");
        Load load = bench.loadOfLots(setup, "42.5");
        CartridgeBatch batch = bench.batch(setup, load, LocalDate.of(2026, 11, 30));

        // the cartridges first, then their load
        mvc.perform(post("/loads/" + load.getId() + "/delete").with(user("order-trash-user")).with(csrf()))
                .andExpect(flash().attribute("error", containsString("kann nicht gelöscht werden")));
        mvc.perform(post("/cartridge-batches/" + batch.getId() + "/delete").with(user("order-trash-user")).with(csrf()))
                .andExpect(redirectedUrl("/cartridge-batches"));
        mvc.perform(post("/loads/" + load.getId() + "/delete").with(user("order-trash-user")).with(csrf()))
                .andExpect(redirectedUrl("/loads"));

        // the cartridges need their load
        mvc.perform(post("/trash/restore").param("ref", "CARTRIDGE_BATCH:" + batch.getId())
                        .with(user("order-trash-user")).with(csrf()))
                .andExpect(flash().attribute("error", containsString("selbst im Papierkorb liegt: Ladung")));
        assertThat(batches.findById(batch.getId())).isEmpty();
        // together they come back, whatever the order
        mvc.perform(post("/trash/restore").param("refs", "CARTRIDGE_BATCH:" + batch.getId(), "LOAD:" + load.getId())
                        .with(user("order-trash-user")).with(csrf()))
                .andExpect(flash().attribute("success", "2 Einträge wiederhergestellt."));
        assertThat(batches.findById(batch.getId())).isPresent();
        assertThat(loads.findById(load.getId())).isPresent();

        // the same for deleting for good: the load only once its cartridges are gone
        trash.discard(new TrashService.Ref(TrashService.Kind.CARTRIDGE_BATCH, batch.getId()), setup.owner());
        trash.discard(new TrashService.Ref(TrashService.Kind.LOAD, load.getId()), setup.owner());
        mvc.perform(post("/trash/purge").param("ref", "LOAD:" + load.getId())
                        .with(user("order-trash-user")).with(csrf()))
                .andExpect(flash().attribute("error", containsString("Lösche das zuerst endgültig")));
        assertThat(stored("load", load.getId())).isTrue();
        mvc.perform(post("/trash/purge").param("refs", "LOAD:" + load.getId(), "CARTRIDGE_BATCH:" + batch.getId())
                        .with(user("order-trash-user")).with(csrf()))
                .andExpect(flash().attribute("success", "2 Einträge endgültig gelöscht."));
        assertThat(stored("load", load.getId())).isFalse();
        assertThat(stored("cartridge_batch", batch.getId())).isFalse();
    }

    @Test
    void shouldEmptyTheTrash() throws Exception {
        UUID owner = bench.register("empty-trash-user");
        UUID first = bench.rifle(owner, "First");
        UUID second = bench.rifle(owner, "Second");
        trash.discard(new TrashService.Ref(TrashService.Kind.RIFLE, first), owner);
        trash.discard(new TrashService.Ref(TrashService.Kind.RIFLE, second), owner);

        mvc.perform(post("/trash/empty").with(user("empty-trash-user")).with(csrf()))
                .andExpect(flash().attribute("success", "2 Einträge endgültig gelöscht."));
        assertThat(stored("rifle", first)).isFalse();
        assertThat(stored("rifle", second)).isFalse();
        // nothing ticked
        mvc.perform(post("/trash/purge").with(user("empty-trash-user")).with(csrf()))
                .andExpect(flash().attribute("error", "Bitte mindestens einen Eintrag auswählen."));
    }

    @Test
    void shouldDeleteForGoodAfterThirtyDays() {
        UUID owner = bench.register("expired-trash-user");
        UUID old = bench.rifle(owner, "Old");
        UUID recent = bench.rifle(owner, "Recent");
        trash.discard(new TrashService.Ref(TrashService.Kind.RIFLE, old), owner);
        trash.discard(new TrashService.Ref(TrashService.Kind.RIFLE, recent), owner);
        jdbc.update("UPDATE rifle_all SET deleted_at = now() - interval '31 days' WHERE id = ?", old);

        trash.purgeExpired();

        assertThat(stored("rifle", old)).isFalse();
        assertThat(stored("rifle", recent)).isTrue();
    }
}
