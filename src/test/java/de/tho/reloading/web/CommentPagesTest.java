package de.tho.reloading.web;

import de.tho.reloading.entity.CartridgeBatch;
import de.tho.reloading.entity.Comment;
import de.tho.reloading.entity.Load;
import de.tho.reloading.entity.VelocitySeries;
import de.tho.reloading.repository.CommentRepository;
import de.tho.reloading.repository.CommentThread;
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
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static de.tho.reloading.Logins.user;
import static de.tho.reloading.Logins.viewer;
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
 * Comments under loads, cartridge batches and velocity series: oldest first, by any editor, also on data of
 * somebody else and on data that is locked; taken back only by the author and only in the first 15 minutes.
 * The tests share one database and are not rolled back, so every test uses its own users.
 */
@SpringBootTest
@Testcontainers
@Import(Bench.class)
class CommentPagesTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private Bench bench;

    @Autowired
    private CommentRepository repository;

    @Autowired
    private CommentThread thread;

    @Autowired
    private VelocitySeriesService velocitySeriesService;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void shouldShowCommentsOfALoadOldestFirst() throws Exception {
        Bench.Setup setup = bench.setup("comment-user");
        Load load = bench.load(setup, "42.5");
        String url = "/loads/" + load.getId();

        mvc.perform(get(url + "/edit").with(user("comment-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Kommentare")))
                .andExpect(content().string(containsString("Noch keine.")))
                .andExpect(content().string(containsString("action=\"" + url + "/comments\"")));
        mvc.perform(post(url + "/comments").with(user("comment-user")).with(csrf()).param("text", "  erste Leiter\nStufe 3  "))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl(url + "/edit#comments"));
        mvc.perform(post(url + "/comments").with(user("comment-user")).with(csrf()).param("text", "zweite Leiter"))
                .andExpect(status().is3xxRedirection());

        List<CommentThread.Entry> comments = thread.of(CommentThread.Target.LOAD, load.getId());
        assertThat(comments).extracting(CommentThread.Entry::text).containsExactly("erste Leiter\nStufe 3", "zweite Leiter");
        assertThat(comments).extracting(CommentThread.Entry::authorName).containsOnly("comment-user");
        String page = mvc.perform(get(url + "/edit").with(user("comment-user")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(">comment-user</strong>")))
                .andExpect(content().string(containsString("zurücknehmen")))
                .andReturn().getResponse().getContentAsString();
        assertThat(page.indexOf("erste Leiter")).isLessThan(page.indexOf("zweite Leiter"));
    }

    @Test
    void shouldRefuseEmptyCommentsAndUnknownTargets() throws Exception {
        Bench.Setup setup = bench.setup("empty-comment-user");
        Load load = bench.load(setup, "42.5");

        mvc.perform(post("/loads/" + load.getId() + "/comments").with(user("empty-comment-user")).with(csrf())
                        .param("text", "   "))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("commentError", "Bitte einen Text eingeben."));
        assertThat(thread.of(CommentThread.Target.LOAD, load.getId())).isEmpty();
        mvc.perform(post("/loads/" + UUID.randomUUID() + "/comments").with(user("empty-comment-user")).with(csrf())
                        .param("text", "nowhere"))
                .andExpect(status().isNotFound());
        mvc.perform(post("/rifles/" + setup.rifle() + "/comments").with(user("empty-comment-user")).with(csrf())
                        .param("text", "no comments on rifles"))
                .andExpect(status().isNotFound());
    }

    @Test
    void shouldLetEditorsCommentOnLockedDataOfOthersButNotViewers() throws Exception {
        Bench.Setup owner = bench.setup("commented-owner");
        Load load = bench.load(owner, "42.5");
        CartridgeBatch batch = bench.batch(owner, load, LocalDate.of(2026, 11, 1));
        VelocitySeries series = new VelocitySeries();
        series.setOwner(owner.owner());
        series.setLoad(load.getId());
        series.setRifle(owner.rifle());
        series.setCartridgeBatch(batch.getId());
        series.setMeasuredOn(LocalDate.of(2026, 11, 4));
        series = velocitySeriesService.save(series, List.of(new BigDecimal("812.4")));
        bench.register("commenting-editor");
        bench.register("commenting-viewer");

        // the batch has a series, so it is locked; comments are still welcome
        mvc.perform(post("/cartridge-batches/" + batch.getId() + "/comments").with(user("commenting-editor")).with(csrf())
                        .param("text", "Zündhütchen leicht abgeflacht"))
                .andExpect(status().is3xxRedirection());
        mvc.perform(post("/velocity-series/" + series.getId() + "/comments").with(user("commenting-editor")).with(csrf())
                        .param("text", "leichter Wind"))
                .andExpect(status().is3xxRedirection());
        mvc.perform(post("/cartridge-batches/" + batch.getId() + "/comments").with(viewer("commenting-viewer")).with(csrf())
                        .param("text", "not allowed"))
                .andExpect(status().isForbidden());

        assertThat(thread.of(CommentThread.Target.CARTRIDGE_BATCH, batch.getId()))
                .extracting(CommentThread.Entry::authorName).containsExactly("commenting-editor");
        mvc.perform(get("/cartridge-batches/" + batch.getId() + "/edit").with(viewer("commenting-viewer")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Zündhütchen leicht abgeflacht")))
                .andExpect(content().string(not(containsString("Neuer Kommentar"))))
                .andExpect(content().string(not(containsString("zurücknehmen"))));
        mvc.perform(get("/velocity-series/" + series.getId() + "/edit").with(user("commented-owner")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("leichter Wind")));
    }

    @Test
    void shouldLetOnlyTheAuthorTakeACommentBackAndOnlyAtFirst() throws Exception {
        Bench.Setup setup = bench.setup("take-back-user");
        bench.register("take-back-stranger");
        Load load = bench.load(setup, "42.5");
        Comment fresh = comment(setup.owner(), load.getId(), Instant.now());
        Comment old = comment(setup.owner(), load.getId(), Instant.now().minus(Duration.ofMinutes(16)));

        mvc.perform(post("/comments/" + fresh.getId() + "/delete").with(user("take-back-stranger")).with(csrf()))
                .andExpect(status().isForbidden());
        mvc.perform(post("/comments/" + old.getId() + "/delete").with(user("take-back-user")).with(csrf()))
                .andExpect(status().isForbidden());
        mvc.perform(post("/comments/" + fresh.getId() + "/delete").with(user("take-back-user")).with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/loads/" + load.getId() + "/edit#comments"));

        assertThat(thread.of(CommentThread.Target.LOAD, load.getId())).extracting(CommentThread.Entry::id)
                .containsExactly(old.getId());
    }

    private Comment comment(UUID author, UUID load, Instant createdAt) {
        Comment comment = new Comment();
        comment.setAuthor(author);
        comment.setCreatedAt(createdAt);
        comment.setText("written " + createdAt);
        comment.setLoad(load);
        return repository.save(comment);
    }
}
