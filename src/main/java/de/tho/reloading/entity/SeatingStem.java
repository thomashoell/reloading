package de.tho.reloading.entity;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.MappedCollection;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * An exchangeable stem of a seating die the user owns (Setzstempel), shaped for certain bullets, e.g. Triebel R80.
 * Which bullets it is made for is what the manufacturer says; whether a stem fits the bullet of a load is only a
 * hint when cartridges are loaded.
 */
@Getter
@Setter
@NoArgsConstructor
public class SeatingStem {

    @Id
    private UUID id;

    // the app_user this row belongs to
    private UUID owner;

    private UUID manufacturer;
    // as the manufacturer calls it, e.g. "R80"
    private String code;

    // the bullets of the master data it is made for
    @MappedCollection(idColumn = "seating_stem")
    private Set<SeatingStemBullet> bullets = new HashSet<>();
}
