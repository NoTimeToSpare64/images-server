package com.example.imageserver.processing;

import com.example.imageserver.TestImages;
import com.example.imageserver.common.BadRequestException;
import com.example.imageserver.processing.ImageProcessor.ProcessedImage;
import com.example.imageserver.processing.ImageProcessor.VariantFormat;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.nio.charset.StandardCharsets;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Type detection and the behaviour without any external encoders/decoders (no Spring, no database). */
class ImageFormatsUnitTest {

    private final ImageProcessor withoutTools =
            new ImageProcessor(new ImageProperties(null, null, null, null), ImageCodecs.none());

    @Test
    void detectsHeicByItsBrands() {
        assertThat(ImageType.detect(TestImages.heicHeaderOnly())).contains(ImageType.HEIC);
        assertThat(ImageType.detect(ftyp("mif1", "mif1", "heic"))).contains(ImageType.HEIC);
        assertThat(ImageType.detect(ftyp("heix", "mif1"))).contains(ImageType.HEIC);
        assertThat(ImageType.detect(ftyp("msf1", "msf1"))).contains(ImageType.HEIC);
        // AVIF uses the same container, but is not HEIC (and not accepted as upload)
        assertThat(ImageType.detect(ftyp("avif", "mif1", "avif"))).isEmpty();
        assertThat(ImageType.detect(ftyp("mif1", "mif1", "avif"))).isEmpty();
        // MP4 video
        assertThat(ImageType.detect(ftyp("isom", "isom", "mp41"))).isEmpty();
        assertThat(ImageType.supported()).doesNotContain("heic");
    }

    @Test
    void heicIsRejectedWithoutDecoder() {
        assertThatThrownBy(() -> withoutTools.process(TestImages.heicHeaderOnly()))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("HEIC images are not supported on this server (install libheif)");
        assertThat(withoutTools.supportedTypes()).doesNotContain("image/heic");
    }

    @Test
    void withoutEncodersOnlyJpegAndPngVersionsAreMade() {
        ProcessedImage p = withoutTools.process(TestImages.jpeg(Color.RED, 800, 600));
        assertThat(p.thumbnail().format()).isEqualTo(VariantFormat.JPEG);
        assertThat(p.modern().thumbnails()).isEmpty();
        assertThat(p.modern().mediums()).isEmpty();
        assertThat(withoutTools.renderModernVariants(TestImages.png(), Set.of(VariantFormat.WEBP, VariantFormat.AVIF))
                .thumbnails()).isEmpty();
    }

    @Test
    void variantFormatFromKey() {
        assertThat(VariantFormat.fromKey("abc-thumb.webp")).isEqualTo(VariantFormat.WEBP);
        assertThat(VariantFormat.fromKey("abc-medium.avif")).isEqualTo(VariantFormat.AVIF);
        assertThat(VariantFormat.fromKey("abc-medium.png")).isEqualTo(VariantFormat.PNG);
        assertThat(VariantFormat.fromKey("abc-medium.jpg")).isEqualTo(VariantFormat.JPEG);
    }

    private static byte[] ftyp(String major, String... compatible) {
        int size = 16 + 4 * compatible.length;
        byte[] data = new byte[size + 16];
        data[3] = (byte) size;
        System.arraycopy("ftyp".getBytes(StandardCharsets.US_ASCII), 0, data, 4, 4);
        System.arraycopy(major.getBytes(StandardCharsets.US_ASCII), 0, data, 8, 4);
        for (int i = 0; i < compatible.length; i++) {
            System.arraycopy(compatible[i].getBytes(StandardCharsets.US_ASCII), 0, data, 16 + 4 * i, 4);
        }
        return data;
    }
}
