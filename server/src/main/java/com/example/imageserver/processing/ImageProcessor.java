package com.example.imageserver.processing;

import com.example.imageserver.common.BadRequestException;
import net.coobird.thumbnailator.Thumbnails;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

/**
 * Analyzes and processes an uploaded image:
 * <ul>
 *     <li>checks the type based on the content, and the size in pixels</li>
 *     <li>reads EXIF (date taken, camera, orientation) and removes the GPS location</li>
 *     <li>determines width/height, average color and a blurhash placeholder</li>
 *     <li>creates a thumbnail and a medium-sized version, correctly rotated according to EXIF,
 *     plus WebP/AVIF versions of both when an encoder is available ({@link ImageCodecs})</li>
 *     <li>converts HEIC uploads to JPEG when a decoder is available</li>
 *     <li>computes a SHA-256 for duplicate detection</li>
 * </ul>
 */
@Component
public class ImageProcessor {

    private static final Logger log = LoggerFactory.getLogger(ImageProcessor.class);
    private static final float JPEG_QUALITY = 0.85f;

    private final ImageProperties properties;
    private final ImageCodecs codecs;

    public ImageProcessor(ImageProperties properties, ImageCodecs codecs) {
        this.properties = properties;
        this.codecs = codecs;
        // Needed so the WebP/JPEG plugins (TwelveMonkeys) are also found inside a Spring Boot jar
        ImageIO.scanForPlugins();
        ImageIO.setUseCache(false);
    }

    public ProcessedImage process(byte[] upload) {
        if (upload == null || upload.length == 0) {
            throw new BadRequestException("No file (or an empty one) was sent");
        }
        ImageType uploadedType = ImageType.detect(upload).orElseThrow(() -> new BadRequestException(
                "File type is not supported. Allowed: " + supportedTypes()));
        String sha256 = sha256(upload);

        // HEIC: browsers cannot show it and we cannot remove the location from it, so the
        // HEIC itself is never stored. It is converted to a full-size JPEG (with its EXIF data),
        // which is then handled exactly like an uploaded JPEG (GPS removed, variants, ...).
        byte[] bytes = upload;
        ImageType type = uploadedType;
        if (uploadedType == ImageType.HEIC) {
            bytes = heicToJpeg(upload);
            type = ImageType.JPEG;
        }

        ExifData exif = type == ImageType.GIF ? ExifData.NONE : ExifData.read(bytes);
        byte[] original = bytes;
        if (exif.hasGps()) {
            try {
                original = GpsStripper.strip(bytes, type);
            } catch (IOException | RuntimeException e) {
                // Better to reject than to store a file with its location
                log.warn("Could not remove GPS data", e);
                throw new BadRequestException("The location data in this file could not be removed");
            }
        }

        Decoded decoded = decode(bytes);
        int width = exif.swapsDimensions() ? decoded.height() : decoded.width();
        int height = exif.swapsDimensions() ? decoded.width() : decoded.height();

        try {
            Renditions r = render(decoded.image(), exif.orientation());
            BufferedImage tiny = toRgb(fit(r.thumbnail(), 32));
            Blurhash.Result blur = Blurhash.encode(tiny, 4, 3);

            boolean alpha = r.medium().getColorModel().hasAlpha();
            VariantFormat format = alpha ? VariantFormat.PNG : VariantFormat.JPEG;
            return new ProcessedImage(type, uploadedType == ImageType.HEIC ? ImageType.HEIC : null,
                    original, sha256, width, height, blur.averageColor(), blur.hash(), exif,
                    new Variant(encode(r.thumbnail(), format), format),
                    new Variant(encode(r.medium(), format), format),
                    encodeModern(r, codecs.modernFormats()));
        } catch (IOException e) {
            throw new BadRequestException("The file could not be processed as an image");
        }
    }

