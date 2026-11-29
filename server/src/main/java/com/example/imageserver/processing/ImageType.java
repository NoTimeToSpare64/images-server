package com.example.imageserver.processing;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Optional;
import java.util.Set;

/**
 * Supported image types. The type is determined from the first bytes of the
 * file (magic numbers), not from what the client claims. SVG is deliberately
 * not supported (it can contain scripts).
 *
 * <p>{@link #HEIC} is only an input format, and only when a HEIC decoder is installed
 * (see {@link ImageCodecs}); it is converted to JPEG and never stored as such.</p>
 */
public enum ImageType {
    JPEG("image/jpeg", "jpg"),
    PNG("image/png", "png"),
    GIF("image/gif", "gif"),
    WEBP("image/webp", "webp"),
    /** HEIC/HEIF (e.g. iPhone photos): ISO-BMFF with an 'ftyp' box and a HEIF brand. */
    HEIC("image/heic", "heic");

    private static final Set<String> HEIC_BRANDS = Set.of("heic", "heix", "heim", "heis", "hevc", "hevx");
    /** Generic HEIF brands; also used by AVIF files, which is why the compatible brands are checked. */
    private static final Set<String> HEIF_GENERIC_BRANDS = Set.of("mif1", "msf1");

    private final String contentType;
    private final String extension;

    ImageType(String contentType, String extension) {
        this.contentType = contentType;
        this.extension = extension;
    }

    public String contentType() { return contentType; }
    public String extension() { return extension; }

    public static Optional<ImageType> detect(byte[] h) {
        if (h.length >= 3 && (h[0] & 0xFF) == 0xFF && (h[1] & 0xFF) == 0xD8 && (h[2] & 0xFF) == 0xFF) {
            return Optional.of(JPEG);
        }
        if (h.length >= 8 && startsWith(h, 0, new int[]{0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A})) {
            return Optional.of(PNG);
        }
        if (h.length >= 6 && (startsWith(h, 0, "GIF87a") || startsWith(h, 0, "GIF89a"))) {
            return Optional.of(GIF);
        }
        if (h.length >= 12 && startsWith(h, 0, "RIFF") && startsWith(h, 8, "WEBP")) {
            return Optional.of(WEBP);
        }
        if (isHeic(h)) {
            return Optional.of(HEIC);
        }
        return Optional.empty();
    }

    /**
     * ISO-BMFF 'ftyp' box: size (4 bytes), "ftyp", major brand (4), minor version (4),
     * compatible brands (4 each). AVIF (brand avif/avis) is not HEIC.
     */
    private static boolean isHeic(byte[] h) {
        if (h.length < 16 || !startsWith(h, 4, "ftyp")) {
            return false;
        }
        long boxSize = ((h[0] & 0xFFL) << 24) | ((h[1] & 0xFF) << 16) | ((h[2] & 0xFF) << 8) | (h[3] & 0xFF);
        int end = (int) Math.min(h.length, Math.max(16, Math.min(boxSize, 4096)));
        String major = new String(h, 8, 4, StandardCharsets.US_ASCII);
        if (HEIC_BRANDS.contains(major)) {
            return true;
        }
        boolean heicCompatible = false;
        boolean avifCompatible = false;
        for (int i = 16; i + 4 <= end; i += 4) {
            String brand = new String(h, i, 4, StandardCharsets.US_ASCII);
            heicCompatible |= HEIC_BRANDS.contains(brand);
            avifCompatible |= brand.equals("avif") || brand.equals("avis");
        }
        if (HEIF_GENERIC_BRANDS.contains(major)) {
            return heicCompatible || !avifCompatible;
        }
        return heicCompatible && !avifCompatible && !major.equals("avif") && !major.equals("avis");
    }

    public static Optional<ImageType> fromContentType(String contentType) {
        return Arrays.stream(values()).filter(t -> t.contentType.equalsIgnoreCase(contentType)).findFirst();
    }

    /** The types that are always accepted (HEIC depends on the server, see ImageCodecs). */
    public static String supported() {
        return String.join(", ", Arrays.stream(values()).filter(t -> t != HEIC).map(ImageType::contentType).toList());
    }

    private static boolean startsWith(byte[] data, int offset, String ascii) {
        return startsWith(data, offset, ascii.chars().toArray());
    }

    private static boolean startsWith(byte[] data, int offset, int[] expected) {
        for (int i = 0; i < expected.length; i++) {
            if ((data[offset + i] & 0xFF) != expected[i]) {
                return false;
            }
        }
        return true;
    }
}
