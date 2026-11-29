package com.example.imageserver.image;

import com.example.imageserver.character.Character;
import com.example.imageserver.processing.ImageProcessor.ProcessedImage;
import com.example.imageserver.processing.ImageProcessor.VariantFormat;
import com.example.imageserver.tag.Tag;
import jakarta.persistence.*;
import org.hibernate.annotations.UuidGenerator;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

@Entity
@Table(name = "images")
public class Image {

    /** UUIDv7: time-ordered, so efficient as a primary key in MySQL (InnoDB). */
    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(columnDefinition = "BINARY(16)")
    private UUID id;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(length = 2000)
    private String description;

    @Column(length = 200)
    private String artist;

    /** The characters shown in the image (any number, possibly none). */
    @ManyToMany
    @JoinTable(name = "image_characters",
            joinColumns = @JoinColumn(name = "image_id"),
            inverseJoinColumns = @JoinColumn(name = "character_id"))
    private Set<Character> characters = new HashSet<>();

    @ManyToMany
    @JoinTable(name = "image_tags",
            joinColumns = @JoinColumn(name = "image_id"),
            inverseJoinColumns = @JoinColumn(name = "tag_id"))
    private Set<Tag> tags = new HashSet<>();

    @Column(nullable = false)
    private boolean favorite;

    // --- Files ---
    @Column(nullable = false, unique = true, length = 100)
    private String storageKey;

    @Column(length = 100)
    private String thumbnailKey;

    @Column(length = 100)
    private String mediumKey;

    /** Optional modern versions (null = not available, the JPEG/PNG version is served instead). */
    @Column(length = 100)
    private String thumbnailWebpKey;

    @Column(length = 100)
    private String mediumWebpKey;

    @Column(length = 100)
    private String thumbnailAvifKey;

    @Column(length = 100)
    private String mediumAvifKey;

    @Column(length = 255)
    private String originalFilename;

    @Column(nullable = false, length = 100)
    private String contentType;

    @Column(nullable = false)
    private long fileSize;

    @Column(length = 64, columnDefinition = "CHAR(64)")
    private String sha256;

    // --- Derived from the image ---
    private Integer width;
    private Integer height;

    @Column(length = 7)
    private String dominantColor;

    @Column(length = 64)
    private String blurhash;

    // --- EXIF ---
    private LocalDateTime takenAt;

    @Column(length = 100)
    private String cameraMake;

    @Column(length = 100)
    private String cameraModel;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    protected Image() {
    }

    public Image(String name, String description, String artist) {
        this.name = name;
        this.description = description;
        this.artist = artist;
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

    /** Copies the file data and the data derived from the image. */
    public void applyFile(FileKeys keys, String originalFilename, ProcessedImage p) {
        this.storageKey = keys.original();
        this.thumbnailKey = keys.thumbnail();
        this.mediumKey = keys.medium();
        this.thumbnailWebpKey = keys.thumbnailWebp();
        this.mediumWebpKey = keys.mediumWebp();
        this.thumbnailAvifKey = keys.thumbnailAvif();
        this.mediumAvifKey = keys.mediumAvif();
        this.originalFilename = originalFilename;
        this.contentType = p.type().contentType();
        this.fileSize = p.original().length;
        this.sha256 = p.sha256();
        this.width = p.width();
        this.height = p.height();
        this.dominantColor = p.dominantColor();
        this.blurhash = p.blurhash();
        this.takenAt = p.exif().takenAt();
        this.cameraMake = p.exif().cameraMake();
        this.cameraModel = p.exif().cameraModel();
        this.updatedAt = Instant.now();
    }

    public FileKeys fileKeys() {
        return new FileKeys(storageKey, thumbnailKey, mediumKey,
                thumbnailWebpKey, mediumWebpKey, thumbnailAvifKey, mediumAvifKey);
    }

    /** Sets (or clears, with nulls) the WebP or AVIF keys; returns the keys they replace. */
    public String[] setModernKeys(VariantFormat format, String thumbnail, String medium) {
        String[] old;
        switch (format) {
            case WEBP -> {
                old = new String[]{thumbnailWebpKey, mediumWebpKey};
                thumbnailWebpKey = thumbnail;
                mediumWebpKey = medium;
            }
            case AVIF -> {
                old = new String[]{thumbnailAvifKey, mediumAvifKey};
                thumbnailAvifKey = thumbnail;
                mediumAvifKey = medium;
            }
            default -> throw new IllegalArgumentException("Not a modern format: " + format);
        }
        this.updatedAt = Instant.now();
        return old;
    }

    /** Key of the WebP/AVIF version of the thumbnail or medium size, or null if there is none. */
    public String modernKey(ImageSize size, VariantFormat format) {
        return switch (format) {
            case WEBP -> size == ImageSize.THUMBNAIL ? thumbnailWebpKey : size == ImageSize.MEDIUM ? mediumWebpKey : null;
            case AVIF -> size == ImageSize.THUMBNAIL ? thumbnailAvifKey : size == ImageSize.MEDIUM ? mediumAvifKey : null;
            default -> null;
        };
    }

    /**
     * The storage keys of the original and the derived versions. The WebP/AVIF keys are null when
     * that version does not exist.
     */
    public record FileKeys(String original, String thumbnail, String medium,
                           String thumbnailWebp, String mediumWebp, String thumbnailAvif, String mediumAvif) {
        public String[] all() {
            return new String[]{original, thumbnail, medium, thumbnailWebp, mediumWebp, thumbnailAvif, mediumAvif};
        }
    }

    public UUID getId() { return id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getArtist() { return artist; }
    public void setArtist(String artist) { this.artist = artist; }
    public Set<Character> getCharacters() { return characters; }
    public void setCharacters(Set<Character> characters) { this.characters = characters; }
    public Set<Tag> getTags() { return tags; }
    public void setTags(Set<Tag> tags) { this.tags = tags; }
    public boolean isFavorite() { return favorite; }
    public void setFavorite(boolean favorite) { this.favorite = favorite; }
    public String getStorageKey() { return storageKey; }
    public String getThumbnailKey() { return thumbnailKey; }
    public String getMediumKey() { return mediumKey; }
    public String getOriginalFilename() { return originalFilename; }
    public String getContentType() { return contentType; }
    public long getFileSize() { return fileSize; }
    public String getSha256() { return sha256; }
    public Integer getWidth() { return width; }
    public Integer getHeight() { return height; }
    public String getDominantColor() { return dominantColor; }
    public String getBlurhash() { return blurhash; }
    public LocalDateTime getTakenAt() { return takenAt; }
    public String getCameraMake() { return cameraMake; }
    public String getCameraModel() { return cameraModel; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
