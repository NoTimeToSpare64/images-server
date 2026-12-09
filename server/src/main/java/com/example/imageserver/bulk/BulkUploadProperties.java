package com.example.imageserver.bulk;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;

import java.time.Duration;

/**
 * Settings for bulk upload.
 *
 * @param maxEntries           maximum number of files in a single zip
 * @param maxTotalUncompressed maximum total size of all images combined after extraction
 * @param parallelJobs         how many zips are processed at the same time; the rest waits in the queue
 * @param queueCapacity        maximum number of zips that may wait in the queue
 * @param keepFinishedJobs     how long the result of a finished upload remains available
 */
@ConfigurationProperties(prefix = "app.bulk")
public record BulkUploadProperties(Integer maxEntries, DataSize maxTotalUncompressed, Integer parallelJobs,
                                   Integer queueCapacity, Duration keepFinishedJobs) {

    public BulkUploadProperties {
        if (maxEntries == null) maxEntries = 5000;
        if (maxTotalUncompressed == null) maxTotalUncompressed = DataSize.ofGigabytes(20);
        if (parallelJobs == null) parallelJobs = 2;
        if (queueCapacity == null) queueCapacity = 10;
        if (keepFinishedJobs == null) keepFinishedJobs = Duration.ofHours(1);
    }
}
