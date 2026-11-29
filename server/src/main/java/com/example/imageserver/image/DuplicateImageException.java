package com.example.imageserver.image;

import java.util.UUID;

/** The uploaded file is identical (same SHA-256) to an existing image. */
public class DuplicateImageException extends RuntimeException {

    private final UUID existingImageId;

    public DuplicateImageException(UUID existingImageId) {
        super("This image already exists (id " + existingImageId
                + "). Use allowDuplicate=true to save it anyway.");
        this.existingImageId = existingImageId;
    }

    public UUID getExistingImageId() {
        return existingImageId;
    }
}
