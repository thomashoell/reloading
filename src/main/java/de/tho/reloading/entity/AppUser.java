package de.tho.reloading.entity;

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
    // display name, refreshed from the identity provider
    private String username;
    // units for input and display; the database stores SI base units
    private WeightUnit weightUnit = WeightUnit.GRAIN;
    private LengthUnit lengthUnit = LengthUnit.MILLIMETER;
}
