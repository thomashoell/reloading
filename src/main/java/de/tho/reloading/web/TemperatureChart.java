package de.tho.reloading.web;

import de.tho.reloading.repository.StatisticsRepository;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A scatter plot of mean velocity over ambient temperature, one point per velocity series: everything a template
 * needs to draw it as an SVG, already in pixels. With at least two different temperatures it comes with a
 * straight line through the points and its slope: how much the velocity changes per degree. The line itself is
 * calculated by the database, see {@link StatisticsRepository#trend}; here it is only drawn.
 * <p>
 * The drawing area is {@code width} x {@code height}; the plot sits inside the margins {@code left},
 * {@code right}, {@code top} and {@code bottom}.
 *
 * @param slope e.g. "+0.42 m/s je °C"; null without a trend line
 * @param trend null if all points have the same temperature
 */
public record TemperatureChart(int width, int height, int left, int right, int top, int bottom,
                               List<Tick> xTicks, List<Tick> yTicks, List<Point> points, Line trend, String slope) {

    /** What is measured: a temperature in degrees Celsius, a velocity in meters per second, and what to call it. */
    public record Sample(BigDecimal temperature, BigDecimal velocity, String label) {
    }

    /** A grid line or axis label at this pixel position of its axis. */
    public record Tick(double position, String label) {
    }

    public record Point(double x, double y, String label) {
    }

    public record Line(double x1, double y1, double x2, double y2) {
    }

    private static final int WIDTH = 640;
    private static final int HEIGHT = 320;
    private static final int LEFT = 60;
    private static final int RIGHT = 20;
    private static final int TOP = 16;
    private static final int BOTTOM = 44;
    private static final int TICKS_WANTED = 5;

    /**
     * @param trend the straight line through the samples, calculated by the database; null if there is none
     * @return null for fewer than two samples: one point is no chart
     */
    public static TemperatureChart of(List<Sample> samples, StatisticsRepository.Trend trend) {
        if (samples.size() < 2) {
            return null;
        }
        double[] temperatures = samples.stream().mapToDouble(sample -> sample.temperature().doubleValue()).toArray();
        double[] velocities = samples.stream().mapToDouble(sample -> sample.velocity().doubleValue()).toArray();
        Scale x = Scale.of(temperatures, LEFT, WIDTH - RIGHT);
        // pixel rows grow downwards
        Scale y = Scale.of(velocities, HEIGHT - BOTTOM, TOP);

        List<Point> points = new ArrayList<>();
        for (Sample sample : samples) {
            points.add(new Point(x.pixel(sample.temperature().doubleValue()), y.pixel(sample.velocity().doubleValue()),
                    sample.label()));
        }

        Line line = null;
        String slope = null;
        if (trend != null) {
            double from = min(temperatures);
            double to = max(temperatures);
            line = new Line(
                    x.pixel(from), y.pixel(trend.meanVelocity() + trend.slope() * (from - trend.meanTemperature())),
                    x.pixel(to), y.pixel(trend.meanVelocity() + trend.slope() * (to - trend.meanTemperature())));
            slope = String.format(Locale.ROOT, "%+.2f m/s je °C", trend.slope());
        }
        return new TemperatureChart(WIDTH, HEIGHT, LEFT, RIGHT, TOP, BOTTOM, x.ticks(), y.ticks(), List.copyOf(points),
                line, slope);
    }

    /** Maps values to pixels; the range is widened to round numbers, which are the ticks. */
    private record Scale(double from, double to, double step, double pixelFrom, double pixelTo) {

        static Scale of(double[] values, double pixelFrom, double pixelTo) {
            double low = min(values);
            double high = max(values);
            if (high - low < 1e-9) {
                // all the same: make room around it
                low -= 1;
                high += 1;
            }
            double step = niceStep((high - low) / TICKS_WANTED);
            return new Scale(Math.floor(low / step) * step, Math.ceil(high / step) * step, step, pixelFrom, pixelTo);
        }

        /** 1, 2 or 5 times a power of ten, at least as big as the raw step. */
        private static double niceStep(double raw) {
            double power = Math.pow(10, Math.floor(Math.log10(raw)));
            double fraction = raw / power;
            return (fraction <= 1 ? 1 : fraction <= 2 ? 2 : fraction <= 5 ? 5 : 10) * power;
        }

        double pixel(double value) {
            return round(pixelFrom + (value - from) / (to - from) * (pixelTo - pixelFrom));
        }

        List<Tick> ticks() {
            List<Tick> ticks = new ArrayList<>();
            int count = (int) Math.round((to - from) / step);
            for (int i = 0; i <= count; i++) {
                double value = from + i * step;
                ticks.add(new Tick(pixel(value), label(value)));
            }
            return List.copyOf(ticks);
        }

        /** As few decimal places as the step needs: 860, 862.5 or 0.25. */
        private String label(double value) {
            int decimals = (int) Math.max(0, Math.ceil(-Math.log10(step) - 1e-9));
            BigDecimal rounded = BigDecimal.valueOf(value).setScale(Math.min(decimals, 4), RoundingMode.HALF_UP);
            // no "-0"
            return rounded.signum() == 0 ? "0" : rounded.toPlainString();
        }
    }

    private static double round(double pixel) {
        return Math.round(pixel * 10) / 10.0;
    }

    private static double min(double[] values) {
        double min = values[0];
        for (double value : values) {
            min = Math.min(min, value);
        }
        return min;
    }

    private static double max(double[] values) {
        double max = values[0];
        for (double value : values) {
            max = Math.max(max, value);
        }
        return max;
    }
}
