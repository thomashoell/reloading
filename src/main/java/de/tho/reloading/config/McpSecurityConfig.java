package de.tho.reloading.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The MCP endpoint is the one part of the application that is not used with a browser: there is no session and no
 * login page. A request carries an access token of the identity provider (OAuth 2.1 bearer token), which must be
 * issued by it, for this endpoint (audience) and with the scope to read. Whoever comes without one is told where
 * to find out how to get one (RFC 9728, as the MCP authorization specification asks for).
 * <p>
 * This chain comes before the ones of {@link SecurityConfig} and only takes the paths of the endpoint. Without
 * {@code reloading.mcp.enabled=true} there is neither this chain nor the endpoint.
 */
@Slf4j
@Configuration
@EnableConfigurationProperties(McpProperties.class)
@ConditionalOnProperty(name = "reloading.mcp.enabled", havingValue = "true")
public class McpSecurityConfig {

    private static final String ISSUER_OF_LOGIN = "spring.security.oauth2.client.provider.keycloak.issuer-uri";
    private static final String CLIENT_OF_LOGIN = "spring.security.oauth2.client.registration.keycloak.client-id";
    private static final String METADATA = "/.well-known/oauth-protected-resource";
    private static final String[] PATHS = {"/mcp", METADATA, METADATA + "/**"};

    @Bean
    @Order(1)
    @Profile("!" + SecurityConfig.NO_AUTH_PROFILE)
    SecurityFilterChain mcpSecurityFilterChain(HttpSecurity http, McpProperties properties, Environment environment)
            throws Exception {
        if (!StringUtils.hasText(properties.getResource())) {
            throw new IllegalStateException("reloading.mcp.enabled needs reloading.mcp.resource, the public address "
                    + "of the endpoint, e.g. https://ladebuch.example.org/mcp");
        }
        String issuer = StringUtils.hasText(properties.getIssuer()) ? properties.getIssuer()
                : environment.getProperty(ISSUER_OF_LOGIN);
        if (!StringUtils.hasText(issuer)) {
            throw new IllegalStateException("reloading.mcp.enabled needs an issuer: reloading.mcp.issuer or "
                    + ISSUER_OF_LOGIN);
        }
        String clientId = environment.getProperty(CLIENT_OF_LOGIN, "");
        log.info("MCP endpoint {} is enabled: tokens of {} for the audience {} with the scope {}",
                properties.getResource(), issuer, properties.requiredAudience(), properties.getScope());

        http
                .securityMatcher(PATHS)
                .authorizeHttpRequests(authorize -> authorize
                        // tells where tokens come from; nothing secret
                        .requestMatchers(METADATA, METADATA + "/**").permitAll()
                        .anyRequest().hasAuthority("SCOPE_" + properties.getScope()))
                // CSRF protection guards what a browser sends along by itself, a session cookie. This path has
                // none: only a bearer token counts, and no foreign page can add that. With the check, a request
                // without a token would get 403 for the missing CSRF token instead of the 401 that tells where to
                // log in. Only the endpoint is exempt, not the chain.
                .csrf(csrf -> csrf.ignoringRequestMatchers("/mcp"))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .oauth2ResourceServer(server -> server
                        .jwt(jwt -> jwt
                                .decoder(decoder(issuer, properties.requiredAudience()))
                                .jwtAuthenticationConverter(converter(clientId)))
                        // Spring Security answers the metadata paths itself, before any controller; by default
                        // with the address of the request and no issuer. Here is what clients have to be told.
                        .protectedResourceMetadata(metadata -> metadata.protectedResourceMetadataCustomizer(builder -> builder
                                .resource(properties.getResource())
                                .authorizationServers(servers -> {
                                    servers.clear();
                                    servers.add(issuer);
                                })
                                .scopes(scopes -> {
                                    scopes.clear();
                                    scopes.add(properties.getScope());
                                })
                                .bearerMethods(methods -> {
                                    methods.clear();
                                    methods.add("header");
                                })
                                // plain bearer tokens: nothing binds them to a client certificate
                                .tlsClientCertificateBoundAccessTokens(false)
                                .resourceName("Ladebuch")))
                        .authenticationEntryPoint(entryPoint(properties.metadataUrl(), properties.getScope())));
        return http.build();
    }

    /** Local development without login: the endpoint runs as the development user, like everything else. */
    @Bean
    @Order(1)
    @Profile(SecurityConfig.NO_AUTH_PROFILE)
    SecurityFilterChain mcpNoAuthSecurityFilterChain(HttpSecurity http) throws Exception {
        http
                .securityMatcher(PATHS)
                .authorizeHttpRequests(authorize -> authorize.anyRequest().permitAll())
                // an MCP client has no CSRF token to send; the endpoint only reads
                .csrf(csrf -> csrf.ignoringRequestMatchers("/mcp"))
                .addFilterBefore(new NoAuthUserFilter(), AnonymousAuthenticationFilter.class);
        return http.build();
    }

    /**
     * Checks signature, expiry, issuer and audience. The keys of the issuer are fetched with the first token, not
     * when the application starts: it starts without the identity provider.
     */
    private static JwtDecoder decoder(String issuer, String audience) {
        OAuth2TokenValidator<Jwt> forThisEndpoint = token -> token.getAudience() != null
                && token.getAudience().contains(audience)
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token",
                "The token is not issued for " + audience, null));
        // built with the first token, and again with the next one if the identity provider could not be reached
        AtomicReference<JwtDecoder> built = new AtomicReference<>();
        return token -> {
            try {
                JwtDecoder decoder = built.get();
                if (decoder == null) {
                    NimbusJwtDecoder fresh = NimbusJwtDecoder.withIssuerLocation(issuer).build();
                    fresh.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                            JwtValidators.createDefaultWithIssuer(issuer), forThisEndpoint));
                    built.set(fresh);
                    decoder = fresh;
                }
                return decoder.decode(token);
            } catch (JwtException e) {
                throw e;
            } catch (RuntimeException e) {
                // a token that can't be checked is a token that is not accepted: 401, not an error page
                log.warn("MCP: the token could not be checked with {}: {}", issuer, e.getMessage());
                throw new BadJwtException("The token could not be checked", e);
            }
        };
    }

    /** The scopes of the token as authorities (SCOPE_...), and the role of the user, see {@link KeycloakRoles}. */
    private static JwtAuthenticationConverter converter(String clientId) {
        JwtGrantedAuthoritiesConverter scopes = new JwtGrantedAuthoritiesConverter();
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(token -> {
            Collection<GrantedAuthority> authorities = new ArrayList<>(scopes.convert(token));
            KeycloakRoles.role(clientId, token.getClaims()).authorities()
                    .forEach(authority -> authorities.add(new SimpleGrantedAuthority(authority)));
            return authorities;
        });
        return converter;
    }

    /** 401 with the address of the metadata, from which a client finds the identity provider, and the scope to ask for. */
    private static AuthenticationEntryPoint entryPoint(String metadataUrl, String scope) {
        return (request, response, exception) -> {
            // a token was sent and refused, or none was sent
            boolean refused = request.getHeader("Authorization") != null;
            response.setHeader("WWW-Authenticate", "Bearer resource_metadata=\"" + metadataUrl + "\""
                    + ", scope=\"" + scope + "\"" + (refused ? ", error=\"invalid_token\"" : ""));
            response.setStatus(401);
        };
    }
}
