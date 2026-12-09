package com.example.imageserver.comment;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

public final class CommentDtos {

    private CommentDtos() {
    }

    /**
     * A new comment.
     *
     * @param name    the name shown with the comment; required for visitors, optional for administrators
     *                (default: their username)
     * @param text    the comment; plain text, line breaks are kept
     * @param website leave empty: a hidden field that only bots fill in (such comments are not saved)
     */
    public record CommentRequest(
            @Size(max = CommentService.MAX_NAME_LENGTH) String name,
            @NotBlank @Size(max = CommentService.MAX_TEXT_LENGTH) String text,
            @Schema(description = "Leave empty (spam trap)") String website
    ) {
    }

    public record CommentResponse(
            @Schema(requiredMode = REQUIRED) UUID id,
            @Schema(requiredMode = REQUIRED) UUID imageId,
            @Schema(requiredMode = REQUIRED) String name,
            @Schema(requiredMode = REQUIRED) String text,
            /** Written by an administrator */
            @Schema(requiredMode = REQUIRED) boolean admin,
            @Schema(requiredMode = REQUIRED) Instant createdAt
    ) {
        static CommentResponse of(Comment c) {
            return new CommentResponse(c.getId(), c.getImageId(), c.getAuthorName(), c.getBody(), c.isAdmin(),
                    c.getCreatedAt());
        }
    }
}
