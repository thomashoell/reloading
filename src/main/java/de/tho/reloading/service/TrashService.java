package de.tho.reloading.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * The trash of every user. Deleting user data only marks it ({@code deleted_at} in {@code <table>_all}); the
 * views the application reads ({@code <table>}) leave it out from then on. From the trash it is restored, or
 * deleted for good, by hand or {@link #KEEP} after it was deleted.
 * <p>
 * What belongs together follows from the foreign keys of the database, read once: what a row takes with it when
 * it is deleted for good (ON DELETE CASCADE, e.g. the steps of a ladder) goes to the trash and comes back with it.
 * A row that something else still uses (any other foreign key) can't go to the trash, as before it could not be
 * deleted; only rows that are not in the trash count as users.
 */
@Slf4j
@Service
public class TrashService {

    /** How long deleted data stays in the trash. */
    public static final Duration KEEP = Duration.ofDays(30);

    /** The user data that goes to the trash. */
    public enum Kind {
        RIFLE("rifle", "Waffe", "/rifles"),
        DIE("die", "Matrize", "/dies"),
        DIE_PART("die_part", "Matrizenteil", "/die-parts"),
        SEATING_STEM("seating_stem", "Setzstempel", "/seating-stems"),
        CASING_LOT("casing_lot", "Hülsen-Los", "/casing-lots"),
        BULLET_LOT("bullet_lot", "Geschoss-Los", "/bullet-lots"),
        POWDER_LOT("powder_lot", "Pulver-Los", "/powder-lots"),
        PRIMER_LOT("primer_lot", "Zündhütchen-Los", "/primer-lots"),
        PROCESSED_CASE("processed_case", "Hülsencharge", "/processed-cases"),
        LOAD("load", "Ladung", "/loads"),
        LADDER("ladder", "Ladeleiter", "/ladders"),
        CARTRIDGE_BATCH("cartridge_batch", "Patronencharge", "/cartridge-batches"),
        VELOCITY_SERIES("velocity_series", "Messreihe", "/velocity-series"),
        LANDS_MEASUREMENT("lands_measurement", "Feldkontakt-Messung", "/lands-measurements"),
        TRICKLER("trickler", "Trickler", "/tricklers");

        private final String table;
        private final String label;
        private final String path;

        Kind(String table, String label, String path) {
            this.table = table;
            this.label = label;
            this.path = path;
        }

        /** The view of what is not deleted, e.g. "load". */
        public String table() {
            return table;
        }

        /** The table with the deleted rows as well, e.g. "load_all". */
        public String all() {
            return table + "_all";
        }

        /** e.g. "Ladung" */
        public String label() {
            return label;
        }

        /** The path of its list, e.g. "/loads". */
        public String path() {
            return path;
        }

        /** The kind whose list has this path, e.g. "/loads"; null if there is none. */
        public static Kind ofPath(String path) {
            return Arrays.stream(values()).filter(kind -> kind.path.equals(path)).findFirst().orElse(null);
        }

        /** The kind of a table or view, "load" or "load_all"; null if it has no trash. */
        static Kind ofTable(String name) {
            String table = name.endsWith("_all") ? name.substring(0, name.length() - 4) : name;
            return Arrays.stream(values()).filter(kind -> kind.table.equals(table)).findFirst().orElse(null);
        }
    }

    /** One row of a kind. */
    public record Ref(Kind kind, UUID id) {

        /** "LOAD:0190..." as sent by the trash page. */
        public static Ref parse(String text) {
            int colon = text.indexOf(':');
            if (colon < 0) {
                throw new IllegalArgumentException("not a reference: " + text);
            }
            return new Ref(Kind.valueOf(text.substring(0, colon)), UUID.fromString(text.substring(colon + 1)));
        }

        @Override
        public String toString() {
            return kind.name() + ":" + id;
        }
    }

    /** What the trash of a user shows: the rows deleted on their own, not those that went with another one. */
    public record Entry(Ref ref, UUID owner, OffsetDateTime deletedAt) {

        /** When it is deleted for good. */
        public OffsetDateTime expires() {
            return deletedAt.plus(KEEP);
        }
    }

    /** What could not be done with a row, and why. */
    public record Failure(Ref ref, String reason) {
    }

    /**
     * Something else still uses the row, or (restoring) it uses something that is in the trash. A
     * {@link DataIntegrityViolationException}, so the pages handle it as they handled the foreign key before.
     */
    public static class Refused extends DataIntegrityViolationException {
        public Refused(String message) {
            super(message);
        }
    }

    /**
     * A foreign key: column of the table child points to the id of parent.
     *
     * @param childKind null for a table without trash, e.g. comment
     * @param cascade   whether the rows of child go when the parent row is deleted for good
     */
    private record Edge(String child, Kind childKind, String column, Kind parent, boolean cascade) {
    }

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private volatile List<Edge> edges;

    public TrashService(JdbcTemplate jdbc, PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    /** The foreign keys to the tables with trash, by their column that points to the id. */
    private List<Edge> edges() {
        if (edges == null) {
            edges = jdbc.query("""
                            SELECT child.relname AS child, a.attname AS child_column, parent.relname AS parent,
                                   c.confdeltype AS action
                              FROM pg_constraint c
                              JOIN pg_class child ON child.oid = c.conrelid
                              JOIN pg_class parent ON parent.oid = c.confrelid
                              JOIN pg_namespace n ON n.oid = parent.relnamespace AND n.nspname = current_schema()
                             CROSS JOIN LATERAL unnest(c.conkey, c.confkey) AS k(child_number, parent_number)
                              JOIN pg_attribute a ON a.attrelid = c.conrelid AND a.attnum = k.child_number
                              JOIN pg_attribute p ON p.attrelid = c.confrelid AND p.attnum = k.parent_number
                             WHERE c.contype = 'f' AND p.attname = 'id'
                            """,
                            (row, number) -> {
                                Kind parent = Kind.ofTable(row.getString("parent"));
                                String child = row.getString("child");
                                Kind childKind = Kind.ofTable(child);
                                return parent == null || !row.getString("parent").endsWith("_all") ? null
                                        : new Edge(childKind == null ? child : childKind.all(), childKind,
                                        row.getString("child_column"), parent, "c".equals(row.getString("action")));
                            })
                    .stream().filter(java.util.Objects::nonNull).toList();
        }
        return edges;
    }

    /**
     * Puts a row of the owner to the trash, with what it takes with it.
     *
     * @throws Refused if something that is not in the trash uses it
     */
    public void discard(Ref ref, UUID owner) {
        transaction.executeWithoutResult(status -> {
            if (!exists(ref, owner, false)) {
                throw new Refused(ref.kind().label() + " gibt es nicht.");
            }
            Set<Ref> group = group(ref, null);
            String user = usedBy(group);
            if (user != null) {
                throw new Refused(ref.kind().label() + " wird noch verwendet (" + user + ").");
            }
            // micro seconds, as the database keeps it: the group is found again by it
            OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
            mark(group, now);
        });
    }

    /**
     * Takes a row of the owner and what went with it out of the trash.
     *
     * @throws Refused if it uses something that is still in the trash
     */
    public void restore(Ref ref, UUID owner) {
        transaction.executeWithoutResult(status -> {
            OffsetDateTime deletedAt = deletedAt(ref, owner);
            if (deletedAt == null) {
                throw new Refused(ref.kind().label() + " ist nicht im Papierkorb.");
            }
            Set<Ref> group = group(ref, deletedAt);
            for (Ref member : group) {
                for (Edge edge : edges()) {
                    if (member.kind() != edge.childKind()) {
                        continue;
                    }
                    UUID parent = jdbc.queryForObject("SELECT " + edge.column() + " FROM " + member.kind().all()
                            + " WHERE id = ?", UUID.class, member.id());
                    if (parent != null && !group.contains(new Ref(edge.parent(), parent))
                            && deletedAt(new Ref(edge.parent(), parent), null) != null) {
                        throw new Refused(ref.kind().label() + " braucht etwas, das selbst im Papierkorb liegt: "
                                + edge.parent().label() + ". Stelle das zuerst wieder her.");
                    }
                }
            }
            mark(group, null);
        });
    }

    /**
     * Deletes a row of the owner in the trash for good, and what went with it.
     *
     * @throws Refused if something else in the trash still uses it
     */
    public void purge(Ref ref, UUID owner) {
        try {
            transaction.executeWithoutResult(status -> {
                if (deletedAt(ref, owner) == null) {
                    throw new Refused(ref.kind().label() + " ist nicht im Papierkorb.");
                }
                jdbc.update("DELETE FROM " + ref.kind().all() + " WHERE id = ?", ref.id());
            });
        } catch (Refused e) {
            throw e;
        } catch (DataIntegrityViolationException e) {
            throw new Refused(ref.kind().label() + " wird noch von etwas im Papierkorb verwendet. "
                    + "Lösche das zuerst endgültig.");
        }
    }

    /** Restores all of them, in whatever order works; returns what could not be restored. */
    public List<Failure> restoreAll(List<Ref> refs, UUID owner) {
        return repeat(refs, ref -> restore(ref, owner));
    }

    /** Deletes all of them for good, in whatever order works; returns what could not be deleted. */
    public List<Failure> purgeAll(List<Ref> refs, UUID owner) {
        return repeat(refs, ref -> purge(ref, owner));
    }

    /**
     * The trash of the owner, newest first.
     *
     * @param owner null for the trash of everybody
     */
    public List<Entry> list(UUID owner) {
        List<Entry> entries = new ArrayList<>();
        for (Kind kind : Kind.values()) {
            // what went with another row shows with that one
            String whole = edges().stream()
                    .filter(edge -> edge.cascade() && edge.childKind() == kind)
                    .map(edge -> " AND NOT EXISTS (SELECT 1 FROM " + edge.parent().all() + " p WHERE p.id = x."
                            + edge.column() + " AND p.deleted_at IS NOT NULL)")
                    .collect(Collectors.joining());
            String sql = "SELECT id, owner, deleted_at FROM " + kind.all() + " x WHERE deleted_at IS NOT NULL"
                    + (owner == null ? "" : " AND owner = ?") + whole;
            Object[] args = owner == null ? new Object[0] : new Object[]{owner};
            entries.addAll(jdbc.query(sql, (row, number) -> new Entry(new Ref(kind, row.getObject("id", UUID.class)),
                    row.getObject("owner", UUID.class), row.getObject("deleted_at", OffsetDateTime.class)), args));
        }
        entries.sort(java.util.Comparator.comparing(Entry::deletedAt).reversed());
        return entries;
    }

    /** The rows that were deleted {@link #KEEP} ago or earlier, deleted for good; at night. */
    @Scheduled(cron = "0 17 3 * * *")
    public void purgeExpired() {
        OffsetDateTime before = OffsetDateTime.now(ZoneOffset.UTC).minus(KEEP);
        Map<UUID, List<Ref>> expired = list(null).stream()
                .filter(entry -> !entry.deletedAt().isAfter(before))
                .collect(Collectors.groupingBy(Entry::owner, Collectors.mapping(Entry::ref, Collectors.toList())));
        expired.forEach((owner, refs) -> {
            List<Failure> failures = purgeAll(refs, owner);
            log.info("Trash of {}: {} deleted for good, {} not", owner, refs.size() - failures.size(), failures.size());
        });
    }

    /** Applies the action to all, again and again while it gets on; one transaction for each. */
    private static List<Failure> repeat(List<Ref> refs, java.util.function.Consumer<Ref> action) {
        Deque<Ref> open = new ArrayDeque<>(new LinkedHashSet<>(refs));
        Map<Ref, String> reasons = new java.util.LinkedHashMap<>();
        boolean progress = true;
        while (!open.isEmpty() && progress) {
            progress = false;
            for (int i = open.size(); i > 0; i--) {
                Ref ref = open.poll();
                try {
                    action.accept(ref);
                    reasons.remove(ref);
                    progress = true;
                } catch (DataIntegrityViolationException e) {
                    reasons.put(ref, e.getMessage());
                    open.add(ref);
                }
            }
        }
        return open.stream().map(ref -> new Failure(ref, reasons.get(ref))).toList();
    }

    /**
     * The row and what goes with it when it is deleted for good, as far as it has a trash.
     *
     * @param deletedAt null for rows that are not deleted, otherwise the rows deleted at that time
     */
    private Set<Ref> group(Ref root, OffsetDateTime deletedAt) {
        Set<Ref> group = new LinkedHashSet<>();
        Deque<Ref> open = new ArrayDeque<>(List.of(root));
        while (!open.isEmpty()) {
            Ref ref = open.poll();
            if (!group.add(ref)) {
                continue;
            }
            for (Edge edge : edges()) {
                if (edge.parent() != ref.kind() || !edge.cascade() || edge.childKind() == null) {
                    continue;
                }
                List<UUID> children = deletedAt == null
                        ? jdbc.queryForList("SELECT id FROM " + edge.child() + " WHERE " + edge.column()
                        + " = ? AND deleted_at IS NULL", UUID.class, ref.id())
                        : jdbc.queryForList("SELECT id FROM " + edge.child() + " WHERE " + edge.column()
                        + " = ? AND deleted_at = ?", UUID.class, ref.id(), deletedAt);
                children.forEach(child -> open.add(new Ref(edge.childKind(), child)));
            }
        }
        return group;
    }

    /** What uses a row of the group and is neither in the group nor in the trash, e.g. "Hülsencharge"; null if nothing. */
    private String usedBy(Set<Ref> group) {
        for (Ref ref : group) {
            for (Edge edge : edges()) {
                if (edge.parent() != ref.kind() || (edge.cascade() && edge.childKind() != null)) {
                    continue;
                }
                if (edge.childKind() == null) {
                    // a table without trash: only what goes with the row is no use of it
                    if (!edge.cascade() && Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM "
                            + edge.child() + " WHERE " + edge.column() + " = ?)", Boolean.class, ref.id()))) {
                        return edge.child();
                    }
                    continue;
                }
                List<UUID> users = jdbc.queryForList("SELECT id FROM " + edge.child() + " WHERE " + edge.column()
                        + " = ? AND deleted_at IS NULL", UUID.class, ref.id());
                if (users.stream().anyMatch(user -> !group.contains(new Ref(edge.childKind(), user)))) {
                    return edge.childKind().label();
                }
            }
        }
        return null;
    }

    private void mark(Set<Ref> group, OffsetDateTime deletedAt) {
        group.forEach(ref -> jdbc.update("UPDATE " + ref.kind().all() + " SET deleted_at = ? WHERE id = ?",
                deletedAt, ref.id()));
    }

    /** Whether the owner has the row, deleted or not. */
    private boolean exists(Ref ref, UUID owner, boolean deleted) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM " + ref.kind().all()
                        + " WHERE id = ? AND owner = ? AND deleted_at IS " + (deleted ? "NOT NULL" : "NULL") + ")",
                Boolean.class, ref.id(), owner));
    }

    /**
     * When the row was deleted; null if it is not in the trash.
     *
     * @param owner null for any owner
     */
    private OffsetDateTime deletedAt(Ref ref, UUID owner) {
        List<OffsetDateTime> found = jdbc.queryForList("SELECT deleted_at FROM " + ref.kind().all()
                        + " WHERE id = ?" + (owner == null ? "" : " AND owner = ?") + " AND deleted_at IS NOT NULL",
                OffsetDateTime.class, owner == null ? new Object[]{ref.id()} : new Object[]{ref.id(), owner});
        return found.isEmpty() ? null : found.getFirst();
    }
}
