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
     * Host names tricklers may have: exact names ("trickler01.example.internal") or everything below a domain
     * ("*.example.internal"). Empty: no tricklers.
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
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        boolean allowed = allowedHosts.stream().map(pattern -> pattern.strip().toLowerCase(Locale.ROOT))
                .filter(pattern -> !pattern.isEmpty())
                .anyMatch(pattern -> pattern.startsWith("*.") ? host.endsWith(pattern.substring(1)) : host.equals(pattern));
        return allowed ? null : "Dieser Name ist für Trickler nicht freigegeben. Freigegeben wird er vom Betreiber "
                + "der Anwendung.";
    }

    /** The address as it is stored and called: scheme, host and port, no slash at the end. */
    public static String normalize(String address) {
        URI uri = URI.create(address.strip());
        return uri.getScheme() + "://" + uri.getHost().toLowerCase(Locale.ROOT) + (uri.getPort() < 0 ? "" : ":" + uri.getPort());
    }
}
