package de.tho.reloading.entity;

import de.tho.reloading.utility.DateFormat;
import de.tho.reloading.utility.LengthUnit;
import de.tho.reloading.utility.WeightUnit;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;

import java.util.UUID;

/**
 * A user of the application. Created on the first request of an authenticated user. What a user may do is not
 * stored here: the role comes from the identity provider with every login.
 */
@Getter
@Setter
@NoArgsConstructor
public class AppUser {

    @Id
    private UUID id;

    // stable identifier from the identity provider (OIDC sub)
    private String subject;
    // login name, refreshed from the identity provider; shown only if there is no name
    private String username;
    // refreshed from the identity provider; null if it has none
    private String firstName;
    private String lastName;
    // how dates are shown and typed in
    private DateFormat dateFormat = DateFormat.GERMAN;
    // units for input and display; the database stores SI base units
    private WeightUnit weightUnit = WeightUnit.GRAIN;
    private LengthUnit lengthUnit = LengthUnit.MILLIMETER;

    /** What the user is called on pages: first and last name, or the user name if the identity provider has none. */
    public String getDisplayName() {
        String name = java.util.stream.Stream.of(firstName, lastName)
                .filter(part -> part != null && !part.isBlank()).map(String::strip)
                .collect(java.util.stream.Collectors.joining(" "));
        return name.isEmpty() ? username : name;
    }
}
