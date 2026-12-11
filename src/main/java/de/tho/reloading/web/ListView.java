package de.tho.reloading.web;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/**
 * What a table of entries shows, built by the controllers and drawn by fragments/list.html: the lists of the user
 * data and what an entry is made of or used in. Every list looks and works the same: actions as icons in the
 * first column, a value with an optional second line below it, links, badges.
 * <p>
 * Which actions a viewer gets is decided on the page, from what {@link Access#describe} put into the model
 * (canEdit, admin, foreignRows), see {@link Show}.
 */
public final class ListView {

    private ListView() {
    }

    /**
     * A column.
     *
     * @param title the explanation of an abbreviated label, shown as its tooltip; null for none
     * @param end   right-aligned, for numbers and measures
     */
    public record Column(String label, String title, boolean end) {

        public static Column of(String label) {
            return new Column(label, null, false);
        }

        /** Right-aligned, for numbers and measures. */
        public static Column end(String label) {
            return new Column(label, null, true);
        }

        /** An abbreviation, right-aligned, with its explanation as tooltip: "SD". */
        public static Column abbreviation(String label, String title) {
            return new Column(label, title, true);
        }
    }

    public static List<Column> columns(Column... columns) {
        return List.of(columns);
    }

    /** Who gets an action. */
    public enum Show {
        // everybody who may look at the list
        ALWAYS,
        // who may change the entry: its owner, or an administrator
        EDITABLE,
        // its owner only, e.g. to make something new of it that belongs to the one who makes it
        OWN
    }

    /**
     * An action of a row, as an icon button with a tooltip.
     *
     * @param icon    the name of a fragment in fragments/icons.html; null for "open", which is edit or view
     *                depending on what the viewer may do
     * @param title   the tooltip; for "open" it is "Bearbeiten" or "Ansehen"
     * @param label   what a screen reader says; for "open" what is opened, "bearbeiten"/"ansehen" is added
     * @param post    a form that sends a POST to href instead of a link
     * @param variant   the Bootstrap colour of the button: primary, secondary, danger
     * @param newWindow opens in a new window, e.g. a slip to print: the list stays where it is
     * @param returning leads to a form that comes back to this list when it is done: the address of the list is
     *                  sent along as "from", see {@link Origin}
     */
    public record Action(String icon, String href, String title, String label, boolean post, String variant,
                         Show show, boolean newWindow, boolean returning) {

        /** Opens the entry: to edit it for who may, else to look at it. */
        public static Action open(String href, String what) {
            return new Action(null, href, null, what, false, "primary", Show.ALWAYS, false, false);
        }

        /** A link that everybody gets. */
        public static Action link(String icon, String href, String title, String label) {
            return new Action(icon, href, title, label, false, "secondary", Show.ALWAYS, false, false);
        }

        /** A link for the owner of the entry only. */
        public static Action own(String icon, String href, String title, String label) {
            return new Action(icon, href, title, label, false, "secondary", Show.OWN, false, false);
        }

        /** Sends a POST to the link instead of following it. */
        public Action asPost() {
            return new Action(icon, href, title, label, true, variant, show, newWindow, returning);
        }

        /** Opens in a new window, so the list stays where it is. */
        public Action inNewWindow() {
            return new Action(icon, href, title, label, post, variant, show, true, returning);
        }

        /** The form it leads to comes back to this list when it is done. */
        public Action comingBack() {
            return new Action(icon, href, title, label, post, variant, show, newWindow, true);
        }
    }

    /**
     * A cell. Without a second line, link, badge or lines it is drawn as plain text.
     *
     * @param text   the value; null for none, e.g. a cell with a badge only
     * @param sub    a second line in small, muted type; null for none
     * @param href   makes the value a link; null for none
     * @param code   the value is a short code ("P-4MT9X") and is set as one
     * @param badge  a badge after the value, e.g. "verladen"; null for none
     * @param tone   the Bootstrap colour of the badge: secondary, success, warning
     * @param muted  the value is shown muted, e.g. "ohne" for a lot without number
     * @param end    right-aligned, for numbers and measures
     * @param nowrap never broken, e.g. a date or a measure
     * @param wrap   may break although cells don't, e.g. a long recipe
     * @param lines  more values, one per line, e.g. the bullets of a seating stem; empty for none
     */
    public record Cell(String text, String sub, String href, boolean code, String badge, String tone, boolean muted,
                       boolean end, boolean nowrap, boolean wrap, List<String> lines) {

        public static Cell of(Object text) {
            return new Cell(text == null ? null : text.toString(), null, null, false, null, null, false, false,
                    false, false, List.of());
        }

        /** A short code like "P-4MT9X". */
        public static Cell code(String code) {
            return of(code).asCode();
        }

        /** A cell with a badge only. */
        public static Cell badge(String badge, String tone) {
            return of(null).withBadge(badge, tone);
        }

        /** One value per line; muted text if there are none. */
        public static Cell lines(List<String> lines, String none) {
            return lines.isEmpty() ? of(none).asMuted()
                    : new Cell(null, null, null, false, null, null, false, false, false, false, List.copyOf(lines));
        }

        /** A second line below the value; nothing for null or blank. */
        public Cell sub(String sub) {
            return new Cell(text, sub == null || sub.isBlank() ? null : sub, href, code, badge, tone, muted, end,
                    nowrap, wrap, lines);
        }

        public Cell link(String href) {
            return new Cell(text, sub, href, code, badge, tone, muted, end, nowrap, wrap, lines);
        }

        public Cell asCode() {
            return new Cell(text, sub, href, true, badge, tone, muted, end, nowrap, wrap, lines);
        }

        /** A badge after the value; nothing for null. */
        public Cell withBadge(String badge, String tone) {
            return new Cell(text, sub, href, code, badge, tone, muted, end, nowrap, wrap, lines);
        }

        public Cell asMuted() {
            return new Cell(text, sub, href, code, badge, tone, true, end, nowrap, wrap, lines);
        }

        /** Right-aligned and never broken: a number or measure. */
        public Cell number() {
            return new Cell(text, sub, href, code, badge, tone, muted, true, true, wrap, lines);
        }

        /** Never broken, e.g. a date. */
        public Cell keepTogether() {
            return new Cell(text, sub, href, code, badge, tone, muted, end, true, wrap, lines);
        }

        /** May break, e.g. a long recipe. */
        public Cell breakable() {
            return new Cell(text, sub, href, code, badge, tone, muted, end, nowrap, true, lines);
        }

        /** Whether it is drawn as plain text in the cell itself. */
        public boolean isPlain() {
            return sub == null && href == null && !code && badge == null && !muted && lines.isEmpty();
        }

        /** The classes of the cell; null for none, so the page leaves the attribute out. */
        public String cssClass() {
            List<String> classes = new ArrayList<>();
            if (end) {
                classes.add("text-end");
            }
            if (nowrap) {
                classes.add("text-nowrap");
            }
            if (wrap) {
                classes.add("lb-wrap");
            }
            return classes.isEmpty() ? null : String.join(" ", classes);
        }
    }

    /** A row: its id (for the owner of the entry, see {@link Access#describe}), its actions and its cells. */
    public record Row(UUID id, List<Action> actions, List<Cell> cells) {

        public static Row of(UUID id, List<Action> actions, Cell... cells) {
            return new Row(id, List.copyOf(actions), Arrays.asList(cells));
        }

        /** For columns that are there or not, e.g. depending on a tab. */
        public static Row of(UUID id, List<Action> actions, List<Cell> cells) {
            return new Row(id, List.copyOf(actions), List.copyOf(cells));
        }
    }
}
