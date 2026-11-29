package com.example.imageserver;

import org.apache.commons.imaging.formats.jpeg.exif.ExifRewriter;
import org.apache.commons.imaging.formats.tiff.constants.ExifTagConstants;
import org.apache.commons.imaging.formats.tiff.constants.TiffTagConstants;
import org.apache.commons.imaging.formats.tiff.write.TiffOutputDirectory;
import org.apache.commons.imaging.formats.tiff.write.TiffOutputSet;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Creates real (small) images for the tests. Every call returns a unique file. */
public final class TestImages {

    private static final AtomicInteger COUNTER = new AtomicInteger();

    private TestImages() {
    }

    public static byte[] png() {
        return png(nextColor(), 64, 48);
    }

    public static byte[] png(Color color, int width, int height) {
        return write(solid(color, width, height, BufferedImage.TYPE_INT_RGB), "png");
    }

    /** PNG with transparency. */
    public static byte[] pngWithAlpha(int width, int height) {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(0, 128, 255, 128));
        g.fillRect(0, 0, width / 2, height);
        g.dispose();
        return write(img, "png");
    }

    public static byte[] gif() {
        return write(solid(nextColor(), 32, 32, BufferedImage.TYPE_INT_RGB), "gif");
    }

    public static byte[] jpeg(Color color, int width, int height) {
        return write(solid(color, width, height, BufferedImage.TYPE_INT_RGB), "jpg");
    }

    /** JPEG with EXIF: camera, date taken, orientation and optionally GPS (Amsterdam). */
    public static byte[] jpegWithExif(int width, int height, int orientation, boolean withGps) {
        byte[] jpeg = jpeg(nextColor(), width, height);
        try {
            TiffOutputSet exif = new TiffOutputSet();
            TiffOutputDirectory root = exif.getOrCreateRootDirectory();
            root.add(TiffTagConstants.TIFF_TAG_MAKE, "Canon");
            root.add(TiffTagConstants.TIFF_TAG_MODEL, "EOS R6");
            root.add(TiffTagConstants.TIFF_TAG_ORIENTATION, (short) orientation);
            exif.getOrCreateExifDirectory().add(ExifTagConstants.EXIF_TAG_DATE_TIME_ORIGINAL, "2024:07:14 21:35:10");
            if (withGps) {
                exif.setGpsInDegrees(4.9041, 52.3676);
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            new ExifRewriter().updateExifMetadataLossy(jpeg, out, exif);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Converts an image to HEIC with macOS's {@code sips}; null when that is not possible
     * (not macOS), so tests can skip with an assumption.
     */
    public static byte[] heicFrom(byte[] image) {
        Path sips = Path.of("/usr/bin/sips");
        if (!System.getProperty("os.name", "").toLowerCase().contains("mac") || !Files.isExecutable(sips)) {
            return null;
        }
        Path dir = null;
        try {
            dir = Files.createTempDirectory("test-heic-");
            Path in = dir.resolve("in.jpg");
            Path out = dir.resolve("out.heic");
            Files.write(in, image);
            Process p = new ProcessBuilder(sips.toString(), "-s", "format", "heic", in.toString(), "--out", out.toString())
                    .redirectErrorStream(true).redirectOutput(dir.resolve("log.txt").toFile()).start();
            if (!p.waitFor(30, TimeUnit.SECONDS) || p.exitValue() != 0 || !Files.exists(out)) {
                return null;
            }
            return Files.readAllBytes(out);
        } catch (IOException e) {
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } finally {
            if (dir != null) {
                try (var files = Files.list(dir)) {
                    for (Path f : files.toList()) Files.deleteIfExists(f);
                    Files.deleteIfExists(dir);
                } catch (IOException ignored) {
                    // temp files
                }
            }
        }
    }

    /** Just the start of a HEIC file (enough for type detection, not a decodable image). */
    public static byte[] heicHeaderOnly() {
        byte[] data = new byte[64];
        byte[] ftyp = {0, 0, 0, 0x18, 'f', 't', 'y', 'p', 'h', 'e', 'i', 'c', 0, 0, 0, 0,
                'm', 'i', 'f', '1', 'h', 'e', 'i', 'c'};
        System.arraycopy(ftyp, 0, data, 0, ftyp.length);
        return data;
    }

    public static BufferedImage read(byte[] bytes) {
        try {
            return ImageIO.read(new ByteArrayInputStream(bytes));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Color nextColor() {
        int n = COUNTER.incrementAndGet();
        return new Color((n * 47) % 256, (n * 89) % 256, (n * 151) % 256);
    }

    private static BufferedImage solid(Color color, int width, int height, int type) {
        BufferedImage img = new BufferedImage(width, height, type);
        Graphics2D g = img.createGraphics();
        g.setColor(color);
        g.fillRect(0, 0, width, height);
        g.dispose();
        return img;
    }

    private static byte[] write(BufferedImage img, String format) {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            if (!ImageIO.write(img, format, out)) {
                throw new IllegalStateException("No ImageIO writer for " + format);
            }
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
