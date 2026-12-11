package de.tho.reloading.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Powder tricklers (Robo-Trickler) users may reach through the application. The application calls the address a
 * user types in from where it runs, inside the network, so the operator says which hosts may be called at all:
 * without {@code reloading.trickler.allowed-hosts} nobody can add a trickler.
 */
@Getter
@Setter
@ConfigurationProperties("reloading.trickler")
public class TricklerProperties {

    /**
     * Host names tricklers may have, each written out ("trickler01.example.internal"); no patterns. Empty: no
     * tricklers.
     */
    private List<String> allowedHosts = new ArrayList<>();

    public boolean enabled() {
        return allowedHosts.stream().anyMatch(host -> !host.isBlank());
    }

    /**
     * Why this is no address of a trickler the application may call; null if it is one. An address is
     * http(s)://host[:port], nothing else.
     */
    public String refusal(String address) {
        URI uri;
        try {
            uri = URI.create(address == null ? "" : address.strip());
        } catch (IllegalArgumentException e) {
            return "Das ist keine Adresse. Beispiel: http://trickler01.example.internal";
        }
        if (uri.getHost() == null || !("http".equals(uri.getScheme()) || "https".equals(uri.getScheme()))) {
            return "Die Adresse beginnt mit http:// oder https:// und nennt den Namen des Geräts.";
        }
        if (uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null
                || !(uri.getPath() == null || uri.getPath().isEmpty() || uri.getPath().equals("/"))) {
            return "Nur die Adresse des Geräts, ohne Pfad: http://name";
        }
        return allowed(uri.getHost()) != null ? null : "Dieser Name ist für Trickler nicht freigegeben. Freigegeben "
                + "wird er vom Betreiber der Anwendung.";
    }

    /**
     * Where to call a trickler: one of the fixed paths of the device at its address. The host of what is called is
     * the name as the operator wrote it, the scheme one of two, the port a number: nothing of what a user typed
     * gets into it as text.
     *
     * @param path a path of the device, with what it is asked; never from a request
     * @return null if the address is none the application may call (see {@link #refusal})
     */
    public URI call(String address, String path) {
        if (refusal(address) != null) {
            return null;
        }
        URI typed = URI.create(address.strip());
        String host = allowed(typed.getHost());
        String scheme = "https".equals(typed.getScheme()) ? "https" : "http";
        int port = typed.getPort();
        return URI.create(scheme + "://" + host + (port < 0 ? "" : ":" + port) + path);
    }

    /** The name from the list of the operator that this host is; null if it is none of them. */
    private String allowed(String host) {
        return allowedHosts.stream().map(String::strip)
                .filter(name -> !name.isEmpty() && name.equalsIgnoreCase(host))
                .findFirst().orElse(null);
    }

    /** The address as it is stored and called: scheme, host and port, no slash at the end. */
    public static String normalize(String address) {
        URI uri = URI.create(address.strip());
        return uri.getScheme() + "://" + uri.getHost().toLowerCase(Locale.ROOT) + (uri.getPort() < 0 ? "" : ":" + uri.getPort());
    }
}
