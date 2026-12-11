package de.tho.reloading.service;

import de.tho.reloading.config.TricklerProperties;
import de.tho.reloading.entity.Trickler;
import de.tho.reloading.utility.WeightUnit;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Talks to a Robo-Trickler (github.com/ripper121/RoboTrickler) over its HTTP API. Checked against firmware 2.14
 * on a device and against the source of 2.15: values are set with POST and a form, which both take (2.15 takes
 * nothing else).
 * <p>
 * What the device is like, and what follows from it:
 * <ul>
 * <li>Target and weight are in whatever unit its scale is set to. A firmware that says which (the field "unit"
 * of its state) is sent the charge in that unit, grains or grams; if it names another or none, nothing is sent.
 * A firmware that does not say is sent grains: its scale has to be set to grains.</li>
 * <li>Up to 2.14 setting a value answers "Value set." also if the value was refused (2.15 answers 400, and 409
 * while it runs). So after setting, the value is read back and compared, and only then counts as set.</li>
 * <li>It has no login and keeps running whatever happens to the connection. The application never starts it:
 * starting is done at the device, by somebody who stands next to it. Stopping is offered.</li>
 * <li>Profiles are selected by their position in the list of the device, counted from 0.</li>
 * </ul>
 * Only addresses the operator allows are called ({@link TricklerProperties}), redirects are not followed.
 */
@Slf4j
@Component
public class TricklerClient {

    /** What the device takes as a target: more than 0 and less than 999. */
    private static final BigDecimal MAX_TARGET = new BigDecimal("999");
    private static final BigDecimal TOLERANCE = new BigDecimal("0.0005");

    /**
     * What the scale shows, and whether the trickler is running.
     *
     * @param weight null if the scale gives none right now
     * @param unit   the unit of the scale as the device names it: "gn" grains, "g" grams, "" one it does not
     *               know or none; null if the firmware does not say (before the field existed)
     */
    public record State(BigDecimal weight, boolean running, String unit) {

        /**
         * The unit weight and target are in; grains for a firmware that does not say.
         *
         * @return null if the scale is set to a unit that is neither grains nor grams, or sends none
         */
        public WeightUnit weightUnit() {
            if (unit == null || unit.equals("gn")) {
                return WeightUnit.GRAIN;
            }
            return unit.equals("g") ? WeightUnit.GRAM : null;
        }
    }

    /** What a trickler was set to. */
    public record Target(BigDecimal value, WeightUnit unit) {

        public String text() {
            return value.toPlainString() + " " + unit.getSymbol();
        }
    }

    /** The device can't be reached, or answers what is not understood. */
    public static class Unreachable extends RuntimeException {
        public Unreachable(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /** The device did not take what was sent, or must not be changed right now. */
    public static class Refused extends RuntimeException {
        public Refused(String message) {
            super(message);
        }
    }

    private final TricklerProperties properties;
    private final JsonMapper json;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(2))
            .followRedirects(HttpClient.Redirect.NEVER)
            .version(HttpClient.Version.HTTP_1_1)
            .build();

    public TricklerClient(TricklerProperties properties, JsonMapper json) {
        this.properties = properties;
        this.json = json;
    }

    public State state(Trickler trickler) {
        JsonNode state = parse(get(trickler, "/getTricklerState"));
        if (state.get("weight") == null || state.get("running") == null) {
            throw new Unreachable("Der Trickler antwortet nicht wie erwartet.", null);
        }
        JsonNode weight = state.get("weight");
        JsonNode unit = state.get("unit");
        return new State(weight.isNumber() ? weight.decimalValue() : null, state.get("running").asBoolean(),
                unit == null || !unit.isString() ? null : unit.asString().strip().toLowerCase(java.util.Locale.ROOT));
    }

    /** The target of the active profile, in grains. */
    public BigDecimal target(Trickler trickler) {
        String text = get(trickler, "/getTarget").strip();
        try {
            return new BigDecimal(text);
        } catch (NumberFormatException e) {
            throw new Unreachable("Der Trickler nennt kein Zielgewicht.", e);
        }
    }

    /** The name of the active profile. */
    public String profile(Trickler trickler) {
        return get(trickler, "/getProfile").strip();
    }

    /** The profiles of the device, in its order. */
    public List<String> profiles(Trickler trickler) {
        JsonNode list = parse(get(trickler, "/getProfileList"));
        List<String> names = new ArrayList<>();
        list.forEach(name -> names.add(name.asString()));
        return names;
    }

