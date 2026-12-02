package de.tho.reloading.utility;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAccessor;

/**
 * Dates in the format of the user of the current request, see {@link DateFormat}. The request sets it before
 * the controller runs and removes it afterwards (DateFormatInterceptor); outside of a request, e.g. in a test of a
 * service, it is {@link DateFormat#GERMAN}.
 * <p>
 * Controllers keep a constant like {@code DATE} and call {@code DATE.format(day)} as with a DateTimeFormatter.
 */
public final class DateFormats {

    /** Formats a date or time; like the method of DateTimeFormatter. */
    @FunctionalInterface
    public interface Formatter {
        String format(TemporalAccessor value);
    }

    private static final ThreadLocal<DateFormat> CURRENT = new ThreadLocal<>();

    /** A day: "31.12.2026". */
    public static final Formatter DATE = value -> current().formatter().format(value);

    private DateFormats() {
    }

    /** A moment in this zone: "31.12.2026 18:30". */
    public static Formatter dateTime(ZoneId zone) {
        return value -> DateTimeFormatter.ofPattern(current().getPattern() + " HH:mm").withZone(zone).format(value);
    }

    public static DateFormat current() {
        DateFormat format = CURRENT.get();
        return format != null ? format : DateFormat.GERMAN;
    }

    public static void set(DateFormat format) {
        CURRENT.set(format);
    }

    public static void clear() {
        CURRENT.remove();
    }
}
