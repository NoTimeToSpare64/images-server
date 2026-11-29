package com.example.imageserver.processing;

import com.example.imageserver.processing.ImageProcessor.VariantFormat;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.IIOImage;
import javax.imageio.stream.ImageOutputStream;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * The optional image formats Java cannot handle by itself, through external command line tools:
 * <ul>
 *     <li><b>WebP encoder</b>: {@code cwebp} on the PATH, otherwise the cwebp binary bundled in the
 *     {@code scrimage-webp} jar (Linux x86-64/aarch64, macOS x86-64/arm64, Windows x64).</li>
 *     <li><b>AVIF encoder</b>: {@code avifenc} (libavif) on the PATH, otherwise {@code sips} on macOS
 *     (macOS 13+ can write AVIF).</li>
 *     <li><b>HEIC decoder</b>: {@code heif-dec} or {@code heif-convert} (libheif) on the PATH,
 *     otherwise {@code sips} on macOS.</li>
 * </ul>
 * Everything is detected once on startup, and every encoder is checked with a real (tiny) encode,
 * so a binary that cannot run on this system (wrong architecture, missing libraries) is not used.
 * A missing tool only means that format is not produced or accepted; nothing else is affected.
 */
@Component
public class ImageCodecs {

    private static final Logger log = LoggerFactory.getLogger(ImageCodecs.class);

    /** Builds the command line that converts {@code in} into {@code out}. */
    @FunctionalInterface
    interface CommandTemplate {
        List<String> command(Path in, Path out);
    }

    /** A detected tool: a description for the logs and how to call it. */
    record Tool(String description, CommandTemplate template) {
    }

    private final Tool webp;
    private final Tool avif;
    private final Tool heic;
    private final Duration timeout;

    @Autowired
    public ImageCodecs(ImageFormatProperties properties) {
        this.timeout = properties.toolTimeout();
        this.webp = properties.webp() ? verifiedEncoder(detectWebp(properties), VariantFormat.WEBP) : null;
        this.avif = properties.avif() ? verifiedEncoder(detectAvif(properties), VariantFormat.AVIF) : null;
        this.heic = properties.heic() ? detectHeic(properties) : null;
        log.info("Image formats - WebP encoder: {}; AVIF encoder: {}; HEIC decoder: {}",
                describe(webp, properties.webp(), "brew install webp / apt install webp"),
                describe(avif, properties.avif(), "brew install libavif / apt install libavif-bin"),
                describe(heic, properties.heic(), "brew install libheif / apt install libheif-examples"));
    }

    private ImageCodecs(Tool webp, Tool avif, Tool heic, Duration timeout) {
        this.webp = webp;
        this.avif = avif;
        this.heic = heic;
        this.timeout = timeout;
    }

    /** No external tools at all (only JPEG/PNG variants, no HEIC). */
    public static ImageCodecs none() {
        return new ImageCodecs(null, null, null, Duration.ofSeconds(60));
    }

    // ---------- what is available ----------

    public boolean canEncode(VariantFormat format) {
        return switch (format) {
            case WEBP -> webp != null;
            case AVIF -> avif != null;
            case JPEG, PNG -> true;
        };
    }

    /** The modern formats (WebP, AVIF) that can be produced on this server. */
    public Set<VariantFormat> modernFormats() {
        Set<VariantFormat> formats = EnumSet.noneOf(VariantFormat.class);
        if (webp != null) formats.add(VariantFormat.WEBP);
        if (avif != null) formats.add(VariantFormat.AVIF);
        return formats;
    }

    public boolean canDecodeHeic() {
        return heic != null;
    }

    // ---------- encoding and decoding ----------

    /** Encodes to WebP or AVIF with the external encoder. */
    public byte[] encode(BufferedImage image, VariantFormat format) throws IOException {
        Tool tool = switch (format) {
            case WEBP -> webp;
            case AVIF -> avif;
            default -> throw new IllegalArgumentException("Not an external format: " + format);
        };
        if (tool == null) {
            throw new IOException("No " + format + " encoder available");
        }
        return encodeWith(tool, image, format);
    }

    /** Converts a HEIC/HEIF file into a full-size JPEG (the primary image, with its EXIF data). */
    public byte[] heicToJpeg(byte[] heicBytes) throws IOException {
        if (heic == null) {
            throw new IOException("No HEIC decoder available");
        }
        Path dir = Files.createTempDirectory("image-heic-");
        try {
            Path in = dir.resolve("input.heic");
            Path out = dir.resolve("output.jpg");
            Files.write(in, heicBytes);
            ExternalTools.run(heic.template().command(in, out), dir, timeout);
            if (!Files.exists(out)) {
                // heif-dec writes output-1.jpg, output-2.jpg, ... for a file with several top-level images
                try (var files = Files.list(dir)) {
                    out = files.filter(p -> p.getFileName().toString().matches("output-1\\.jpe?g"))
                            .findFirst().orElseThrow(() -> new IOException("The HEIC decoder produced no image"));
                }
            }
            byte[] jpeg = Files.readAllBytes(out);
            if (ImageType.detect(jpeg).orElse(null) != ImageType.JPEG) {
                throw new IOException("The HEIC decoder did not produce a JPEG");
            }
            return jpeg;
        } finally {
            ExternalTools.deleteRecursively(dir);
        }
    }