    /**
     * A profile as the device keeps it: how fast and how far it turns for which remaining weight.
     *
     * @param name one of {@link #profiles}
     * @return the content of its file; null if the device has no such profile
     */
    public Object profileContent(Trickler trickler, String name) {
        // the name that goes into the path is the one the device listed, and only a plain one
        String listed = profiles(trickler).stream()
                .filter(candidate -> candidate.equals(name) && candidate.matches("[A-Za-z0-9_-]{1,32}"))
                .findFirst().orElse(null);
        if (listed == null) {
            return null;
        }
        JsonNode content = parse(get(trickler, "/profiles/" + listed + ".txt"));
        return json.treeToValue(content, Object.class);
    }

    /**
     * Sets up the trickler for a charge: the profile first (the target belongs to it), then the target. Not while
     * it is running.
     *
     * @param profile null to leave the active one
     * @param charge  the charge in kilograms, as the database has it
     * @return the target as it was set, in the unit of the scale
     * @throws Refused     if it is running, the unit of the scale is not known, the profile is not there, or a
     *                     value did not arrive
     * @throws Unreachable if the device can't be reached
     */
    public Target setUp(Trickler trickler, String profile, BigDecimal charge) {
        State state = state(trickler);
        if (state.running()) {
            throw new Refused("Der Trickler läuft gerade. Erst stoppen, dann einstellen.");
        }
        // a number in the wrong unit would be a wrong charge: rather none
        WeightUnit unit = state.weightUnit();
        if (unit == null) {
            throw new Refused("Die Waage meldet keine Einheit, die das Ladebuch kennt. Bitte auf Grain oder Gramm "
                    + "stellen.");
        }
        BigDecimal target = unit.fromSi(charge).setScale(3, RoundingMode.HALF_UP);
        if (target.signum() <= 0 || target.compareTo(MAX_TARGET) >= 0) {
            throw new Refused("Der Trickler nimmt nur Ziele über 0 und unter 999.");
        }
        if (profile != null) {
            int number = profiles(trickler).indexOf(profile);
            if (number < 0) {
                throw new Refused("Das Profil \"" + profile + "\" gibt es auf dem Trickler nicht (mehr).");
            }
            post(trickler, "/setProfile", "profileNumber=" + number);
            String active = profile(trickler);
            if (!profile.equals(active)) {
                throw new Refused("Der Trickler hat das Profil nicht übernommen: aktiv ist \"" + active + "\".");
            }
        }
        post(trickler, "/setTarget", "targetWeight=" + target.toPlainString());
        // the answer of the device says nothing: only what it has now counts
        BigDecimal now = target(trickler);
        if (now.subtract(target).abs().compareTo(TOLERANCE) > 0) {
            throw new Refused("Der Trickler hat das Ziel nicht übernommen: Es steht auf " + now.toPlainString() + " "
                    + unit.getSymbol() + " statt " + target.toPlainString() + " " + unit.getSymbol() + ". Nicht starten.");
        }
        log.info("Trickler {} set up: profile {}, target {} {}", trickler.getAddress(), profile, target, unit.getSymbol());
        return new Target(target, unit);
    }

    /** Stops the trickler; true if it says afterwards that it is not running. */
    public boolean stop(Trickler trickler) {
        post(trickler, "/system/stop", "");
        return !state(trickler).running();
    }

    private JsonNode parse(String body) {
        try {
            return json.readTree(body);
        } catch (RuntimeException e) {
            throw new Unreachable("Der Trickler antwortet nicht wie erwartet.", e);
        }
    }

    private String get(Trickler trickler, String path) {
        return send(trickler, path, HttpRequest.newBuilder().GET());
    }

    /**
     * Changes something on the device.
     *
     * @param form what is sent, as a form: a name and a number, or nothing
     * @throws Refused if the device says no (2.15: 400 for a value it does not take, 409 while it is busy)
     */
    private void post(Trickler trickler, String path, String form) {
        send(trickler, path, HttpRequest.newBuilder()
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form)));
    }

    /** The paths are the fixed ones above; nothing of a request reaches them but a number. */
    private String send(Trickler trickler, String path, HttpRequest.Builder builder) {
        // the list of the operator may have changed since the trickler was added
        URI uri = properties.call(trickler.getAddress(), path);
        if (uri == null) {
            throw new Unreachable(properties.refusal(trickler.getAddress()), null);
        }
        HttpRequest request = builder.uri(uri).timeout(Duration.ofSeconds(4)).build();
        try {
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 409) {
                throw new Refused("Der Trickler ist gerade beschäftigt. Erst stoppen, dann einstellen.");
            }
            if (response.statusCode() == 400) {
                throw new Refused("Der Trickler nimmt diesen Wert nicht an.");
            }
            if (response.statusCode() != 200) {
                throw new Unreachable("Der Trickler antwortet mit Status " + response.statusCode() + ".", null);
            }
            return response.body();
        } catch (IOException e) {
            throw new Unreachable("Der Trickler ist nicht erreichbar.", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new Unreachable("Der Trickler ist nicht erreichbar.", e);
        }
    }
}
