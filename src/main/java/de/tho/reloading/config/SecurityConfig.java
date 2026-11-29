package de.tho.reloading.config;

import de.tho.reloading.utility.UserRole;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.client.oidc.web.logout.OidcClientInitiatedLogoutSuccessHandler;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.util.StringUtils;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Authentication is the default: every request needs an OAuth2/OIDC login, except health and metrics, which
 * live on the management port.
 * What a user may do follows from their role, which comes from the identity provider with the login, see
 * {@link KeycloakRoles}: everybody reads, creating and changing data takes an editor.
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
                        // the units a user sees are their own business, whatever their role
                        .requestMatchers(HttpMethod.POST, "/settings").authenticated()
                        // everything else that is posted creates, changes or deletes data; so do the forms for
                        // new entries. Logging out is handled before these rules.
                        .requestMatchers(HttpMethod.POST, "/**").hasRole(UserRole.EDITOR.name())
                        .requestMatchers(HttpMethod.GET, "/*/new").hasRole(UserRole.EDITOR.name())
                        .anyRequest().authenticated())
                .oauth2Login(login -> login.userInfoEndpoint(userInfo -> userInfo.oidcUserService(oidcUserService())))
                .logout(logout -> logout.logoutSuccessHandler(logoutSuccessHandler));
        return http.build();
    }

    /**
     * The user as the identity provider describes it, with the authorities of the role its claims give it for
     * the client of this application. The role is read at login and holds for the session.
     */
    private static OAuth2UserService<OidcUserRequest, OidcUser> oidcUserService() {
        OidcUserService delegate = new OidcUserService();
        return request -> {
            OidcUser user = delegate.loadUser(request);
            UserRole role = KeycloakRoles.role(request.getClientRegistration().getClientId(), user.getClaims());
            Set<GrantedAuthority> authorities = new LinkedHashSet<>(user.getAuthorities());
            role.authorities().forEach(authority -> authorities.add(new SimpleGrantedAuthority(authority)));
            String nameAttribute = request.getClientRegistration().getProviderDetails().getUserInfoEndpoint()
                    .getUserNameAttributeName();
            return StringUtils.hasText(nameAttribute)
                    ? new DefaultOidcUser(authorities, user.getIdToken(), user.getUserInfo(), nameAttribute)
                    : new DefaultOidcUser(authorities, user.getIdToken(), user.getUserInfo());
        };
    }

    @Bean
    @Profile(NO_AUTH_PROFILE)
    SecurityFilterChain noAuthSecurityFilterChain(HttpSecurity http) throws Exception {
        log.warn("Profile '{}' is active: AUTHENTICATION IS DISABLED, every request runs as administrator '{}'. "
                + "Never use this profile outside of local development.", NO_AUTH_PROFILE, NoAuthUserFilter.USERNAME);

        http
                .authorizeHttpRequests(authorize -> authorize.anyRequest().permitAll())
                // there is no login page to return to; the next request is the development user again
                .logout(logout -> logout.logoutSuccessUrl("/"))
                .addFilterBefore(new NoAuthUserFilter(), AnonymousAuthenticationFilter.class);
        return http.build();
    }
}
