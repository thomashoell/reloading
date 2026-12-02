package de.tho.reloading.user;

import de.tho.reloading.entity.AppUser;
import de.tho.reloading.repository.AppUserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jdbc.test.autoconfigure.DataJdbcTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;

@DataJdbcTest
@Testcontainers
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(UserService.class)
class UserServiceTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

    @Autowired
    private UserService sut;

    @Autowired
    private AppUserRepository appUserRepository;

    @Test
    void shouldCreateAUserOnTheFirstLoginAndFindItOnLaterOnes() {
        AppUser first = sut.register("subject-1", "anna");
        AppUser second = sut.register("subject-2", "bert");
        AppUser again = sut.register("subject-1", "anna");

        assertThat(first.getId()).isNotNull();
        assertThat(second.getId()).isNotNull().isNotEqualTo(first.getId());
        assertThat(again.getId()).isEqualTo(first.getId());
        assertThat(appUserRepository.count()).isEqualTo(2);
    }

    @Test
    void shouldRefreshTheUsername() {
        AppUser user = sut.register("subject-1", "anna");

        sut.register("subject-1", "anna.new");

        AppUser actual = appUserRepository.findBySubject("subject-1").orElseThrow();
        assertThat(actual.getId()).isEqualTo(user.getId());
        assertThat(actual.getUsername()).isEqualTo("anna.new");
    }

    @Test
    void shouldShowTheNamesFromTheIdentityProviderAndKeepThemWithoutIt() {
        AppUser user = sut.register("subject-1", "anna", " Anna ", "Schmidt");
        assertThat(user.getDisplayName()).isEqualTo("Anna Schmidt");

        // a login without names (noauth, tests) leaves them as they are
        sut.register("subject-1", "anna");
        assertThat(appUserRepository.findBySubject("subject-1").orElseThrow().getDisplayName()).isEqualTo("Anna Schmidt");

        // changed at the identity provider, changed here
        sut.register("subject-1", "anna", "Anna", "Meier");
        assertThat(appUserRepository.findBySubject("subject-1").orElseThrow().getDisplayName()).isEqualTo("Anna Meier");

        // without names there, the user name
        sut.register("subject-1", "anna", "", null);
        AppUser actual = appUserRepository.findBySubject("subject-1").orElseThrow();
        assertThat(actual.getFirstName()).isNull();
        assertThat(actual.getDisplayName()).isEqualTo("anna");
    }
}
