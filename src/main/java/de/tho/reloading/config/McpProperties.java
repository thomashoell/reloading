package de.tho.reloading.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;

/**
 * The MCP endpoint ({@code /mcp}), through which an assistant reads the data of the user who authorized it. Off
 * unless switched on; see the README.
 */
@Getter
@Setter
@ConfigurationProperties("reloading.mcp")
public class McpProperties {

    /** Whether there is an MCP endpoint at all. */
    private boolean enabled;

    /**
     * The public address of the endpoint, e.g. {@code https://ladebuch.example.org/mcp}: what clients are told to
     * ask a token for, and, unless {@link #audience} says otherwise, what a token must be issued for.
     */
    private String resource;

    /** The issuer of the tokens; by default the identity provider of the login. */
    private String issuer;

    /** The audience a token must have; by default {@link #resource}. */
    private String audience;

    /** The scope a token needs to read. */
    private String scope = "reloading.read";

    public String requiredAudience() {
        return audience == null || audience.isBlank() ? resource : audience;
    }

    /**
     * Where the metadata of the endpoint as a protected resource is (RFC 9728): the well-known path, followed by
     * the path of the resource.
     */
    public String metadataUrl() {
        URI uri = URI.create(resource);
        String path = uri.getPath() == null || uri.getPath().equals("/") ? "" : uri.getPath();
        return uri.getScheme() + "://" + uri.getAuthority() + "/.well-known/oauth-protected-resource" + path;
    }
}
