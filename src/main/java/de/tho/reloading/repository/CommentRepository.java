package de.tho.reloading.repository;

import de.tho.reloading.entity.Comment;
import org.springframework.data.repository.Repository;

import java.util.Optional;
import java.util.UUID;

@org.springframework.stereotype.Repository
public interface CommentRepository extends Repository<Comment, UUID> {

    Comment save(Comment comment);

    Optional<Comment> findById(UUID id);

    void delete(Comment comment);
}
