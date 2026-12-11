package de.tho.reloading.user;

import de.tho.reloading.utility.UserRole;
import de.tho.reloading.entity.AppUser;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

import java.util.UUID;

/**
 * The application user behind the current request. Looked up (and created on first use) once per request and
 * remembered for the rest of it: a page asks for the user several times, and a changed unit still
 * takes effect with the next request.
 */
@Component
public class CurrentUser {

    private static final String ATTRIBUTE = CurrentUser.class.getName() + ".resolved";

    /** What was looked up, and for whom: the user is only reused for the same login. */
    private record Resolved(String subject, AppUser user) {
    }

    private final UserService userService;

    public CurrentUser(UserService userService) {
        this.userService = userService;
    }

    public AppUser get() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new IllegalStateException("no authenticated user");
        }
        String subject;
        String username;
        OidcUser oidc = authentication.getPrincipal() instanceof OidcUser oidcUser ? oidcUser : null;
        // the MCP endpoint: an access token of the same identity provider, so the same subject as with the login
        Jwt token = authentication.getPrincipal() instanceof Jwt jwt ? jwt : null;
        if (oidc != null) {
            subject = oidc.getSubject();
            username = oidc.getPreferredUsername() != null ? oidc.getPreferredUsername() : authentication.getName();
        } else if (token != null) {
            subject = token.getSubject();
            // may be missing: then the name the user has stays, see UserService.register
            username = token.getClaimAsString("preferred_username");
        } else {
            // profile noauth and tests: the name is the only identifier
            subject = authentication.getName();
            username = authentication.getName();
        }

        // outside of a request, e.g. in a test of a service, there is nothing to remember it in
        RequestAttributes request = RequestContextHolder.getRequestAttributes();
        if (request != null && request.getAttribute(ATTRIBUTE, RequestAttributes.SCOPE_REQUEST) instanceof Resolved resolved
                && resolved.subject().equals(subject)) {
            return resolved.user();
        }
        // the identity provider knows the names; without it (noauth, tests) they stay as they are
        AppUser user = oidc != null
                ? userService.register(subject, username, oidc.getGivenName(), oidc.getFamilyName())
                // a token need not carry the names: what is known from the login stays
                : userService.register(subject, username);
        if (request != null) {
            request.setAttribute(ATTRIBUTE, new Resolved(subject, user), RequestAttributes.SCOPE_REQUEST);
        }
        return user;
    }

    /** Owner id for the user data repositories. */
    public UUID id() {
        return get().getId();
    }

    /**
     * What the current user may do. The role is not stored with the user: it comes from the identity provider
     * with the login, as authorities.
     */
    public UserRole role() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null) {
            return UserRole.VIEWER;
        }
        return UserRole.of(authentication.getAuthorities().stream().map(GrantedAuthority::getAuthority).toList());
    }
}
