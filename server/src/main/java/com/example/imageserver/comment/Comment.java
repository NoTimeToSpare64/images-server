package com.example.imageserver.comment;

import jakarta.persistence.*;
import org.hibernate.annotations.UuidGenerator;

import java.time.Instant;
import java.util.UUID;

/** A comment on an image, by a visitor (with a name of their choice) or by an administrator. */
@Entity
@Table(name = "image_comments")
public class Comment {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(columnDefinition = "BINARY(16)")
    private UUID id;

    @Column(name = "image_id", nullable = false, updatable = false, columnDefinition = "BINARY(16)")
    private UUID imageId;

    @Column(name = "author_name", nullable = false, length = 50)
    private String authorName;

    @Column(nullable = false, length = 2000)
    private String body;

    /** Written by a logged-in administrator (shown with a badge) */
    @Column(nullable = false)
    private boolean admin;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    protected Comment() {
    }

    public Comment(UUID imageId, String authorName, String body, boolean admin) {
        this.imageId = imageId;
        this.authorName = authorName;
        this.body = body;
        this.admin = admin;
    }

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getImageId() { return imageId; }
    public String getAuthorName() { return authorName; }
    public String getBody() { return body; }
    public boolean isAdmin() { return admin; }
    public Instant getCreatedAt() { return createdAt; }
}
