package com.example.imageserver;

import com.drew.imaging.ImageMetadataReader;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.GpsDirectory;
import com.example.imageserver.image.ImageBackfill;
import com.example.imageserver.processing.ImageCodecs;
import com.example.imageserver.processing.ImageProcessor.VariantFormat;
import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Download (Content-Disposition), WebP/AVIF versions with content negotiation, the backfill of
 * missing versions, and HEIC uploads. Tests that need an encoder/decoder are skipped (assumptions)
 * on machines where it is not available.
 */
class ImageFormatsTest extends AbstractApiTest {

    /** What browsers send for images (Chrome/Firefox/Safari with AVIF support). */
    private static final String BROWSER_ACCEPT = "image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8";

    @Autowired
    ImageCodecs codecs;

    @Autowired
    ImageBackfill backfill;

    // ---------- download ----------

    @Test
    void downloadUsesAttachmentWithOriginalFilename() throws Exception {
        String id = idOf(mvc.perform(multipart("/api/images")
                        .file(new MockMultipartFile("file", "holiday photo.jpg", "image/jpeg",
                                TestImages.jpeg(Color.ORANGE, 300, 200)))
                        .param("name", "Holiday"))
                .andExpect(status().isCreated()).andReturn());

        // default: inline, unchanged
        anonymousMvc.perform(get("/api/images/{id}/file", id))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, org.hamcrest.Matchers.startsWith("inline")));

        // download=true: attachment with the original name (public, like every GET)
        String disposition = anonymousMvc.perform(get("/api/images/{id}/file", id).param("download", "true"))
                .andExpect(status().isOk())
                .andExpect(content().contentType("image/jpeg"))
                .andReturn().getResponse().getHeader(HttpHeaders.CONTENT_DISPOSITION);
        assertThat(disposition).startsWith("attachment;").contains("filename=\"holiday photo.jpg\"")
                .contains("filename*=UTF-8''holiday%20photo.jpg");
    }

    @Test
    void downloadFilenameIsUtf8EncodedOrFallsBackToName() throws Exception {
        String unicode = idOf(mvc.perform(multipart("/api/images")
                        .file(new MockMultipartFile("file", "zée ☀.png", "image/png", TestImages.png()))
                        .param("name", "Sun"))
                .andExpect(status().isCreated()).andReturn());
        String disposition = mvc.perform(get("/api/images/{id}/file", unicode).param("download", "true"))
                .andReturn().getResponse().getHeader(HttpHeaders.CONTENT_DISPOSITION);
        assertThat(disposition).startsWith("attachment;").contains("filename*=UTF-8''z%C3%A9e%20%E2%98%80.png");

        // no original file name: "<name>.<ext>"
        String nameless = idOf(mvc.perform(multipart("/api/images")
                        .file(new MockMultipartFile("file", "", "image/png", TestImages.png()))
                        .param("name", "Sea view"))
                .andExpect(status().isCreated()).andReturn());
        disposition = mvc.perform(get("/api/images/{id}/file", nameless).param("download", "true"))
                .andReturn().getResponse().getHeader(HttpHeaders.CONTENT_DISPOSITION);
        assertThat(disposition).startsWith("attachment;").contains("filename=\"Sea view.png\"");
    }

    // ---------- WebP/AVIF versions and content negotiation ----------

    @Test
    void modernVersionsAreStoredAndNegotiated() throws Exception {
        assumeTrue(codecs.canEncode(VariantFormat.WEBP) || codecs.canEncode(VariantFormat.AVIF),
                "no WebP/AVIF encoder on this machine");
        String id = upload("Red", TestImages.jpeg(new Color(200, 30, 30), 2000, 1000));
        int modern = codecs.modernFormats().size();
        assertThat(allStoredFiles()).as("original + JPEG versions + 2 per modern format").hasSize(3 + 2 * modern);
        assertThat(jdbc.queryForMap("select thumbnail_webp_key, medium_webp_key, thumbnail_avif_key, medium_avif_key from images"))
                .satisfies(row -> {
                    if (codecs.canEncode(VariantFormat.WEBP)) {
                        assertThat((String) row.get("thumbnail_webp_key")).endsWith("-thumb.webp");
                        assertThat((String) row.get("medium_webp_key")).endsWith("-medium.webp");
                    }
                    if (codecs.canEncode(VariantFormat.AVIF)) {
                        assertThat((String) row.get("thumbnail_avif_key")).endsWith("-thumb.avif");
                        assertThat((String) row.get("medium_avif_key")).endsWith("-medium.avif");
                    }
                });

        String best = codecs.canEncode(VariantFormat.AVIF) ? "image/avif" : "image/webp";
        expectFile(id, "thumbnail", BROWSER_ACCEPT, null, best, true);
        expectFile(id, "medium", BROWSER_ACCEPT, null, best, true);
        // no explicit modern type (curl, old browsers): JPEG; wildcards do not count
        expectFile(id, "thumbnail", "*/*", null, "image/jpeg", true);
        expectFile(id, "thumbnail", null, null, "image/jpeg", true);
        expectFile(id, "thumbnail", "image/avif;q=0,image/webp", null,
                codecs.canEncode(VariantFormat.WEBP) ? "image/webp" : "image/jpeg", true);
        // the original is always served as uploaded, independent of Accept
        expectFile(id, "original", BROWSER_ACCEPT, null, "image/jpeg", false);
        expectFile(id, "original", BROWSER_ACCEPT, "webp", "image/jpeg", false);

        if (codecs.canEncode(VariantFormat.WEBP)) {
            expectFile(id, "thumbnail", "image/webp,*/*", null, "image/webp", true);
            // explicit format overrides the Accept header (and does not vary by it)
            expectFile(id, "medium", BROWSER_ACCEPT, "webp", "image/webp", false);
            byte[] webp = mvc.perform(get("/api/images/{id}/file", id).param("size", "thumbnail").param("format", "webp"))
                    .andReturn().getResponse().getContentAsByteArray();
            BufferedImage thumb = TestImages.read(webp); // TwelveMonkeys can read WebP
            assertThat(thumb.getWidth()).isEqualTo(400);
            assertThat(thumb.getHeight()).isEqualTo(200);
        }
        if (codecs.canEncode(VariantFormat.AVIF)) {
            expectFile(id, "thumbnail", "image/webp,*/*", "avif", "image/avif", false);
            byte[] avif = mvc.perform(get("/api/images/{id}/file", id).param("size", "medium").param("format", "avif"))
                    .andReturn().getResponse().getContentAsByteArray();
            assertThat(new String(avif, 4, 8, StandardCharsets.US_ASCII)).isEqualTo("ftypavif");
        }
        expectFile(id, "thumbnail", BROWSER_ACCEPT, "original", "image/jpeg", false);

        // long-lived caching with the right ?v= still applies to negotiated responses
        String thumbnailUrl = JsonPath.read(mvc.perform(get("/api/images/{id}", id)).andReturn()
                .getResponse().getContentAsString(), "$.thumbnailUrl");
        String v = thumbnailUrl.substring(thumbnailUrl.indexOf("v=") + 2);
        mvc.perform(get("/api/images/{id}/file", id).param("size", "thumbnail").param("v", v)
                        .header(HttpHeaders.ACCEPT, BROWSER_ACCEPT))
                .andExpect(content().contentType(best))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "max-age=31536000, public, immutable"))
                .andExpect(header().stringValues(HttpHeaders.VARY, org.hamcrest.Matchers.hasItem("Accept")));

        // deleting removes every version
        mvc.perform(delete("/api/images/{id}", id)).andExpect(status().isNoContent());
        assertThat(allStoredFiles()).isEmpty();
    }

    @Test
    void fallsBackToJpegWhenNoModernVersionExists() throws Exception {
        String id = upload("Plain", TestImages.jpeg(Color.GREEN, 800, 600));
        removeModernVersions();

        expectFile(id, "thumbnail", BROWSER_ACCEPT, null, "image/jpeg", true);
        expectFile(id, "medium", BROWSER_ACCEPT, null, "image/jpeg", true);
        // an explicitly requested version that does not exist: the regular version, not a 404
        expectFile(id, "thumbnail", BROWSER_ACCEPT, "avif", "image/jpeg", false);
        expectFile(id, "medium", BROWSER_ACCEPT, "webp", "image/jpeg", false);
        // transparent images keep their PNG
        String alpha = upload("Alpha", TestImages.pngWithAlpha(300, 200));
        removeModernVersions();
        expectFile(alpha, "thumbnail", BROWSER_ACCEPT, null, "image/png", true);

        mvc.perform(get("/api/images/{id}/file", id).param("size", "thumbnail").param("format", "gif"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Unknown format 'gif'. Allowed: avif, webp, original"));
    }

    @Test
    void backfillCreatesMissingVersions() throws Exception {
        assumeTrue(!codecs.modernFormats().isEmpty(), "no WebP/AVIF encoder on this machine");
        String id = upload("Old", TestImages.jpeg(Color.MAGENTA, 1600, 1200));
        removeModernVersions();
        assertThat(allStoredFiles()).hasSize(3);

        assertThat(backfill.generateMissingVariants()).isEqualTo(1);

        assertThat(allStoredFiles()).hasSize(3 + 2 * codecs.modernFormats().size());
        String best = codecs.canEncode(VariantFormat.AVIF) ? "image/avif" : "image/webp";
        expectFile(id, "thumbnail", BROWSER_ACCEPT, null, best, true);
        expectFile(id, "medium", BROWSER_ACCEPT, null, best, true);
        // nothing left to do
        assertThat(backfill.generateMissingVariants()).isZero();
    }

    // ---------- HEIC ----------

    @Test
    void heicIsConvertedToJpegWithoutLocation() throws Exception {
        assumeTrue(codecs.canDecodeHeic(), "no HEIC decoder on this machine");
        byte[] heic = TestImages.heicFrom(TestImages.jpegWithExif(640, 480, 1, true));
        assumeTrue(heic != null, "cannot create a HEIC test file on this machine (needs macOS sips)");
        assertThat(hasGps(heic)).as("test file has a location").isTrue();

        String id = idOf(mvc.perform(multipart("/api/images")
                        .file(new MockMultipartFile("file", "IMG_0001.HEIC", "image/heic", heic))
                        .param("name", "iPhone"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.contentType").value("image/jpeg"))
                .andExpect(jsonPath("$.originalFilename").value("IMG_0001.HEIC"))
                .andExpect(jsonPath("$.width").value(640))
                .andExpect(jsonPath("$.height").value(480))
                .andReturn());

        MvcResult original = mvc.perform(get("/api/images/{id}/file", id).param("download", "true"))
                .andExpect(status().isOk())
                .andExpect(content().contentType("image/jpeg"))
                .andReturn();
        assertThat(original.getResponse().getHeader(HttpHeaders.CONTENT_DISPOSITION))
                .startsWith("attachment;").contains("filename=\"IMG_0001.jpg\"");
        byte[] stored = original.getResponse().getContentAsByteArray();
        assertThat(stored[0] & 0xFF).isEqualTo(0xFF);
        assertThat(hasGps(stored)).as("no location in the stored JPEG").isFalse();
        assertThat(allStoredFiles()).noneMatch(p -> p.toString().endsWith(".heic"));

        // the same HEIC again is a duplicate (hash of the uploaded file)
        mvc.perform(multipart("/api/images")
                        .file(new MockMultipartFile("file", "IMG_0001.HEIC", "image/heic", heic))
                        .param("name", "iPhone again"))
                .andExpect(status().isConflict());
    }

    @Test
    void heicOrientationIsApplied() throws Exception {
        assumeTrue(codecs.canDecodeHeic(), "no HEIC decoder on this machine");
        // 640x480 pixels with EXIF orientation 6 (rotated 90°): upright it is 480x640
        byte[] heic = TestImages.heicFrom(TestImages.jpegWithExif(640, 480, 6, false));
        assumeTrue(heic != null, "cannot create a HEIC test file on this machine (needs macOS sips)");
        String id = upload("Rotated", heic);
        mvc.perform(get("/api/images/{id}", id))
                .andExpect(jsonPath("$.width").value(480))
                .andExpect(jsonPath("$.height").value(640));
        BufferedImage medium = TestImages.read(mvc.perform(get("/api/images/{id}/file", id).param("size", "medium"))
                .andReturn().getResponse().getContentAsByteArray());
        assertThat(medium.getWidth()).isEqualTo(480);
        assertThat(medium.getHeight()).isEqualTo(640);
    }

    @Test
    void heicInsideZipIsAccepted() throws Exception {
        assumeTrue(codecs.canDecodeHeic(), "no HEIC decoder on this machine");
        byte[] heic = TestImages.heicFrom(TestImages.jpeg(Color.CYAN, 320, 240));
        assumeTrue(heic != null, "cannot create a HEIC test file on this machine (needs macOS sips)");

        ByteArrayOutputStream zipBytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(zipBytes)) {
            zip.putNextEntry(new ZipEntry("IMG_0002.heic"));
            zip.write(heic);
            zip.closeEntry();
        }
        String jobId = JsonPath.read(mvc.perform(multipart("/api/images/bulk")
                        .file(new MockMultipartFile("file", "phone.zip", "application/zip", zipBytes.toByteArray())))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString(), "$.id");
        DocumentContext job = waitForJob(jobId);
        assertThat(job.read("$.created", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select content_type from images", String.class)).isEqualTo("image/jpeg");
    }

    // ---------- helpers ----------

    private void expectFile(String id, String size, String accept, String format,
                            String expectedType, boolean variesByAccept) throws Exception {
        var request = get("/api/images/{id}/file", id).param("size", size);
        if (accept != null) request.header(HttpHeaders.ACCEPT, accept);
        if (format != null) request.param("format", format);
        var response = mvc.perform(request)
                .andExpect(status().isOk())
                .andExpect(content().contentType(expectedType))
                .andReturn().getResponse();
        String vary = String.join(",", response.getHeaders(HttpHeaders.VARY));
        if (variesByAccept) {
            assertThat(vary).as("Vary for %s %s %s", size, accept, format).contains("Accept");
        } else {
            assertThat(vary).as("Vary for %s %s %s", size, accept, format).doesNotContain("Accept");
        }
    }

    /** Simulates images processed before an encoder was available. */
    private void removeModernVersions() throws Exception {
        jdbc.update("update images set thumbnail_webp_key = null, medium_webp_key = null, "
                + "thumbnail_avif_key = null, medium_avif_key = null");
        for (var p : allStoredFiles()) {
            String name = p.getFileName().toString();
            if (name.endsWith(".webp") || name.endsWith(".avif")) Files.delete(p);
        }
    }

    private DocumentContext waitForJob(String id) throws Exception {
        long deadline = System.currentTimeMillis() + 60_000;
        while (true) {
            DocumentContext job = JsonPath.parse(mvc.perform(get("/api/images/bulk/{id}", id))
                    .andReturn().getResponse().getContentAsString());
            if (List.of("COMPLETED", "CANCELLED", "FAILED").contains(job.read("$.status", String.class))) {
                return job;
            }
            if (System.currentTimeMillis() > deadline) throw new AssertionError("bulk upload did not finish");
            Thread.sleep(50);
        }
    }

    private static boolean hasGps(byte[] bytes) throws Exception {
        Metadata md = ImageMetadataReader.readMetadata(new ByteArrayInputStream(bytes));
        GpsDirectory gps = md.getFirstDirectoryOfType(GpsDirectory.class);
        return gps != null && gps.getGeoLocation() != null;
    }
}
