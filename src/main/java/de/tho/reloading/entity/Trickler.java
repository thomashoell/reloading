package de.tho.reloading.entity;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;

import java.util.UUID;

/**
 * A powder trickler (Robo-Trickler) of a user, reached over the network: the application sets the charge of a
 * load as its target and shows what it weighs. It is the user's own device; nobody else sees or uses it.
 */
@Getter
@Setter
@NoArgsConstructor
public class Trickler {

    @Id
    private UUID id;

    // the app_user this row belongs to
    private UUID owner;

    private String name;
    // http(s)://host[:port], checked against the hosts the operator allows, see TricklerProperties
    private String address;
    // the powder profile of the device to use; they are kept on the device. null: whichever is active there
    private String profile;
}
