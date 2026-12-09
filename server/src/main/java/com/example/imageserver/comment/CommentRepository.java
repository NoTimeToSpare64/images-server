package com.example.imageserver.comment;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface CommentRepository extends JpaRepository<Comment, UUID> {

    /** Oldest first, like a conversation. */
    List<Comment> findByImageIdOrderByCreatedAtAscIdAsc(UUID imageId, Pageable limit);
}
