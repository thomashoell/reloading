package de.tho.reloading.entity;

import de.tho.reloading.utility.DiePartKind;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * An exchangeable part of a die the user owns: a bushing of a sizing die that takes bushings, or a mandrel of an
 * expander die. Parts are made for the dies of their manufacturer.
 */
@Getter
@Setter
@NoArgsConstructor
public class DiePart {

    @Id
    private UUID id;

    // the app_user this row belongs to
    private UUID owner;

    private DiePartKind kind;
    // null if unknown
    private UUID manufacturer;
    // meters
    private BigDecimal diameter;
    // optional, e.g. "Titannitrid"
    private String name;
}
