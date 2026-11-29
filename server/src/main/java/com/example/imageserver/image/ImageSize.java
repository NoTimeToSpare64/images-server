package com.example.imageserver.image;

import com.example.imageserver.common.BadRequestException;

import java.util.Arrays;
import java.util.Locale;

/** Which version of an image is requested via {@code /api/images/{id}/file?size=...}. */
public enum ImageSize {
    ORIGINAL,
    MEDIUM,
    THUMBNAIL;

    static ImageSize parse(String value) {
        if (value == null || value.isBlank()) {
            return ORIGINAL;
        }
        try {
            return valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("Unknown size '" + value + "'. Allowed: "
                    + String.join(", ", Arrays.stream(values()).map(s -> s.name().toLowerCase(Locale.ROOT)).toList()));
        }
    }
}
