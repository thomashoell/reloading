package de.tho.reloading.repository;

import de.tho.reloading.entity.SeatingStem;
import org.springframework.stereotype.Repository;

/** The seating stems of the users. */
@Repository
public interface SeatingStemRepository extends OwnedRepository<SeatingStem> {
}
