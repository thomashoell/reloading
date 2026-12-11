package de.tho.reloading.service;

import de.tho.reloading.config.TricklerProperties;
import de.tho.reloading.entity.Trickler;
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
 * Talks to a Robo-Trickler (github.com/ripper121/RoboTrickler, checked against firmware 2.14) over its HTTP API.
 * <p>
 * What the device is like, and what follows from it:
 * <ul>
 * <li>It knows no unit: target and weight are in whatever its scale sends. Here that is grains, always.</li>
 * <li>Setting a value answers "Value set." also if the value was refused. So after setting, the value is read
 * back and compared, and only then counts as set.</li>
 * <li>It has no login and keeps running whatever happens to the connection. The application never starts it:
 * starting is done at the device, by somebody who stands next to it. Stopping is offered.</li>
 * <li>Profiles are selected by their position in the list of the device, counted from 0.</li>
 * </ul>
 * Only addresses the operator allows are called ({@link TricklerProperties}), redirects are not followed.
 */
@Slf4j
@Component
public class TricklerClient {

    /** The unit of the scale of the trickler. */
    public static final String UNIT = "gr";
    /** What the device takes as a target: more than 0 and less than 999. */
    private static final BigDecimal MAX_TARGET = new BigDecimal("999");
    private static final BigDecimal TOLERANCE = new BigDecimal("0.0005");

    /** What the scale shows, and whether the trickler is running. */
    public record State(BigDecimal weight, boolean running) {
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
        return new State(state.get("weight").decimalValue(), state.get("running").asBoolean());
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
     * Sets up the trickler for a charge: the profile first (the target belongs to it), then the target. Not while
     * it is running.
     *
     * @param profile null to leave the active one
     * @param grains  the charge in grains
     * @throws Refused     if it is running, the profile is not there, or a value did not arrive
     * @throws Unreachable if the device can't be reached
     */
    public void setUp(Trickler trickler, String profile, BigDecimal grains) {
        BigDecimal target = grains.setScale(3, RoundingMode.HALF_UP);
        if (target.signum() <= 0 || target.compareTo(MAX_TARGET) >= 0) {
            throw new Refused("Der Trickler nimmt nur Ziele über 0 und unter 999 " + UNIT + ".");
        }
        if (state(trickler).running()) {
            throw new Refused("Der Trickler läuft gerade. Erst stoppen, dann einstellen.");
        }
        if (profile != null) {
            int number = profiles(trickler).indexOf(profile);
            if (number < 0) {
                throw new Refused("Das Profil \"" + profile + "\" gibt es auf dem Trickler nicht (mehr).");
            }
            get(trickler, "/setProfile?profileNumber=" + number);
            String active = profile(trickler);
            if (!profile.equals(active)) {
                throw new Refused("Der Trickler hat das Profil nicht übernommen: aktiv ist \"" + active + "\".");
            }
        }
        get(trickler, "/setTarget?targetWeight=" + target.toPlainString());
        // the answer of the device says nothing: only what it has now counts
        BigDecimal now = target(trickler);
        if (now.subtract(target).abs().compareTo(TOLERANCE) > 0) {
            throw new Refused("Der Trickler hat das Ziel nicht übernommen: Es steht auf " + now.toPlainString() + " "
                    + UNIT + " statt " + target.toPlainString() + " " + UNIT + ". Nicht starten.");
        }
        log.info("Trickler {} set up: profile {}, target {} {}", trickler.getAddress(), profile, target, UNIT);
    }

    /** Stops the trickler; true if it says afterwards that it is not running. */
    public boolean stop(Trickler trickler) {
        get(trickler, "/system/stop");
        return !state(trickler).running();
    }

    private JsonNode parse(String body) {
        try {
            return json.readTree(body);
        } catch (RuntimeException e) {
            throw new Unreachable("Der Trickler antwortet nicht wie erwartet.", e);
        }
    }

    /** The paths are the fixed ones above; nothing of a request reaches them but a number. */
    private String get(Trickler trickler, String path) {
        // the list of the operator may have changed since the trickler was added
        String refusal = properties.refusal(trickler.getAddress());
        if (refusal != null) {
            throw new Unreachable(refusal, null);
        }
        HttpRequest request = HttpRequest.newBuilder(URI.create(trickler.getAddress() + path))
                .timeout(Duration.ofSeconds(4)).GET().build();
        try {
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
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
