package com.example.imageserver.character;

import com.example.imageserver.image.ImageDtos.ImageSummary;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class CharacterDtos {

    private CharacterDtos() {
    }

    /**
     * Create or update (PUT replaces everything: omitted aliases mean "no aliases", an omitted
     * profileImageId means "no profile image").
     */
    public record CharacterRequest(
            @NotBlank(message = "Name is required")
            @Size(max = 100, message = "Name must be at most 100 characters")
            String name,

            @Size(max = 2000, message = "Description must be at most 2000 characters")
            String description,

            /**
             * Other names. Trimmed; blank entries, duplicates (case-insensitive) and an alias equal
             * to the name are dropped. At most 20, each at most 100 characters.
             */
            List<String> aliases,

            /** Optional profile picture: the id of an existing image. null = none (the client shows initials). */
            UUID profileImageId
    ) {
    }

    public record CharacterResponse(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String name,
            String description,
            /** Sorted alphabetically (case-insensitive). */
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<String> aliases,
            /** Absent when no profile image was chosen. */
            ImageSummary profileImage,
            /** Number of images showing this character. */
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long imageCount,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant createdAt,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant updatedAt
    ) {
    }

    /** Compact representation of a character, used inside an image. */
    public record CharacterSummary(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String name
    ) {
        public static CharacterSummary from(Character c) {
            return new CharacterSummary(c.getId(), c.getName());
        }
    }
}
