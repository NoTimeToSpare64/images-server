package com.example.imageserver.analytics;

import com.example.imageserver.image.ImageDtos.ImageSummary;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

public final class AnalyticsDtos {

    private AnalyticsDtos() {
    }

    public enum VisitType { PAGE, IMAGE }

    /**
     * Sent by the client on every page view and every image opened in the viewer.
     *
     * @param path     the page (query string and fragment are ignored)
     * @param imageId  IMAGE only: the image that was opened
     * @param referrer first page view only: the page the visitor came from (only its host is kept)
     */
    public record VisitRequest(
            @NotNull VisitType type,
            @NotNull @Size(max = 2000) String path,
            UUID imageId,
            @Size(max = 2000) String referrer
    ) {
    }

    /**
     * Visitor statistics of a period. "Visitors" are unique visitors per day, added up over the
     * period (a visitor cannot be recognized across days, see VisitorHasher).
     */
    public record AnalyticsResponse(
            @Schema(requiredMode = REQUIRED) LocalDate from,
            @Schema(requiredMode = REQUIRED) LocalDate to,
            @Schema(requiredMode = REQUIRED) Counts totals,
            /** Every day of the period, also days without visits */
            @Schema(requiredMode = REQUIRED) List<DayCounts> days,
            @Schema(requiredMode = REQUIRED) List<PageCount> topPages,
            @Schema(requiredMode = REQUIRED) List<ImageCount> topImages,
            @Schema(requiredMode = REQUIRED) List<NamedCount> referrers,
            @Schema(requiredMode = REQUIRED) List<NamedCount> browsers,
            @Schema(requiredMode = REQUIRED) List<NamedCount> operatingSystems,
            @Schema(requiredMode = REQUIRED) List<NamedCount> devices
    ) {
    }

    public record Counts(
            @Schema(requiredMode = REQUIRED) long pageViews,
            @Schema(requiredMode = REQUIRED) long imageViews,
            @Schema(requiredMode = REQUIRED) long visitors
    ) {
    }

    public record DayCounts(
            @Schema(requiredMode = REQUIRED) LocalDate date,
            @Schema(requiredMode = REQUIRED) long pageViews,
            @Schema(requiredMode = REQUIRED) long imageViews,
            @Schema(requiredMode = REQUIRED) long visitors
    ) {
    }

    public record PageCount(
            @Schema(requiredMode = REQUIRED) String path,
            @Schema(requiredMode = REQUIRED) long views,
            @Schema(requiredMode = REQUIRED) long visitors
    ) {
    }

    /** image is null when the image has been deleted since */
    public record ImageCount(
            @Schema(requiredMode = REQUIRED) UUID imageId,
            ImageSummary image,
            @Schema(requiredMode = REQUIRED) long views,
            @Schema(requiredMode = REQUIRED) long visitors
    ) {
    }

    /** A referrer host, browser, operating system or device type with its number of visitors. */
    public record NamedCount(
            @Schema(requiredMode = REQUIRED) String name,
            @Schema(requiredMode = REQUIRED) long visitors
    ) {
    }
}
