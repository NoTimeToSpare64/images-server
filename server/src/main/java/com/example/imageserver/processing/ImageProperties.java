package com.example.imageserver.processing;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;

/**
 * @param thumbnailSize longest side of the thumbnail in pixels
 * @param mediumSize    longest side of the medium-sized version in pixels
 * @param maxPixels     maximum number of pixels (width x height) of an upload
 * @param maxFileSize   maximum file size per image (also for images inside a zip)
 */
@ConfigurationProperties(prefix = "app.images")
public record ImageProperties(Integer thumbnailSize, Integer mediumSize, Long maxPixels, DataSize maxFileSize) {

    public ImageProperties {
        if (thumbnailSize == null) thumbnailSize = 400;
        if (mediumSize == null) mediumSize = 1200;
        if (maxPixels == null) maxPixels = 60_000_000L;
        if (maxFileSize == null) maxFileSize = DataSize.ofMegabytes(10);
    }
}
