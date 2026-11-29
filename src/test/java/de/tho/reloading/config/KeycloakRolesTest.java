package de.tho.reloading.config;

import de.tho.reloading.utility.UserRole;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class KeycloakRolesTest {

    private static Map<String, Object> clientRoles(String client, Object... roles) {
        return Map.of("resource_access", Map.of(client, Map.of("roles", List.of(roles))));
    }

    @Test
    void shouldReadTheRoleOfTheClient() {
        assertThat(KeycloakRoles.role("reloading", clientRoles("reloading", "editor"))).isEqualTo(UserRole.EDITOR);
        assertThat(KeycloakRoles.role("reloading", clientRoles("reloading", "admin"))).isEqualTo(UserRole.ADMIN);
        assertThat(KeycloakRoles.role("reloading", clientRoles("reloading", "viewer"))).isEqualTo(UserRole.VIEWER);
        // case does not matter
        assertThat(KeycloakRoles.role("reloading", clientRoles("reloading", "Editor"))).isEqualTo(UserRole.EDITOR);
    }

    @Test
    void shouldTakeTheHighestOfSeveralRoles() {
        assertThat(KeycloakRoles.role("reloading", clientRoles("reloading", "viewer", "admin", "editor")))
                .isEqualTo(UserRole.ADMIN);
    }

    @Test
    void shouldMakeEverybodyElseAViewer() {
        assertThat(KeycloakRoles.role("reloading", Map.of())).isEqualTo(UserRole.VIEWER);
        // roles of another client and realm roles do not count
        assertThat(KeycloakRoles.role("reloading", clientRoles("other-client", "admin"))).isEqualTo(UserRole.VIEWER);
        assertThat(KeycloakRoles.role("reloading", Map.of("realm_access", Map.of("roles", List.of("admin")))))
                .isEqualTo(UserRole.VIEWER);
        // neither do names that are no role of the application, or claims of another shape
        assertThat(KeycloakRoles.role("reloading", clientRoles("reloading", "superuser", 42))).isEqualTo(UserRole.VIEWER);
        assertThat(KeycloakRoles.role("reloading", Map.of("resource_access", "admin"))).isEqualTo(UserRole.VIEWER);
    }

    @Test
    void shouldGiveEveryRoleTheAuthoritiesOfTheRolesItIncludes() {
        assertThat(UserRole.VIEWER.authorities()).containsExactly("ROLE_VIEWER");
        assertThat(UserRole.EDITOR.authorities()).containsExactly("ROLE_VIEWER", "ROLE_EDITOR");
        assertThat(UserRole.ADMIN.authorities()).containsExactly("ROLE_VIEWER", "ROLE_EDITOR", "ROLE_ADMIN");
        assertThat(UserRole.of(List.of("ROLE_USER", "ROLE_EDITOR", "ROLE_VIEWER"))).isEqualTo(UserRole.EDITOR);
        assertThat(UserRole.of(List.of("ROLE_USER"))).isEqualTo(UserRole.VIEWER);
        assertThat(UserRole.ADMIN.includes(UserRole.EDITOR)).isTrue();
        assertThat(UserRole.VIEWER.includes(UserRole.EDITOR)).isFalse();
    }
}
