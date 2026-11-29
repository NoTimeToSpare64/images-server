package com.example.imageserver.home;

import com.example.imageserver.image.Image;
import jakarta.persistence.*;

import java.time.Instant;

/** The image chosen for a slot on the home page. The database clears it when the image is deleted. */
@Entity
@Table(name = "home_slots")
public class HomeSlot {

    /** {@link HomeSlotName#key()}, e.g. "intro". */
    @Id
    @Column(length = 50)
    private String slot;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "image_id")
    private Image image;

    @Column(nullable = false)
    private Instant updatedAt;

    protected HomeSlot() {
    }

    public HomeSlot(HomeSlotName slot) {
        this.slot = slot.key();
    }

    @PrePersist
    @PreUpdate
    void touch() {
        updatedAt = Instant.now();
    }

    public String getSlot() { return slot; }
    public Image getImage() { return image; }
    public void setImage(Image image) { this.image = image; }
    public Instant getUpdatedAt() { return updatedAt; }
}
