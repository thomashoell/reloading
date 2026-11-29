package de.tho.reloading.garmin;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Reads the velocities of the single shots from a CSV file exported by the Garmin ShotView app for a
 * Xero chronograph. Nothing else is read: no bullet weight, no date, and none of the values Garmin derived
 * (average, standard deviation, spread, energy, power factor).
 * <p>
 * The file looks like this, whatever language the app was set to:
 * <pre>
 * Gewehrkugel 165,0 gr
 * #,Tempo (MPS),Δ Durchschnitt (MPS),KE (J),...
 * 1,"864,8","1,3","3.998,4",...
 * 2,"863,6","0,1","3.986,9",...
 * -,,,,,,
 * Ø GESCHWINDIGKEIT,"863,5",,,,,
 * </pre>
 * So: the header is the line that starts with "#", its second column names the unit in brackets, and the shots
 * are the lines below it that start with a number. Numbers come with a decimal comma or a decimal point,
 * depending on the language.
 */
public final class GarminXeroCsv {

    /** More shots than any session has; guards against files that are something else entirely. */
    public static final int MAX_SHOTS = 500;

    private static final BigDecimal METERS_PER_FOOT = new BigDecimal("0.3048");
    // faster than anything fired from a barrel, in m/s
    private static final BigDecimal MAX_VELOCITY = new BigDecimal("3000");

    private GarminXeroCsv() {
    }

    /**
     * @param content the text of the file
     * @return the velocities in meters per second, in the order they were shot; never empty
     * @throws GarminXeroFormatException if the file is not a shot list or holds a value that makes no sense
     */
    public static List<BigDecimal> velocities(String content) throws GarminXeroFormatException {
        if (content == null) {
            throw new GarminXeroFormatException("Die Datei ist leer.");
        }
        // byte order mark and zero width spaces, wherever the export put them
        String[] lines = content.replace("﻿", "").replace("​", "").split("\\R");

        int header = -1;
        for (int i = 0; i < lines.length; i++) {
            List<String> cells = cells(lines[i]);
            if (cells.size() >= 2 && cells.get(0).equals("#")) {
                header = i;
                break;
            }
        }
        if (header < 0) {
            throw new GarminXeroFormatException(
                    "Das ist keine Schussliste eines Garmin Xero: Die Kopfzeile mit „#“ fehlt.");
        }
        boolean feetPerSecond = feetPerSecond(cells(lines[header]).get(1));

        List<BigDecimal> velocities = new ArrayList<>();
        for (int i = header + 1; i < lines.length; i++) {
            List<String> cells = cells(lines[i]);
            // the shots end at the first line that does not start with a shot number
            if (cells.isEmpty() || !cells.get(0).matches("\\d{1,4}")) {
                break;
            }
            if (cells.size() < 2 || cells.get(1).isEmpty()) {
                throw new GarminXeroFormatException("Schuss " + cells.get(0) + " hat keine Geschwindigkeit.");
            }
            BigDecimal velocity = number(cells.get(1), cells.get(0));
            if (feetPerSecond) {
                velocity = velocity.multiply(METERS_PER_FOOT);
            }
            if (velocity.signum() <= 0 || velocity.compareTo(MAX_VELOCITY) > 0) {
                throw new GarminXeroFormatException(
                        "Schuss " + cells.get(0) + " hat eine unmögliche Geschwindigkeit: " + shorten(cells.get(1)));
            }
            if (velocities.size() == MAX_SHOTS) {
                throw new GarminXeroFormatException("Die Datei hat mehr als " + MAX_SHOTS + " Schüsse.");
            }
            velocities.add(plain(velocity.setScale(4, RoundingMode.HALF_UP)));
        }
        if (velocities.isEmpty()) {
            throw new GarminXeroFormatException("Die Datei enthält keine Schüsse.");
        }
        return List.copyOf(velocities);
    }

    /** The unit stands in brackets in the header of the velocity column: "Tempo (MPS)", "Speed (FPS)". */
    private static boolean feetPerSecond(String header) throws GarminXeroFormatException {
        String upper = header.toUpperCase(Locale.ROOT);
        if (upper.contains("(MPS)") || upper.contains("(M/S)")) {
            return false;
        }
        if (upper.contains("(FPS)") || upper.contains("(FT/S)")) {
            return true;
        }
        throw new GarminXeroFormatException(
                "Die Einheit der Geschwindigkeit ist unbekannt. Erwartet wird MPS oder FPS in der Kopfzeile.");
    }

    /**
     * "864,8", "864.8", "2.836,5" and "2,836.5" all work: if both separators occur, the last one is the
     * decimal separator; a single one is the decimal separator too, because Garmin always writes a decimal place.
     */
    private static BigDecimal number(String text, String shot) throws GarminXeroFormatException {
        String digits = text.strip();
        int comma = digits.lastIndexOf(',');
        int point = digits.lastIndexOf('.');
        if (comma >= 0 && point >= 0) {
            char thousands = comma > point ? '.' : ',';
            digits = digits.replace(String.valueOf(thousands), "");
        }
        digits = digits.replace(',', '.');
        if (!digits.matches("\\d{1,6}(\\.\\d{1,4})?")) {
            throw new GarminXeroFormatException("Schuss " + shot + " hat keine lesbare Geschwindigkeit: " + shorten(text));
        }
        return new BigDecimal(digits);
    }

    /** Splits a CSV line at commas; cells may be quoted, a doubled quote inside quotes is a quote. */
    private static List<String> cells(String line) {
        List<String> cells = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quoted) {
                if (c == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    cell.append('"');
                    i++;
                } else if (c == '"') {
                    quoted = false;
                } else {
                    cell.append(c);
                }
            } else if (c == '"') {
                quoted = true;
            } else if (c == ',') {
                cells.add(cell.toString().strip());
                cell.setLength(0);
            } else {
                cell.append(c);
            }
        }
        cells.add(cell.toString().strip());
        return cells;
    }

    /** What is quoted back to the user stays short, whatever the file holds. */
    private static String shorten(String text) {
        return text.length() <= 20 ? text : text.substring(0, 20) + "…";
    }

    private static BigDecimal plain(BigDecimal value) {
        BigDecimal stripped = value.stripTrailingZeros();
        return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
    }
}
