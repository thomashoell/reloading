package de.tho.reloading;

import de.tho.reloading.utility.UserRole;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.UserRequestPostProcessor;

/**
 * Logged-in users for tests of pages, each with the authorities of its role. Most tests are about what an
 * editor does, so {@link #user} is an editor.
 */
public final class Logins {

    private Logins() {
    }

    /** An editor: reads, creates and changes data. */
    public static UserRequestPostProcessor user(String subject) {
        return as(subject, UserRole.EDITOR);
    }

    /** Somebody without a role of their own: reads only. */
    public static UserRequestPostProcessor viewer(String subject) {
        return as(subject, UserRole.VIEWER);
    }

    public static UserRequestPostProcessor admin(String subject) {
        return as(subject, UserRole.ADMIN);
    }

    private static UserRequestPostProcessor as(String subject, UserRole role) {
        // roles() takes the names without the prefix ROLE_
        String[] roles = role.authorities().stream().map(authority -> authority.substring("ROLE_".length()))
                .toArray(String[]::new);
        return SecurityMockMvcRequestPostProcessors.user(subject).roles(roles);
    }
}
