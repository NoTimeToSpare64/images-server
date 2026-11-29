package com.example.imageserver.tag;

import jakarta.persistence.*;
import org.hibernate.annotations.UuidGenerator;

import java.time.Instant;
import java.util.UUID;

/**
 * A tag (label) such as "sea" or "black-and-white". An image can have many tags
 * and a tag belongs to many images. Names are stored normalized
 * (lower case, single spaces) so that "Sea" and "sea " are the same tag.
 */
@Entity
@Table(name = "tags")
public class Tag {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(columnDefinition = "BINARY(16)")
    private UUID id;

    @Column(nullable = false, unique = true, length = 50)
    private String name;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    protected Tag() {
    }

    public Tag(String name) {
        this.name = name;
    }

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public String getName() { return name; }
    public Instant getCreatedAt() { return createdAt; }
}
