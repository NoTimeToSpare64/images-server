package com.example.imageserver.image;

import com.example.imageserver.common.BadRequestException;
import com.example.imageserver.processing.ImageProcessor.VariantFormat;

import java.util.List;
import java.util.Locale;

/** The explicit {@code format} parameter of {@code /api/images/{id}/file}; overrides the Accept header. */
enum RequestedFormat {
    AVIF(List.of(VariantFormat.AVIF)),
    WEBP(List.of(VariantFormat.WEBP)),
    /** The regular JPEG/PNG version. */
    ORIGINAL(List.of());

    private final List<VariantFormat> formats;

    RequestedFormat(List<VariantFormat> formats) {
        this.formats = formats;
    }

    List<VariantFormat> formats() {
        return formats;
    }

    /** null when absent (= negotiate based on the Accept header). */
    static RequestedFormat parse(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("Unknown format '" + value + "'. Allowed: avif, webp, original");
        }
    }
}
