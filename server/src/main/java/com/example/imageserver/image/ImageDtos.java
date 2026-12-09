package com.example.imageserver.image;

import io.swagger.v3.oas.annotations.media.Schema;
import com.example.imageserver.character.CharacterDtos.CharacterSummary;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public final class ImageDtos {

    private ImageDtos() {
    }

    /**
     * Metadata of an image. Used as multipart form fields when uploading (POST)
     * and as a JSON body when updating (PUT). PUT replaces everything,
     * including the tags and characters: omitting them means "none".
     */
    public record ImageRequest(
            @NotBlank(message = "Name is required")
            @Size(max = 200, message = "Name must be at most 200 characters")
            String name,

            @Size(max = 2000, message = "Description must be at most 2000 characters")
            String description,

            @Size(max = 200, message = "Artist must be at most 200 characters")
            String artist,

            /**
             * The characters shown in the image (at most 50); omitted/empty = none.
             * With multipart: multiple 'characterIds' fields or "id1,id2".
             */
            @Size(max = 50, message = "At most 50 characters per image")
            List<UUID> characterIds,

            /** E.g. ["sea", "evening"]. With multipart: multiple 'tags' fields or "sea,evening". */
            List<String> tags
    ) {
    }

    public record ImageResponse(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String name,
            String description,
            String artist,
            /** Sorted by name; empty when no character is linked. */
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<CharacterSummary> characters,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<String> tags,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean favorite,
            /** Original file, usable in an <img src>. */
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String url,
            /** At most 1200px (longest side), for detail views. */
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String mediumUrl,
            /** At most 400px (longest side), for lists and grids. */
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String thumbnailUrl,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String contentType,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long fileSize,
            String originalFilename,
            /** Dimensions of the original, upright (EXIF orientation applied). */
            Integer width,
            Integer height,
            /** Average color (#rrggbb), e.g. as a background while loading. */
            String dominantColor,
            /** Blurhash placeholder (https://blurha.sh). */
            String blurhash,
            /** Date taken from EXIF (local camera time, without time zone). */
            LocalDateTime takenAt,
            String cameraMake,
            String cameraModel,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant createdAt,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant updatedAt
    ) {
    }

    /**
     * Search and filter options for the list view and the random image.
     *
     * @param search        searches (part of) the name, case-insensitive
     * @param artist        searches (part of) the artist
     * @param characterId   only images showing ANY of these characters (repeatable: characterId=a&characterId=b)
     * @param noCharacter   true = only images without any character
     * @param tags          image must have all of these tags, e.g. tags=sea,evening
     * @param favorite      true = only favorites
     * @param camera        searches camera make and model
     * @param createdFrom   uploaded on or after this date (yyyy-MM-dd)
     * @param createdTo     uploaded on or before this date (yyyy-MM-dd)
     * @param takenFrom     taken on or after this date (EXIF, yyyy-MM-dd)
     * @param takenTo       taken on or before this date (EXIF, yyyy-MM-dd)
     */
    public record ImageSearch(
            String search,
            String artist,
            List<UUID> characterId,
            Boolean noCharacter,
            List<String> tags,
            Boolean favorite,
            String camera,
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate createdFrom,
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate createdTo,
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate takenFrom,
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate takenTo
    ) {
        public ImageSearch withCharacter(UUID id) {
            return new ImageSearch(search, artist, List.of(id), null, tags, favorite, camera,
                    createdFrom, createdTo, takenFrom, takenTo);
        }
    }

    /**
     * The images uploaded just before and just after an image (by upload date), among the images
     * matching the filters. Both lists are ordered closest first.
     */
    public record ImageNeighbors(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<ImageResponse> older,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<ImageResponse> newer
    ) {
    }

    /** Compact representation of an image, e.g. a character's profile image. */
    public record ImageSummary(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String name,
            /** At most 400px (longest side). */
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String thumbnailUrl,
            /** At most 1200px (longest side). */
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String mediumUrl,
            Integer width,
            Integer height,
            String dominantColor,
            String blurhash
    ) {
    }
}