    /**
     * Creates only the modern (WebP/AVIF) thumbnail and medium versions of a stored original,
     * for images that were uploaded before an encoder was available. Formats that cannot be
     * produced are missing from the result.
     */
    public ModernVariants renderModernVariants(byte[] storedOriginal, Set<VariantFormat> formats) {
        Set<VariantFormat> wanted = EnumSet.noneOf(VariantFormat.class);
        for (VariantFormat f : formats) {
            if (f.isModern() && codecs.canEncode(f)) wanted.add(f);
        }
        if (wanted.isEmpty()) {
            return ModernVariants.NONE;
        }
        ImageType type = ImageType.detect(storedOriginal).orElseThrow(() -> new BadRequestException(
                "The stored file is not a supported image"));
        if (type == ImageType.HEIC) {
            throw new BadRequestException("The stored file is a HEIC image");
        }
        ExifData exif = type == ImageType.GIF ? ExifData.NONE : ExifData.read(storedOriginal);
        try {
            return encodeModern(render(decode(storedOriginal).image(), exif.orientation()), wanted);
        } catch (IOException e) {
            throw new BadRequestException("The file could not be processed as an image");
        }
    }

    /** The image types accepted on this server (HEIC only with a decoder). */
    public String supportedTypes() {
        return ImageType.supported() + (codecs.canDecodeHeic() ? ", " + ImageType.HEIC.contentType() : "");
    }

    private byte[] heicToJpeg(byte[] heic) {
        if (!codecs.canDecodeHeic()) {
            throw new BadRequestException("HEIC images are not supported on this server (install libheif)");
        }
        try {
            return codecs.heicToJpeg(heic);
        } catch (IOException e) {
            log.warn("Could not convert HEIC image: {}", e.getMessage());
            throw new BadRequestException("The HEIC image could not be converted (corrupt or unsupported?)");
        }
    }

    private record Renditions(BufferedImage medium, BufferedImage thumbnail) {
    }

    private Renditions render(BufferedImage decoded, int orientation) throws IOException {
        BufferedImage medium = applyOrientation(fit(decoded, properties.mediumSize()), orientation);
        BufferedImage thumb = fit(medium, properties.thumbnailSize());
        return new Renditions(medium, thumb);
    }

    /**
     * WebP/AVIF versions. These are optional: an encoder failure is logged and that format is
     * simply left out, the upload itself never fails because of it.
     */
    private ModernVariants encodeModern(Renditions r, Set<VariantFormat> formats) {
        Map<VariantFormat, Variant> thumbs = new EnumMap<>(VariantFormat.class);
        Map<VariantFormat, Variant> mediums = new EnumMap<>(VariantFormat.class);
        for (VariantFormat format : formats) {
            try {
                Variant thumb = new Variant(codecs.encode(r.thumbnail(), format), format);
                Variant medium = new Variant(codecs.encode(r.medium(), format), format);
                thumbs.put(format, thumb);
                mediums.put(format, medium);
            } catch (IOException | RuntimeException e) {
                log.warn("Could not create the {} variants, serving the other formats instead: {}",
                        format, e.getMessage());
            }
        }
        return new ModernVariants(thumbs, mediums);
    }

    // ---------- decoding ----------

    private record Decoded(BufferedImage image, int width, int height) {
    }

