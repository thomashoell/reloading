package de.tho.reloading.repository;

import de.tho.reloading.entity.DiePart;
import de.tho.reloading.utility.DiePartKind;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

/** The bushings and mandrels of the users. */
@Repository
public interface DiePartRepository extends OwnedRepository<DiePart> {

    List<DiePart> findByOwnerAndKind(UUID owner, DiePartKind kind);
}
