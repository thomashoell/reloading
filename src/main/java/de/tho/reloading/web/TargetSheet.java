package de.tho.reloading.web;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The geometry of a sighting-in target (Anschussscheibe) to print on A4: a grid in the clicks of the scope, a
 * target to aim at, and for a ladder one small target per step. All measures are millimeters on the paper, in a
 * box of {@value #WIDTH} x {@value #HEIGHT} (A4 without the margins of the printer); templates/targets/sheet.html
 * draws them as SVG.
 * <p>
 * The grid: one cell is one click at the distance the target stands at, so it grows with the distance (1/10 MIL is
 * 10 mm at 100 m and 20 mm at 200 m). Beyond 100 m dashed lines in between keep the width a click has at 100 m, to
 * measure a group with. The target grows with the distance as well, as far as it still fits the sheet, so it looks
 * about the same in the scope at any distance.
 */
public final class TargetSheet {

    public static final double WIDTH = 194;
    public static final double HEIGHT = 281;
    // the grid, and where the target sits in it
    static final double LEFT = 14;
    static final double RIGHT = 190;
    static final double TOP = 16;
    static final double BOTTOM = 252;
    static final double CENTER_X = 102;
    static final double CENTER_Y = 119;
    /** Where the box with the fields begins: nothing to aim at reaches below. */
    static final double BOX_TOP = 205;
    // how far the targets grow with the distance: the ring of the big one still fits between top and box
    private static final double MAX_SCALE = 1.6;
    private static final double MAX_SMALL_SCALE = 1.2;
    /** The point of impact 4 cm above the point of aim at 100 m: sighted in for the "günstigste Einschießentfernung". */
    private static final double GEE = 40;

    /** What a click of the scope is. */
    public enum Raster {
        MIL("1/10 MIL", 10.0),
        // a minute of angle is 29.089 mm at 100 m
        MOA("1/4 MOA", 29.0888 / 4);

        private final String label;
        private final double millimeters;

        Raster(String label, double millimeters) {
            this.label = label;
            this.millimeters = millimeters;
        }

        public String getLabel() {
            return label;
        }

        /** What a click moves the point of impact at 100 m, in millimeters. */
        public double at100() {
            return millimeters;
        }
    }

    /** @param kind grid (a click), sub (the width of a click at 100 m), axis (through the point of aim), gee */
    public record Line(double x1, double y1, double x2, double y2, String kind) {
    }

    /** @param kind band (a diamond with a hole, filled) */
    public record Path(String d, String kind) {
    }

    /** @param kind dot (filled) or ring */
    public record Circle(double cx, double cy, double r, String kind) {
    }

    /**
     * @param kind left, bottom (the clicks at the edge of the grid), top (the same in centimeters), unit (what the
     *             numbers at the top are), axisx, axisy (what the axes count, axisy is turned), note (in the grid),
     *             step (above a small target)
     */
    public record Label(double x, double y, String text, String kind) {
    }

    /** One sheet. */
    public record Page(List<Line> lines, List<Path> paths, List<Circle> circles, List<Label> labels) {
    }

    private TargetSheet() {
    }

    /** The distances a target can be made for, in meters. */
    public static List<Integer> distances() {
        return List.of(100, 200, 300, 400, 500, 600, 700, 800, 900, 1000);
    }

    /** 100 for anything that is no distance of {@link #distances}. */
    public static int distance(Integer asked) {
        return asked != null && distances().contains(asked) ? asked : 100;
    }

    /** "1 Kästchen = 1 Klick (1/10 MIL) = 20 mm auf 200 m". */
    public static String legend(Raster raster, int distance) {
        return "1 Kästchen = 1 Klick (" + raster.getLabel() + ") = " + number(raster.at100() * distance / 100)
                + " mm auf " + distance + " m";
    }

    /** What the dashed lines are; null at 100 m, where there are none. */
    public static String subLegend(Raster raster, int distance) {
        return distance <= 100 ? null
                : "Gestrichelt: " + number(raster.at100()) + " mm, die Breite eines Klicks auf 100 m";
    }

    /**
     * The target to sight in with: a diamond in a ring. At 100 m two small diamonds above it for further groups,
     * and the line 4 cm high; beyond, where all is larger, only the one in the middle.
     */
    public static Page single(Raster raster, int distance) {
        Builder page = new Builder(raster, distance, CENTER_X, CENTER_Y);
        page.grid(true);
        double scale = Math.min(distance / 100.0, MAX_SCALE);
        page.lines.add(new Line(LEFT, CENTER_Y, RIGHT, CENTER_Y, "axis"));
        page.circles.add(new Circle(CENTER_X, CENTER_Y, 50 * scale, "ring"));
        page.diamond(CENTER_X, CENTER_Y, 40 * scale, 31 * scale, 12 * scale);
        if (distance == 100) {
            page.diamond(CENTER_X - 50, CENTER_Y - 75, 25, 18, 7);
            page.diamond(CENTER_X + 50, CENTER_Y - 75, 25, 18, 7);
            page.lines.add(new Line(LEFT, CENTER_Y - GEE, RIGHT, CENTER_Y - GEE, "gee"));
            page.labels.add(new Label(RIGHT - 1.5, CENTER_Y - GEE - 1.2, "GEE: 4 cm hoch auf 100 m", "note"));
        }
        return page.build();
    }

    /**
     * Targets for the steps of a ladder: a small diamond for each, named by its step, as many on a sheet as fit
     * without the groups getting into each other's way; the rest on further sheets.
     *
     * @param steps what to write above each target, e.g. "Stufe 3 · 42.5 gr"
     */
    public static List<Page> ladder(Raster raster, int distance, List<String> steps) {
        double click = raster.at100() * distance / 100;
        double scale = Math.min(distance / 100.0, MAX_SMALL_SCALE);
        double half = 25 * scale;
        // room for a target, its name and a group that strays; in whole clicks, so every target sits on a crossing
        double width = cell(80 * scale, 2 * half + 10, click);
        double height = cell(60 * scale, 2 * half + 9, click);
        int columns = Math.max(1, (int) ((RIGHT - LEFT) / width));
        int rows = Math.max(1, (int) ((BOX_TOP - TOP) / height));
        double firstX = (LEFT + RIGHT) / 2 - (columns - 1) * width / 2;
        double firstY = TOP + (BOX_TOP - TOP - rows * height) / 2 + height / 2 + 2;

        List<Page> pages = new ArrayList<>();
        for (int from = 0; from < steps.size(); from += columns * rows) {
            Builder page = new Builder(raster, distance, firstX, firstY);
            // no numbers at the edge: they would count from the first target only
            page.grid(false);
            for (int i = from; i < Math.min(steps.size(), from + columns * rows); i++) {
                double x = firstX + (i - from) % columns * width;
                double y = firstY + (i - from) / columns * height;
                page.diamond(x, y, half, 18 * scale, 7 * scale);
                page.labels.add(new Label(x, y - half - 1.5, steps.get(i), "step"));
            }
            pages.add(page.build());
        }
        return pages;
    }

    /** The size of a cell: about what is wished for, at least what is needed, in whole clicks. */
    private static double cell(double wished, double needed, double click) {
        long clicks = Math.max(Math.round(wished / click), (long) Math.ceil(needed / click));
        return Math.max(1, clicks) * click;
    }

    /** A measure for a text: at most two decimals, none that say nothing. */
    static String number(double value) {
        String text = String.format(Locale.ROOT, "%.2f", value);
        return text.contains(".") ? text.replaceAll("0+$", "").replaceAll("\\.$", "") : text;
    }

    /** Millimeters as centimeters with one decimal, without one that says nothing: "2", "0.7". */
    private static String centimeters(double millimeters) {
        String text = String.format(Locale.ROOT, "%.1f", millimeters / 10);
        return text.endsWith(".0") ? text.substring(0, text.length() - 2) : text;
    }

    private static double round(double value) {
        return Math.round(value * 1000) / 1000.0;
    }

    private static final class Builder {

        private final Raster raster;
        private final int distance;
        // a crossing of the grid: the point of aim, or the first of several
        private final double originX;
        private final double originY;
        private final List<Line> lines = new ArrayList<>();
        private final List<Path> paths = new ArrayList<>();
        private final List<Circle> circles = new ArrayList<>();
        private final List<Label> labels = new ArrayList<>();

        private Builder(Raster raster, int distance, double originX, double originY) {
            this.raster = raster;
            this.distance = distance;
            this.originX = originX;
            this.originY = originY;
        }

        /**
         * The lines of the clicks, and the dashed ones in between.
         *
         * @param numbered with the number of each click at the edge, counted from the point of aim
         */
        private void grid(boolean numbered) {
            double fine = raster.at100();
            int parts = distance / 100;
            if (numbered) {
                String click = "Klicks (" + raster.getLabel() + ") · 1 Klick = " + number(fine * parts) + " mm";
                labels.add(new Label((LEFT + RIGHT) / 2, BOTTOM + 7.2, click + " · seitlich", "axisx"));
                labels.add(new Label(LEFT - 9.5, (TOP + BOTTOM) / 2, click + " · Höhe", "axisy"));
                // above the numbers it names, out of the way of the first of them
                labels.add(new Label(LEFT, TOP - 4.4, "Zentimeter auf dem Papier:", "unit"));
            }
            for (int i = (int) Math.ceil((LEFT - originX) / fine); originX + i * fine <= RIGHT + 0.001; i++) {
                double x = round(originX + i * fine);
                boolean click = i % parts == 0;
                lines.add(new Line(x, TOP, x, BOTTOM, click ? "grid" : "sub"));
                if (click && numbered) {
                    labels.add(new Label(x, BOTTOM + 3.4, String.valueOf(Math.abs(i / parts)), "bottom"));
                    // the same on the paper, so the cells can be checked with a ruler
                    labels.add(new Label(x, TOP - 1.2, centimeters(Math.abs(i) * fine), "top"));
                }
            }
            for (int i = (int) Math.ceil((TOP - originY) / fine); originY + i * fine <= BOTTOM + 0.001; i++) {
                double y = round(originY + i * fine);
                boolean click = i % parts == 0;
                lines.add(new Line(LEFT, y, RIGHT, y, click ? "grid" : "sub"));
                if (click && numbered) {
                    // up is plus, as the scope is turned
                    int clicks = -i / parts;
                    labels.add(new Label(LEFT - 1.5, y + 0.9, clicks > 0 ? "+" + clicks : String.valueOf(clicks), "left"));
                }
            }
        }

        /**
         * A diamond standing on its tip, as a band with the grid showing through its middle, and a dot to aim at.
         *
         * @param outer from the middle to a tip of the band
         * @param inner from the middle to a tip of the hole
         */
        private void diamond(double x, double y, double outer, double inner, double dot) {
            paths.add(new Path(rhombus(x, y, outer) + " " + rhombus(x, y, inner), "band"));
            circles.add(new Circle(round(x), round(y), round(dot), "dot"));
        }

        private static String rhombus(double x, double y, double half) {
            return "M" + round(x) + " " + round(y - half) + " L" + round(x + half) + " " + round(y)
                    + " L" + round(x) + " " + round(y + half) + " L" + round(x - half) + " " + round(y) + " Z";
        }

        private Page build() {
            return new Page(List.copyOf(lines), List.copyOf(paths), List.copyOf(circles), List.copyOf(labels));
        }
    }
}
