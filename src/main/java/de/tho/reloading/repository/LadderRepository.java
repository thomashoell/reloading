package de.tho.reloading.repository;

import de.tho.reloading.entity.Ladder;
import org.springframework.stereotype.Repository;

/** Ladders of the users; their steps are loads and cartridge batches that point to them. */
@Repository
public interface LadderRepository extends OwnedRepository<Ladder> {
}
