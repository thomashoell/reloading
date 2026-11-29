package de.tho.reloading.config;

import de.tho.reloading.utility.UserRole;

import java.util.Collection;
import java.util.Map;

/**
 * Reads the role of a user from the claims Keycloak sends with a login. The roles are client roles of the
 * client the application logs in with; Keycloak puts them into the claim
 * {@code resource_access.<client id>.roles}:
 * <pre>
 * "resource_access": { "reloading": { "roles": ["editor"] } }
 * </pre>
 * The names of the roles in Keycloak are the ones of {@link UserRole}; case does not matter. Roles of other
 * clients, realm roles and names that are no role of the application are ignored. Whoever has none of the
 * roles is a {@link UserRole#VIEWER}.
 * <p>
 * Keycloak only adds client roles to the access token by default. The application reads the ID token and the
 * user info, so the mapper "client roles" of the client scope "roles" needs "Add to ID token" or
 * "Add to userinfo".
 */
final class KeycloakRoles {

    static final String CLAIM = "resource_access";

    private KeycloakRoles() {
    }

    /**
     * @param clientId the client the application logs in with
     * @param claims   the claims of ID token and user info
     * @return the highest role the claims give the user for this client
     */
    static UserRole role(String clientId, Map<String, ?> claims) {
        UserRole highest = UserRole.VIEWER;
        if (claims.get(CLAIM) instanceof Map<?, ?> clients && clients.get(clientId) instanceof Map<?, ?> client
                && client.get("roles") instanceof Collection<?> names) {
            for (Object name : names) {
                for (UserRole role : UserRole.values()) {
                    if (name instanceof String text && role.name().equalsIgnoreCase(text.strip())
                            && role.includes(highest)) {
                        highest = role;
                    }
                }
            }
        }
        return highest;
    }
}
