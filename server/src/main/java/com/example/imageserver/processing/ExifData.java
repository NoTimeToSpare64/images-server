package com.example.imageserver.processing;

import com.drew.imaging.ImageMetadataReader;
import com.drew.imaging.ImageProcessingException;
import com.drew.metadata.Directory;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.ExifIFD0Directory;
import com.drew.metadata.exif.ExifSubIFDDirectory;
import com.drew.metadata.exif.GpsDirectory;
import com.drew.metadata.xmp.XmpDirectory;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

/**
 * The EXIF data we use.
 *
 * @param orientation EXIF orientation 1-8 (1 = normal); phones often store photos
 *                    "on their side" with an orientation tag instead of rotating the pixels
 * @param takenAt     date taken (DateTimeOriginal). EXIF has no time zone, so this is
 *                    the local time as the camera knew it
 * @param hasGps      whether the file contains location data (EXIF GPS or XMP)
 */
public record ExifData(int orientation, LocalDateTime takenAt, String cameraMake, String cameraModel, boolean hasGps) {

    static final ExifData NONE = new ExifData(1, null, null, null, false);

    private static final DateTimeFormatter EXIF_DATE = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss");

    /** Reads EXIF; returns empty values if metadata is missing or unreadable. */
    public static ExifData read(byte[] bytes) {
        Metadata md;
        try {
            md = ImageMetadataReader.readMetadata(new ByteArrayInputStream(bytes), bytes.length);
        } catch (ImageProcessingException | IOException | RuntimeException e) {
            return NONE;
        }

        ExifIFD0Directory ifd0 = md.getFirstDirectoryOfType(ExifIFD0Directory.class);
        ExifSubIFDDirectory sub = md.getFirstDirectoryOfType(ExifSubIFDDirectory.class);

        int orientation = 1;
        if (ifd0 != null && ifd0.containsTag(ExifIFD0Directory.TAG_ORIENTATION)) {
            Integer o = ifd0.getInteger(ExifIFD0Directory.TAG_ORIENTATION);
            if (o != null && o >= 1 && o <= 8) orientation = o;
        }

        LocalDateTime takenAt = parseDate(sub, ExifSubIFDDirectory.TAG_DATETIME_ORIGINAL);
        if (takenAt == null) takenAt = parseDate(sub, ExifSubIFDDirectory.TAG_DATETIME_DIGITIZED);
        if (takenAt == null) takenAt = parseDate(ifd0, ExifIFD0Directory.TAG_DATETIME);

        String make = clean(ifd0 == null ? null : ifd0.getString(ExifIFD0Directory.TAG_MAKE));
        String model = clean(ifd0 == null ? null : ifd0.getString(ExifIFD0Directory.TAG_MODEL));

        return new ExifData(orientation, takenAt, make, model, containsGps(md));
    }

    /** Width and height are swapped for orientations 5-8 (rotated 90°). */
    public boolean swapsDimensions() {
        return orientation >= 5;
    }

    static boolean containsGps(Metadata md) {
        for (GpsDirectory gps : md.getDirectoriesOfType(GpsDirectory.class)) {
            if (gps.getTagCount() > 0) return true;
        }
        for (XmpDirectory xmp : md.getDirectoriesOfType(XmpDirectory.class)) {
            if (xmp.getXmpProperties().keySet().stream().anyMatch(k -> k.contains("GPS"))) return true;
        }
        return false;
    }

    private static LocalDateTime parseDate(Directory dir, int tag) {
        if (dir == null) return null;
        String value = dir.getString(tag);
        if (value == null || value.isBlank() || value.startsWith("0000")) return null;
        try {
            return LocalDateTime.parse(value.trim().substring(0, Math.min(19, value.trim().length())), EXIF_DATE);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static String clean(String s) {
        if (s == null) return null;
        String t = s.replace("\u0000", "").trim();
        if (t.isEmpty()) return null;
        return t.length() > 100 ? t.substring(0, 100) : t;
    }
}
