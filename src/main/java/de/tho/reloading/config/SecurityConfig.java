package de.tho.reloading.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.client.oidc.web.logout.OidcClientInitiatedLogoutSuccessHandler;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;

/**
 * Authentication is the default: every request needs an OAuth2/OIDC login, except health and metrics, which
 * live on the management port.
 * The profile {@value #NO_AUTH_PROFILE} switches it off for local development; it has to be requested explicitly.
 */
@Slf4j
@Configuration
public class SecurityConfig {

    public static final String NO_AUTH_PROFILE = "noauth";

    @Bean
    @Profile("!" + NO_AUTH_PROFILE)
    SecurityFilterChain oauth2SecurityFilterChain(HttpSecurity http,
                                                  ClientRegistrationRepository clientRegistrationRepository) throws Exception {
        // also ends the session at the identity provider, then returns to the application
        OidcClientInitiatedLogoutSuccessHandler logoutSuccessHandler =
                new OidcClientInitiatedLogoutSuccessHandler(clientRegistrationRepository);
        logoutSuccessHandler.setPostLogoutRedirectUri("{baseUrl}/");

        http
                .authorizeHttpRequests(authorize -> authorize
                        // health and metrics are served on the management port only (management.server.port),
                        // which is not reachable from outside; whoever can reach it needs no login
                        .requestMatchers("/actuator/health/**", "/actuator/prometheus").permitAll()
                        // the icon holds nothing secret and the browser also asks for it before the login
                        .requestMatchers("/favicon.svg").permitAll()
                        .anyRequest().authenticated())
                .oauth2Login(Customizer.withDefaults())
                .logout(logout -> logout.logoutSuccessHandler(logoutSuccessHandler));
        return http.build();
    }

    @Bean
    @Profile(NO_AUTH_PROFILE)
    SecurityFilterChain noAuthSecurityFilterChain(HttpSecurity http) throws Exception {
        log.warn("Profile '{}' is active: AUTHENTICATION IS DISABLED, every request runs as user '{}'. "
                + "Never use this profile outside of local development.", NO_AUTH_PROFILE, NoAuthUserFilter.USERNAME);

        http
                .authorizeHttpRequests(authorize -> authorize.anyRequest().permitAll())
                // there is no login page to return to; the next request is the development user again
                .logout(logout -> logout.logoutSuccessUrl("/"))
                .addFilterBefore(new NoAuthUserFilter(), AnonymousAuthenticationFilter.class);
        return http.build();
    }
}
