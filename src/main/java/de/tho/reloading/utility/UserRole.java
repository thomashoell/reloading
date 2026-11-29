package de.tho.reloading.utility;

import java.util.Arrays;
import java.util.List;

/**
 * What a user may do, from little to much; every role includes the ones before it.
 * A role is not stored: it comes from the identity provider with every login, see KeycloakRoles.
 */
public enum UserRole {
    /** Reads; the role of everybody who has no other. */
    VIEWER("Betrachter"),
    /** Also creates and changes data. */
    EDITOR("Bearbeiter"),
    ADMIN("Administrator");

    private static final String PREFIX = "ROLE_";

    private final String label;

    UserRole(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    /** The name Spring Security knows the role by, e.g. "ROLE_EDITOR". */
    public String authority() {
        return PREFIX + name();
    }

    /** Whether somebody with this role may do what the other role allows. */
    public boolean includes(UserRole other) {
        return ordinal() >= other.ordinal();
    }

    /** The authorities of this role and of all it includes, e.g. ROLE_VIEWER and ROLE_EDITOR for an editor. */
    public List<String> authorities() {
        return Arrays.stream(values()).filter(this::includes).map(UserRole::authority).toList();
    }

    /** The highest role among these authorities; {@link #VIEWER} if there is none. */
    public static UserRole of(Iterable<String> authorities) {
        UserRole highest = VIEWER;
        for (String authority : authorities) {
            for (UserRole role : values()) {
                if (role.authority().equals(authority) && role.includes(highest)) {
                    highest = role;
                }
            }
        }
        return highest;
    }
}
