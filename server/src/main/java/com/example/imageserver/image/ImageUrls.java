package com.example.imageserver.image;

import com.example.imageserver.image.ImageDtos.ImageSummary;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

/** The public URLs of an image's files (relative to the current request's host). */
public final class ImageUrls {

    private ImageUrls() {
    }

    /** Original file. */
    public static String original(Image image) {
        return base(image) + "?v=" + version(image);
    }

    /** At most 1200px (longest side). */
    public static String medium(Image image) {
        return base(image) + "?size=medium&v=" + version(image);
    }

    /** At most 400px (longest side). */
    public static String thumbnail(Image image) {
        return base(image) + "?size=thumbnail&v=" + version(image);
    }

    /** Compact representation, e.g. for a character's profile image. Null for null. */
    public static ImageSummary summary(Image image) {
        if (image == null) {
            return null;
        }
        return new ImageSummary(image.getId(), image.getName(), thumbnail(image), medium(image),
                image.getWidth(), image.getHeight(), image.getDominantColor(), image.getBlurhash());
    }

    /**
     * Version for cache busting: only changes when the file is replaced
     * (not when the metadata or favorite flag changes).
     */
    static String version(Image image) {
        String key = image.getStorageKey();
        return key.substring(0, Math.min(8, key.length()));
    }

    private static String base(Image image) {
        return ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/api/images/{id}/file").buildAndExpand(image.getId()).toUriString();
    }
}
