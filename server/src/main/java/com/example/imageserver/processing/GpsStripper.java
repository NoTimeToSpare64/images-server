package com.example.imageserver.processing;

import org.apache.commons.imaging.Imaging;
import org.apache.commons.imaging.common.ImageMetadata;
import org.apache.commons.imaging.formats.jpeg.JpegImageMetadata;
import org.apache.commons.imaging.formats.jpeg.exif.ExifRewriter;
import org.apache.commons.imaging.formats.jpeg.xmp.JpegXmpRewriter;
import org.apache.commons.imaging.formats.tiff.TiffImageMetadata;
import org.apache.commons.imaging.formats.tiff.constants.ExifTagConstants;
import org.apache.commons.imaging.formats.tiff.constants.TiffDirectoryConstants;
import org.apache.commons.imaging.formats.tiff.write.TiffOutputDirectory;
import org.apache.commons.imaging.formats.tiff.write.TiffOutputSet;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/**
 * Removes location data from the original file without re-compressing
 * the pixels (no quality loss).
 * <ul>
 *     <li>JPEG: only the GPS data is removed; camera, date and orientation are kept.
 *         XMP is removed if it contains GPS.</li>
 *     <li>PNG and WebP: the EXIF and XMP blocks are removed entirely
 *         (cameras rarely write to them, and editing individual fields is not reliable).</li>
 *     <li>GIF has no EXIF.</li>
 * </ul>
 */
final class GpsStripper {

    private GpsStripper() {
    }

    static byte[] strip(byte[] bytes, ImageType type) throws IOException {
        return switch (type) {
            case JPEG -> stripJpeg(bytes);
            case PNG -> stripPng(bytes);
            case WEBP -> stripWebp(bytes);
            case GIF -> bytes;
            case HEIC -> throw new IllegalArgumentException("HEIC is converted to JPEG before it is stored");
        };
    }

    // ---------- JPEG ----------

    private static byte[] stripJpeg(byte[] bytes) throws IOException {
        byte[] result = bytes;
        ImageMetadata metadata = Imaging.getMetadata(bytes);
        if (metadata instanceof JpegImageMetadata jpeg && jpeg.getExif() != null) {
            TiffImageMetadata exif = jpeg.getExif();
            TiffOutputSet original = exif.getOutputSet();
            TiffOutputSet clean = new TiffOutputSet(original.byteOrder);
            for (TiffOutputDirectory dir : original.getDirectories()) {
                if (dir.getType() != TiffDirectoryConstants.DIRECTORY_TYPE_GPS) {
                    clean.addDirectory(dir);
                }
            }
            TiffOutputDirectory root = clean.getRootDirectory();
            if (root != null) {
                root.removeField(ExifTagConstants.EXIF_TAG_GPSINFO);
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream(bytes.length);
            new ExifRewriter().updateExifMetadataLossless(bytes, out, clean);
            result = out.toByteArray();
        }
        String xmp = Imaging.getXmpXml(result);
        if (xmp != null && xmp.contains("GPS")) {
            ByteArrayOutputStream out = new ByteArrayOutputStream(result.length);
            new JpegXmpRewriter().removeXmpXml(result, out);
            result = out.toByteArray();
        }
        return result;
    }

    // ---------- PNG: drop the 'eXIf' and XMP ('iTXt' with keyword XML:com.adobe.xmp) chunks ----------

    private static byte[] stripPng(byte[] bytes) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(bytes.length);
        out.write(bytes, 0, 8); // PNG-signature
        int pos = 8;
        while (pos + 12 <= bytes.length) {
            int length = ByteBuffer.wrap(bytes, pos, 4).getInt();
            if (length < 0 || pos + 12L + length > bytes.length) break;
            String type = new String(bytes, pos + 4, 4, StandardCharsets.US_ASCII);
            boolean drop = type.equals("eXIf")
                    || (type.equals("iTXt") && startsWith(bytes, pos + 8, "XML:com.adobe.xmp"));
            if (!drop) {
                out.write(bytes, pos, 12 + length);
            }
            pos += 12 + length;
        }
        return out.toByteArray();
    }

    // ---------- WebP (RIFF): drop the 'EXIF' and 'XMP ' chunks, update the VP8X flags and RIFF size ----------

    private static byte[] stripWebp(byte[] bytes) {
        ByteArrayOutputStream body = new ByteArrayOutputStream(bytes.length);
        int pos = 12; // "RIFF" + size + "WEBP"
        while (pos + 8 <= bytes.length) {
            String fourcc = new String(bytes, pos, 4, StandardCharsets.US_ASCII);
            int size = ByteBuffer.wrap(bytes, pos + 4, 4).order(ByteOrder.LITTLE_ENDIAN).getInt();
            int padded = size + (size & 1);
            if (size < 0 || pos + 8L + padded > bytes.length) {
                // incomplete last chunk: copy unchanged
                body.write(bytes, pos, bytes.length - pos);
                break;
            }
            if (!fourcc.equals("EXIF") && !fourcc.equals("XMP ")) {
                byte[] chunk = new byte[8 + padded];
                System.arraycopy(bytes, pos, chunk, 0, chunk.length);
                if (fourcc.equals("VP8X") && size >= 1) {
                    chunk[8] &= (byte) ~(0x08 | 0x04); // clear the EXIF and XMP flags
                }
                body.write(chunk, 0, chunk.length);
            }
            pos += 8 + padded;
        }
        byte[] payload = body.toByteArray();
        ByteBuffer out = ByteBuffer.allocate(12 + payload.length).order(ByteOrder.LITTLE_ENDIAN);
        out.put(bytes, 0, 4).putInt(4 + payload.length).put(bytes, 8, 4).put(payload);
        return out.array();
    }

    private static boolean startsWith(byte[] data, int offset, String ascii) {
        byte[] expected = ascii.getBytes(StandardCharsets.US_ASCII);
        if (offset + expected.length > data.length) return false;
        for (int i = 0; i < expected.length; i++) {
            if (data[offset + i] != expected[i]) return false;
        }
        return true;
    }
}
