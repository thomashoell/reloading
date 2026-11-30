package de.tho.reloading.repository;

import de.tho.reloading.entity.Die;
import de.tho.reloading.utility.DieKind;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

/** The dies of the users. */
@Repository
public interface DieRepository extends OwnedRepository<Die> {

    List<Die> findByOwnerAndKind(UUID owner, DieKind kind);
}
