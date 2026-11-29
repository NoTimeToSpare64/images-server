package com.example.imageserver.storage;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.file.Path;

/**
 * @param location directory in which the image files are stored
 */
@ConfigurationProperties(prefix = "app.storage")
public record StorageProperties(Path location) {

    public StorageProperties {
        if (location == null) {
            location = Path.of("storage", "images");
        }
    }
}
