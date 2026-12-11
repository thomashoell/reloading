package de.tho.reloading.user;

import de.tho.reloading.entity.AppUser;
import de.tho.reloading.repository.AppUserRepository;
import de.tho.reloading.utility.DateFormat;
import de.tho.reloading.utility.LengthUnit;
import de.tho.reloading.utility.WeightUnit;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

@Service
public class UserService {

    // arbitrary key of the PostgreSQL advisory lock that serializes the creation of users
    private static final long REGISTRATION_LOCK = 7_265_001L;

    private final AppUserRepository appUserRepository;
    private final JdbcTemplate jdbcTemplate;

    public UserService(AppUserRepository appUserRepository, JdbcTemplate jdbcTemplate) {
        this.appUserRepository = appUserRepository;
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Returns the user with this subject and creates it if it doesn't exist yet. Names it doesn't know are left
     * as they are.
     */
    @Transactional
    public AppUser register(String subject, String username) {
        return register(subject, username, null, null, false);
    }

    /**
     * Like {@link #register(String, String)}, with first and last name from the identity provider: they are
     * refreshed with every login, also to none.
     */
    @Transactional
    public AppUser register(String subject, String username, String firstName, String lastName) {
        return register(subject, username, firstName, lastName, true);
    }

    private AppUser register(String subject, String username, String firstName, String lastName, boolean names) {
        Optional<AppUser> existing = appUserRepository.findBySubject(subject);
        if (existing.isEmpty()) {
            // two first requests of a new user at the same time must not both create it
            jdbcTemplate.execute("SELECT pg_advisory_xact_lock(" + REGISTRATION_LOCK + ")");
            existing = appUserRepository.findBySubject(subject);
        }
        if (existing.isPresent()) {
            return refresh(existing.get(), username, firstName, lastName, names);
        }

        AppUser user = new AppUser();
        user.setSubject(subject);
        // an access token need not name the user: then the subject has to do until the first login
        user.setUsername(username != null ? username : subject);
        if (names) {
            user.setFirstName(blankToNull(firstName));
            user.setLastName(blankToNull(lastName));
        }
        return appUserRepository.save(user);
    }

    @Transactional
    public AppUser updateUnits(UUID userId, WeightUnit weightUnit, LengthUnit lengthUnit) {
        AppUser user = appUserRepository.findById(userId).orElseThrow();
        return updateSettings(userId, weightUnit, lengthUnit, user.getDateFormat());
    }

    /** What the user chose on the page of settings: units and the format of dates. */
    @Transactional
    public AppUser updateSettings(UUID userId, WeightUnit weightUnit, LengthUnit lengthUnit, DateFormat dateFormat) {
        AppUser user = appUserRepository.findById(userId).orElseThrow();
        user.setWeightUnit(weightUnit);
        user.setLengthUnit(lengthUnit);
        user.setDateFormat(dateFormat);
        return appUserRepository.save(user);
    }

    private AppUser refresh(AppUser user, String username, String firstName, String lastName, boolean names) {
        boolean changed = false;
        if (username != null && !username.equals(user.getUsername())) {
            user.setUsername(username);
            changed = true;
        }
        if (names && (!java.util.Objects.equals(blankToNull(firstName), user.getFirstName())
                || !java.util.Objects.equals(blankToNull(lastName), user.getLastName()))) {
            user.setFirstName(blankToNull(firstName));
            user.setLastName(blankToNull(lastName));
            changed = true;
        }
        return changed ? appUserRepository.save(user) : user;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