    private Decoded decode(byte[] bytes) {
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) {
                throw new BadRequestException("The file could not be read as an image");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(in, true, true);
                int w = reader.getWidth(0);
                int h = reader.getHeight(0);
                if ((long) w * h > properties.maxPixels()) {
                    throw new BadRequestException("Image is too large (%dx%d pixels, at most %d megapixels)"
                            .formatted(w, h, properties.maxPixels() / 1_000_000));
                }
                // Read large photos downscaled right away: saves a lot of memory and time
                ImageReadParam param = reader.getDefaultReadParam();
                int sub = Math.max(1, Math.max(w, h) / (properties.mediumSize() * 2));
                if (sub > 1) {
                    param.setSourceSubsampling(sub, sub, 0, 0);
                }
                return new Decoded(reader.read(0, param), w, h);
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException e) {
            if (e instanceof BadRequestException bre) throw bre;
            throw new BadRequestException("The file could not be read as an image (corrupt?)");
        }
    }

    // ---------- scaling, rotating, encoding ----------

    /** Scales so the longest side is at most {@code size}; never upscales. */
    private static BufferedImage fit(BufferedImage img, int size) throws IOException {
        if (Math.max(img.getWidth(), img.getHeight()) <= size) {
            return img;
        }
        return Thumbnails.of(img).size(size, size).keepAspectRatio(true).asBufferedImage();
    }

    /** Applies the EXIF orientation so the pixels are "upright". */
    static BufferedImage applyOrientation(BufferedImage src, int orientation) {
        if (orientation <= 1 || orientation > 8) {
            return src;
        }
        int w = src.getWidth();
        int h = src.getHeight();
        boolean swap = orientation >= 5;
        int type = src.getColorModel().hasAlpha() ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB;
        BufferedImage dst = new BufferedImage(swap ? h : w, swap ? w : h, type);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int nx, ny;
                switch (orientation) {
                    case 2 -> { nx = w - 1 - x; ny = y; }            // mirror horizontally
                    case 3 -> { nx = w - 1 - x; ny = h - 1 - y; }    // 180°
                    case 4 -> { nx = x; ny = h - 1 - y; }            // mirror vertically
                    case 5 -> { nx = y; ny = x; }                    // transpose
                    case 6 -> { nx = h - 1 - y; ny = x; }            // 90° clockwise
                    case 7 -> { nx = h - 1 - y; ny = w - 1 - x; }    // transverse
                    default -> { nx = y; ny = w - 1 - x; }           // 8: 90° counter-clockwise
                }
                dst.setRGB(nx, ny, src.getRGB(x, y));
            }
        }
        return dst;
    }

    private static BufferedImage toRgb(BufferedImage img) {
        if (img.getType() == BufferedImage.TYPE_INT_RGB) {
            return img;
        }
        BufferedImage rgb = new BufferedImage(img.getWidth(), img.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = rgb.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, img.getWidth(), img.getHeight());
        g.drawImage(img, 0, 0, null);
        g.dispose();
        return rgb;
    }

    private static byte[] encode(BufferedImage img, VariantFormat format) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (format == VariantFormat.PNG) {
            ImageIO.write(img, "png", out);
            return out.toByteArray();
        }
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        try (ImageOutputStream ios = ImageIO.createImageOutputStream(out)) {
            writer.setOutput(ios);
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(JPEG_QUALITY);
            writer.write(null, new IIOImage(toRgb(img), null, null), param);
        } finally {
            writer.dispose();
        }
        return out.toByteArray();
    }

    static String sha256(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---------- result ----------

    public enum VariantFormat {
        JPEG("image/jpeg", "jpg"),
        PNG("image/png", "png"),
        /** Optional, see {@link ImageCodecs}. */
        WEBP("image/webp", "webp"),
        /** Optional, see {@link ImageCodecs}. */
        AVIF("image/avif", "avif");

        private final String contentType;
        private final String extension;

        VariantFormat(String contentType, String extension) {
            this.contentType = contentType;
            this.extension = extension;
        }

        public String contentType() { return contentType; }
        public String extension() { return extension; }

        /** WebP/AVIF: stored in addition to the JPEG/PNG version, only when an encoder exists. */
        public boolean isModern() {
            return this == WEBP || this == AVIF;
        }

        public static VariantFormat fromKey(String key) {
            if (key != null) {
                for (VariantFormat f : values()) {
                    if (key.endsWith("." + f.extension)) return f;
                }
            }
            return JPEG;
        }
    }

    public record Variant(byte[] data, VariantFormat format) {
    }

    /** WebP/AVIF versions of the thumbnail and medium size, per format (only those that could be made). */
    public record ModernVariants(Map<VariantFormat, Variant> thumbnails, Map<VariantFormat, Variant> mediums) {
        public static final ModernVariants NONE = new ModernVariants(Map.of(), Map.of());
    }

    /**
     * @param type          type of the stored original (a HEIC upload is stored as JPEG)
     * @param convertedFrom the uploaded type if it was converted (HEIC), otherwise null
     * @param original      the original to store (without GPS data)
     * @param sha256        hash of the file as it was uploaded
     * @param modern        optional WebP/AVIF versions of the thumbnail and medium size
     */
    public record ProcessedImage(ImageType type, ImageType convertedFrom, byte[] original, String sha256,
                                 int width, int height, String dominantColor, String blurhash, ExifData exif,
                                 Variant thumbnail, Variant medium, ModernVariants modern) {
    }
}