    private byte[] encodeWith(Tool tool, BufferedImage image, VariantFormat format) throws IOException {
        Path dir = Files.createTempDirectory("image-encode-");
        try {
            Path in = dir.resolve("input.png");
            Path out = dir.resolve("output." + format.extension());
            writeFastPng(image, in);
            ExternalTools.run(tool.template().command(in, out), dir, timeout);
            byte[] data = Files.readAllBytes(out);
            if (!hasSignature(data, format)) {
                throw new IOException(tool.description() + " did not produce a valid " + format + " file");
            }
            return data;
        } finally {
            ExternalTools.deleteRecursively(dir);
        }
    }

    /** Lossless intermediate file for the encoders; barely compressed, because it is thrown away. */
    private static void writeFastPng(BufferedImage source, Path target) throws IOException {
        BufferedImage image = source;
        int type = source.getType();
        if (type != BufferedImage.TYPE_INT_RGB && type != BufferedImage.TYPE_INT_ARGB) {
            // e.g. grayscale or custom types from some decoders: give the PNG writer a plain RGB(A) image
            image = new BufferedImage(source.getWidth(), source.getHeight(),
                    source.getColorModel().hasAlpha() ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
            java.awt.Graphics2D g = image.createGraphics();
            g.drawImage(source, 0, 0, null);
            g.dispose();
        }
        ImageWriter writer = ImageIO.getImageWritersByFormatName("png").next();
        try (ImageOutputStream out = ImageIO.createImageOutputStream(target.toFile())) {
            writer.setOutput(out);
            ImageWriteParam param = writer.getDefaultWriteParam();
            if (param.canWriteCompressed()) {
                param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                param.setCompressionQuality(0.8f); // fast deflate
            }
            writer.write(null, new IIOImage(image, null, null), param);
        } finally {
            writer.dispose();
        }
    }

    static boolean hasSignature(byte[] d, VariantFormat format) {
        return switch (format) {
            case WEBP -> d.length >= 12 && ascii(d, 0, 4).equals("RIFF") && ascii(d, 8, 4).equals("WEBP");
            case AVIF -> d.length >= 12 && ascii(d, 4, 4).equals("ftyp")
                    && (ascii(d, 8, 4).equals("avif") || ascii(d, 8, 4).equals("avis"));
            case JPEG -> ImageType.detect(d).orElse(null) == ImageType.JPEG;
            case PNG -> ImageType.detect(d).orElse(null) == ImageType.PNG;
        };
    }

    private static String ascii(byte[] d, int offset, int length) {
        return new String(d, offset, length, StandardCharsets.US_ASCII);
    }

    // ---------- detection ----------

    private Optional<Tool> detectWebp(ImageFormatProperties p) {
        String q = String.valueOf(p.webpQuality());
        Optional<Path> cwebp = ExternalTools.find("cwebp", p.extraToolPaths());
        if (cwebp.isPresent()) {
            String exe = cwebp.get().toString();
            return Optional.of(new Tool("cwebp (" + exe + ")",
                    (in, out) -> List.of(exe, "-quiet", "-q", q, "-metadata", "none", in.toString(), "-o", out.toString())));
        }
        return extractBundledCwebp().map(exe -> new Tool("cwebp (bundled with scrimage-webp)",
                (in, out) -> List.of(exe.toString(), "-quiet", "-q", q, "-metadata", "none", in.toString(), "-o", out.toString())));
    }

    private Optional<Tool> detectAvif(ImageFormatProperties p) {
        int quality = p.avifQuality();
        Optional<Path> avifenc = ExternalTools.find("avifenc", p.extraToolPaths());
        if (avifenc.isPresent()) {
            String exe = avifenc.get().toString();
            boolean hasQualityFlag = supportsQualityFlag(exe);
            // libavif < 1.0 has no -q; it takes quantizers (0 = lossless .. 63 = worst) instead
            String quantizer = String.valueOf(Math.round((100 - quality) * 63 / 100.0));
            return Optional.of(new Tool("avifenc (" + exe + ")", (in, out) -> {
                List<String> cmd = new ArrayList<>(List.of(exe, "--speed", "7"));
                if (hasQualityFlag) {
                    cmd.addAll(List.of("-q", String.valueOf(quality)));
                } else {
                    cmd.addAll(List.of("--min", quantizer, "--max", quantizer));
                }
                cmd.addAll(List.of(in.toString(), out.toString()));
                return cmd;
            }));
        }
        Optional<Path> sips = macSips();
        if (sips.isPresent() && sipsCanWrite(sips.get(), "avif")) {
            String exe = sips.get().toString();
            return Optional.of(new Tool("sips (macOS)", (in, out) -> List.of(exe, "-s", "format", "avif",
                    "-s", "formatOptions", String.valueOf(quality), in.toString(), "--out", out.toString())));
        }
        return Optional.empty();
    }

    private Tool detectHeic(ImageFormatProperties p) {
        String q = String.valueOf(p.heicJpegQuality());
        for (String name : List.of("heif-dec", "heif-convert")) {
            Optional<Path> tool = ExternalTools.find(name, p.extraToolPaths());
            if (tool.isPresent()) {
                String exe = tool.get().toString();
                return new Tool(name + " (" + exe + ")",
                        (in, out) -> List.of(exe, "-q", q, in.toString(), out.toString()));
            }
        }
        return macSips().map(sips -> new Tool("sips (macOS)", (in, out) -> List.of(sips.toString(),
                "-s", "format", "jpeg", "-s", "formatOptions", q, in.toString(), "--out", out.toString()))).orElse(null);
    }

    /** Only keeps an encoder that really produces a valid file on this system. */
    private Tool verifiedEncoder(Optional<Tool> candidate, VariantFormat format) {
        if (candidate.isEmpty()) return null;
        Tool tool = candidate.get();
        try {
            BufferedImage probe = new BufferedImage(16, 16, BufferedImage.TYPE_INT_RGB);
            encodeWith(tool, probe, format);
            return tool;
        } catch (IOException | RuntimeException e) {
            log.warn("{} encoder {} does not work on this system, {} variants are disabled: {}",
                    format, tool.description(), format, e.getMessage());
            return null;
        }
    }

    private boolean supportsQualityFlag(String avifenc) {
        Path dir = null;
        try {
            dir = Files.createTempDirectory("image-avifenc-");
            String help = ExternalTools.run(List.of(avifenc, "--help"), dir, timeout);
            return help.contains("--qcolor") || help.contains(" -q,");
        } catch (IOException e) {
            return false;
        } finally {
            ExternalTools.deleteRecursively(dir);
        }
    }

    private static Optional<Path> macSips() {
        Path sips = Path.of("/usr/bin/sips");
        return ExternalTools.isMacOs() && Files.isExecutable(sips) ? Optional.of(sips) : Optional.empty();
    }

    /** {@code sips --formats} lists e.g. "public.avif  avif  Writable". */
    private boolean sipsCanWrite(Path sips, String extension) {
        Path dir = null;
        try {
            dir = Files.createTempDirectory("image-sips-");
            String formats;
            try {
                formats = ExternalTools.run(List.of(sips.toString(), "--formats"), dir, timeout);
            } catch (IOException e) {
                // some macOS versions exit with 1 after listing the formats
                formats = e.getMessage() == null ? "" : e.getMessage();
            }
            return formats.lines().anyMatch(line -> {
                String[] cols = line.trim().split("\\s+");
                return cols.length >= 3 && cols[1].equalsIgnoreCase(extension) && cols[2].equalsIgnoreCase("Writable");
            });
        } catch (IOException e) {
            return false;
        } finally {
            ExternalTools.deleteRecursively(dir);
        }
    }

    /**
     * Copies the cwebp binary for this OS/architecture out of the scrimage-webp jar into a temporary
     * directory (a binary inside a jar cannot be executed directly).
     */
    private static Optional<Path> extractBundledCwebp() {
        String platform = bundledPlatform();
        if (platform == null) return Optional.empty();
        try {
            String exeName = ExternalTools.isWindows() ? "cwebp.exe" : "cwebp";
            Resource[] candidates = new PathMatchingResourcePatternResolver()
                    .getResources("classpath*:dist_webp_binaries/*/bin/" + exeName);
            for (Resource resource : candidates) {
                String url = resource.getURL().toString();
                if (!url.contains("-" + platform + "/bin/")) continue;
                Path dir = Files.createTempDirectory("image-server-cwebp-");
                dir.toFile().deleteOnExit();
                Path target = dir.resolve(exeName);
                try (InputStream in = resource.getInputStream()) {
                    Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
                }
                target.toFile().deleteOnExit();
                if (!target.toFile().setExecutable(true, true)) {
                    return Optional.empty();
                }
                return Optional.of(target);
            }
        } catch (IOException e) {
            log.warn("Could not extract the bundled cwebp: {}", e.getMessage());
        }
        return Optional.empty();
    }

    /** Directory suffix used by scrimage-webp, e.g. "mac-arm64" or "linux-x86-64". */
    private static String bundledPlatform() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
        boolean arm = arch.equals("aarch64") || arch.equals("arm64");
        boolean x64 = arch.equals("amd64") || arch.equals("x86_64");
        if (os.contains("mac")) return arm ? "mac-arm64" : x64 ? "mac-x86-64" : null;
        if (os.contains("linux")) return arm ? "linux-aarch64" : x64 ? "linux-x86-64" : null;
        if (os.contains("win")) return x64 ? "windows-x64" : null;
        return null;
    }

    private static String describe(Tool tool, boolean enabled, String installHint) {
        if (!enabled) return "disabled";
        return tool != null ? tool.description() : "not available (" + installHint + ")";
    }

    /** Description of the detected tools, e.g. for the health/info endpoints. */
    public String summary() {
        return "webp=" + (webp != null ? webp.description() : "none")
                + ", avif=" + (avif != null ? avif.description() : "none")
                + ", heic=" + (heic != null ? heic.description() : "none");
    }
}
