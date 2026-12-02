package de.tho.reloading.repository;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** The comments on one load, cartridge batch or velocity series, oldest first, with the names of their authors. */
@Repository
public class CommentThread {

    /** What can be commented on: its table, which is also the column of the comment, and its path in the web. */
    public enum Target {
        LOAD("load", "loads"),
        CARTRIDGE_BATCH("cartridge_batch", "cartridge-batches"),
        VELOCITY_SERIES("velocity_series", "velocity-series"),
        LADDER("ladder", "ladders");

        private final String table;
        private final String path;

        Target(String table, String path) {
            this.table = table;
            this.path = path;
        }

        public String table() {
            return table;
        }

        public String path() {
            return path;
        }

        /** e.g. "cartridge-batches"; null for anything else. */
        public static Target of(String path) {
            return Arrays.stream(values()).filter(target -> target.path.equals(path)).findFirst().orElse(null);
        }
    }

    public record Entry(UUID id, UUID author, String authorName, Instant createdAt, String text) {
    }

    private final JdbcClient jdbc;

    public CommentThread(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<Entry> of(Target target, UUID id) {
        // the column comes from the enum, never from a request
        return jdbc.sql("""
                        SELECT comment.id, comment.author, comment.created_at, comment.text,
                               coalesce(nullif(concat_ws(' ', nullif(btrim(app_user.first_name), ''),
                                                              nullif(btrim(app_user.last_name), '')), ''),
                                        app_user.username) AS author_name
                          FROM comment JOIN app_user ON app_user.id = comment.author
                         WHERE comment.%s = :id
                         ORDER BY comment.created_at, comment.id
                        """.formatted(target.table()))
                .param("id", id)
                .query((row, number) -> new Entry(row.getObject("id", UUID.class), row.getObject("author", UUID.class),
                        row.getString("author_name"), row.getTimestamp("created_at").toInstant(), row.getString("text")))
                .list();
    }

    /** Whether there is a load, cartridge batch, velocity series or ladder with this id, whoever it belongs to. */
    public boolean exists(Target target, UUID id) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM %s WHERE id = :id)".formatted(target.table().toLowerCase(Locale.ROOT)))
                .param("id", id)
                .query(Boolean.class)
                .single();
    }
}
