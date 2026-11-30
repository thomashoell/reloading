package de.tho.reloading.web;

import de.tho.reloading.entity.Comment;
import de.tho.reloading.repository.CommentRepository;
import de.tho.reloading.repository.CommentThread;
import de.tho.reloading.user.CurrentUser;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Comments on loads, cartridge batches and velocity series, shown under them (fragments/comments.html). Any
 * editor may comment on anybody's data, also on data that is locked: a comment changes nothing of what it is
 * about. A comment stays; only its author may take it back, and only within {@link #TAKE_BACK} of writing it.
 */
@Controller
public class CommentController {

    static final Duration TAKE_BACK = Duration.ofMinutes(15);
    static final int MAX_LENGTH = 4000;

    private final CommentRepository repository;
    private final CommentThread thread;
    private final CurrentUser currentUser;
    private final Clock clock;

    public CommentController(CommentRepository repository, CommentThread thread, CurrentUser currentUser) {
        this.repository = repository;
        this.thread = thread;
        this.currentUser = currentUser;
        this.clock = Clock.systemUTC();
    }

    @PostMapping("/{path}/{id}/comments")
    public String add(@PathVariable String path, @PathVariable UUID id, @RequestParam(required = false) String text,
                      RedirectAttributes redirect) {
        CommentThread.Target target = CommentThread.Target.of(path);
        if (target == null || !thread.exists(target, id)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        String stripped = text == null ? "" : text.strip();
        if (stripped.isEmpty()) {
            redirect.addFlashAttribute("commentError", "Bitte einen Text eingeben.");
        } else if (stripped.length() > MAX_LENGTH) {
            redirect.addFlashAttribute("commentError", "Ein Kommentar hat höchstens " + MAX_LENGTH + " Zeichen.");
            redirect.addFlashAttribute("commentText", stripped);
        } else {
            Comment comment = new Comment();
            // the author comes from the login, never from the request
            comment.setAuthor(currentUser.id());
            comment.setCreatedAt(Instant.now(clock));
            comment.setText(stripped);
            switch (target) {
                case LOAD -> comment.setLoad(id);
                case CARTRIDGE_BATCH -> comment.setCartridgeBatch(id);
                case VELOCITY_SERIES -> comment.setVelocitySeries(id);
                case LADDER -> comment.setLadder(id);
            }
            repository.save(comment);
        }
        return "redirect:/" + target.path() + "/" + id + "/edit#comments";
    }

    @PostMapping("/comments/{id}/delete")
    public String delete(@PathVariable UUID id, RedirectAttributes redirect) {
        Comment comment = repository.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (!mayTakeBack(comment.getAuthor(), comment.getCreatedAt(), currentUser.id(), Instant.now(clock))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        repository.delete(comment);
        CommentThread.Target target = comment.getLoad() != null ? CommentThread.Target.LOAD
                : comment.getCartridgeBatch() != null ? CommentThread.Target.CARTRIDGE_BATCH
                : comment.getLadder() != null ? CommentThread.Target.LADDER
                : CommentThread.Target.VELOCITY_SERIES;
        UUID about = comment.getLoad() != null ? comment.getLoad()
                : comment.getCartridgeBatch() != null ? comment.getCartridgeBatch()
                : comment.getLadder() != null ? comment.getLadder() : comment.getVelocitySeries();
        return "redirect:/" + target.path() + "/" + about + "/edit#comments";
    }

    static boolean mayTakeBack(UUID author, Instant createdAt, UUID user, Instant now) {
        return author.equals(user) && !createdAt.plus(TAKE_BACK).isBefore(now);
    }
}
