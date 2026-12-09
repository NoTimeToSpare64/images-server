package com.example.imageserver.bulk;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class BulkUploadDtos {

    private BulkUploadDtos() {
    }

    /** Data that applies to all images in the zip (all optional). */
    public record BulkUploadRequest(
            @Size(max = 200, message = "Artist must be at most 200 characters")
            String artist,

            @Size(max = 2000, message = "Description must be at most 2000 characters")
            String description,

            /** Characters shown in all images (at most 50); multipart: multiple 'characterIds' fields or "id1,id2". */
            @Size(max = 50, message = "At most 50 characters per image")
            List<UUID> characterIds,

            /** E.g. ["holiday", "2024"]; multipart: multiple 'tags' fields or "holiday,2024". */
            List<String> tags
    ) {
    }

    public enum ResultStatus {
        /** Image was created */
        CREATED,
        /** An identical file already existed (see existingImageId) */
        DUPLICATE,
        /** Not a (supported) image, too large, or limit reached */
        SKIPPED,
        /** Looked like an image but could not be processed (e.g. corrupt) */
        FAILED
    }

    public record FileResult(
            /** Path of the file in the zip, e.g. "holiday/IMG_001.jpg" */
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String filename,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) ResultStatus status,
            UUID imageId,
            UUID existingImageId,
            String message
    ) {
        static FileResult created(String filename, UUID id) {
            return new FileResult(filename, ResultStatus.CREATED, id, null, null);
        }

        static FileResult duplicate(String filename, UUID existing) {
            return new FileResult(filename, ResultStatus.DUPLICATE, null, existing, "Already exists");
        }

        static FileResult skipped(String filename, String reason) {
            return new FileResult(filename, ResultStatus.SKIPPED, null, null, reason);
        }

        static FileResult failed(String filename, String reason) {
            return new FileResult(filename, ResultStatus.FAILED, null, null, reason);
        }
    }

    public enum JobStatus {
        /** Waiting for a free worker */
        QUEUED,
        /** Being processed */
        RUNNING,
        /** All files processed */
        COMPLETED,
        /** Stopped on request; what was already processed is kept */
        CANCELLED,
        /** Aborted unexpectedly (see error) */
        FAILED;

        public boolean finished() {
            return this == COMPLETED || this == CANCELLED || this == FAILED;
        }
    }

    /**
     * State of a bulk upload. Poll it with GET /api/images/bulk/{id} until
     * {@code status} is COMPLETED, CANCELLED or FAILED.
     */
    public record BulkJobResponse(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) JobStatus status,
            /** Name of the zip file */
            String filename,
            /** Number of files in the zip (excluding directories and system files) */
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int total,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int processed,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int created,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int duplicates,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int skipped,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int failed,
            /** File currently being processed (only while RUNNING) */
            String currentFile,
            /** All files that were not added, with the reason */
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<FileResult> problems,
            /** Error message if status is FAILED */
            String error,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant createdAt,
            Instant startedAt,
            Instant finishedAt
    ) {
    }

    /**
     * Upload limits, so the client can refuse a file before sending it (all sizes in bytes).
     *
     * @param maxZipSize           largest zip file (spring.servlet.multipart.max-file-size)
     * @param maxEntries           most files in one zip
     * @param maxTotalUncompressed largest total size of the images after extraction
     * @param maxImageSize         largest single image, also inside a zip
     */
    public record BulkLimitsResponse(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long maxZipSize,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int maxEntries,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long maxTotalUncompressed,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long maxImageSize
    ) {
    }
}
