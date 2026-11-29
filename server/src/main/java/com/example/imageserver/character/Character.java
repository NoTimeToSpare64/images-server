package com.example.imageserver.character;

import com.example.imageserver.image.Image;
import jakarta.persistence.*;
import org.hibernate.annotations.UuidGenerator;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * A character that can be shown in images. An image can show several characters and a character
 * appears in many images (the link is owned by {@link Image#getCharacters()}).
 *
 * <p>Note: inside this package the name {@code Character} refers to this entity, not to
 * {@link java.lang.Character}.</p>
 */
@Entity
@Table(name = "characters")
public class Character {

    public static final int MAX_NAME_LENGTH = 100;
    public static final int MAX_ALIAS_LENGTH = 100;
    public static final int MAX_ALIASES = 20;

    /** UUIDv7: time-ordered, so efficient as a primary key in MySQL (InnoDB). */
    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(columnDefinition = "BINARY(16)")
    private UUID id;

    @Column(nullable = false, unique = true, length = MAX_NAME_LENGTH)
    private String name;

    @Column(length = 2000)
    private String description;

    /** Other names of the character. */
    @ElementCollection
    @CollectionTable(name = "character_aliases", joinColumns = @JoinColumn(name = "character_id"))
    @Column(name = "alias", nullable = false, length = MAX_ALIAS_LENGTH)
    private Set<String> aliases = new HashSet<>();

    /** Optional profile picture (one of the images). Cleared by the database when that image is deleted. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "profile_image_id")
    private Image profileImage;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    protected Character() {
    }

    public Character(String name) {
        this.name = name;
    }

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
        updatedAt = createdAt;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public Set<String> getAliases() { return aliases; }
    public Image getProfileImage() { return profileImage; }
    public void setProfileImage(Image profileImage) { this.profileImage = profileImage; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    /**
     * Replaces the aliases. Changes to an element collection do not touch the owning row,
     * so {@code updatedAt} is set here explicitly.
     */
    public void setAliases(Set<String> aliases) {
        if (!this.aliases.equals(aliases)) {
            this.aliases.clear();
            this.aliases.addAll(aliases);
            this.updatedAt = Instant.now();
        }
    }
}
