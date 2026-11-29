package com.example.imageserver.processing;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

/**
 * Optional modern formats. Every format is feature-detected on startup (see {@link ImageCodecs});
 * these switches can only turn a detected format off, never force one on.
 *
 * @param webp           also store WebP versions of the thumbnail and medium size
 * @param avif           also store AVIF versions of the thumbnail and medium size
 * @param heic           accept HEIC/HEIF uploads (iPhone photos); they are converted to JPEG
 * @param webpQuality    cwebp quality, 0-100
 * @param avifQuality    AVIF quality, 0-100
 * @param heicJpegQuality JPEG quality (0-100) of the full-size JPEG that replaces an uploaded HEIC
 * @param toolTimeout    maximum run time of one external encoder/decoder call
 * @param extraToolPaths directories searched for the command line tools in addition to the PATH
 *                       (an IDE or service started on macOS often lacks Homebrew's directories)
 */
@ConfigurationProperties(prefix = "app.images.formats")
public record ImageFormatProperties(Boolean webp, Boolean avif, Boolean heic,
                                    Integer webpQuality, Integer avifQuality, Integer heicJpegQuality,
                                    Duration toolTimeout, List<Path> extraToolPaths) {

    public ImageFormatProperties {
        if (webp == null) webp = true;
        if (avif == null) avif = true;
        if (heic == null) heic = true;
        if (webpQuality == null) webpQuality = 80;
        if (avifQuality == null) avifQuality = 60;
        if (heicJpegQuality == null) heicJpegQuality = 92;
        if (toolTimeout == null) toolTimeout = Duration.ofSeconds(60);
        if (extraToolPaths == null) extraToolPaths = List.of(Path.of("/opt/homebrew/bin"), Path.of("/usr/local/bin"));
    }

    /** Everything off: no external tools are looked for or used. */
    public static ImageFormatProperties disabled() {
        return new ImageFormatProperties(false, false, false, null, null, null, null, null);
    }
}
