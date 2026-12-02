package de.tho.reloading.web;

import de.tho.reloading.entity.AppUser;
import de.tho.reloading.utility.DateFormats;
import de.tho.reloading.repository.CommentThread;
import org.springframework.stereotype.Component;
import org.springframework.ui.Model;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

/** Puts the comments on a load, cartridge batch or velocity series into the model of its page. */
@Component
public class Comments {

    /** Times are shown as they are in Germany, whatever zone the server runs in. */
    static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    private static final DateFormats.Formatter WHEN = DateFormats.dateTime(ZONE);

    /**
     * @param deletable whether the viewer may still take it back
     */
    public record Row(UUID id, String author, String when, String timestamp, String text, boolean deletable) {
    }

    private final CommentThread thread;

    public Comments(CommentThread thread) {
        this.thread = thread;
    }

    /** For fragments/comments.html: the comments and where a new one is sent. */
    public void describe(Model model, CommentThread.Target target, UUID id, AppUser viewer) {
        Instant now = Instant.now();
        model.addAttribute("comments", thread.of(target, id).stream()
                .map(entry -> new Row(entry.id(), entry.authorName(), WHEN.format(entry.createdAt()),
                        entry.createdAt().toString(), entry.text(),
                        CommentController.mayTakeBack(entry.author(), entry.createdAt(), viewer.getId(), now)))
                .toList());
        model.addAttribute("commentAction", "/" + target.path() + "/" + id + "/comments");
    }
}
