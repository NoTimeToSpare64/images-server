package com.example.imageserver;

import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.util.unit.DataSize;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Bulk upload of a zip file (processed in the background). */
class BulkUploadTest extends AbstractApiTest {

    private static final byte[] PNG_MAGIC = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};

    @Autowired
    private Environment environment;

    @Test
    void limitsForTheUploadDialog() throws Exception {
        // From the configuration in effect (a developer's server/config/application.yml may change them)
        long maxZip = DataSize.parse(environment.getRequiredProperty("spring.servlet.multipart.max-file-size")).toBytes();
        int maxEntries = environment.getRequiredProperty("app.bulk.max-entries", Integer.class);
        long maxTotal = DataSize.parse(environment.getRequiredProperty("app.bulk.max-total-uncompressed")).toBytes();
        long maxImage = DataSize.parse(environment.getRequiredProperty("app.images.max-file-size")).toBytes();
        mvc.perform(get("/api/images/bulk/limits"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.maxZipSize").value(maxZip))
                .andExpect(jsonPath("$.maxEntries").value(maxEntries))
                .andExpect(jsonPath("$.maxTotalUncompressed").value(maxTotal))
                .andExpect(jsonPath("$.maxImageSize").value(maxImage));
        anonymousMvc.perform(get("/api/images/bulk/limits")).andExpect(status().isUnauthorized());
    }

    @Test
    void zipWithMixedContent() throws Exception {
        String holiday = createCharacter("Holiday Hero");
        String sidekick = createCharacter("Sidekick");
        byte[] png = TestImages.png();

        Map<String, byte[]> files = new LinkedHashMap<>();
        files.put("beach_sunset.png", png);
        files.put("day 2/", null);                                          // directory: ignored
        files.put("day 2/harbor.jpg", TestImages.jpeg(Color.BLUE, 1600, 900));
        files.put("day 2/animation.gif", TestImages.gif());
        files.put("notes.txt", "not an image".getBytes());                 // skipped
        files.put("__MACOSX/._beach_sunset.png", new byte[]{1, 2});         // ignored
        files.put(".DS_Store", new byte[]{0, 0, 0, 1});                     // ignored
        files.put("copy.png", png);                                        // duplicate
        files.put("broken.png", withPadding(PNG_MAGIC, 64));               // failed
        files.put("too-large.png", withPadding(PNG_MAGIC, 11 * 1024 * 1024)); // skipped (> 10 MB)

        DocumentContext job = runToCompletion(bulk(files)
                .param("characterIds", holiday + "," + sidekick)
                .param("tags", "holiday,2024")
                .param("artist", "Yannick"));

        assertThat(job.read("$.status", String.class)).isEqualTo("COMPLETED");
        assertThat(job.read("$.total", Integer.class)).isEqualTo(7);
        assertThat(job.read("$.processed", Integer.class)).isEqualTo(7);
        assertThat(job.read("$.created", Integer.class)).isEqualTo(3);
        assertThat(job.read("$.duplicates", Integer.class)).isEqualTo(1);
        assertThat(job.read("$.skipped", Integer.class)).isEqualTo(2);
        assertThat(job.read("$.failed", Integer.class)).isEqualTo(1);
        assertThat(statusOf(job, "copy.png")).isEqualTo("DUPLICATE");
        assertThat(statusOf(job, "notes.txt")).isEqualTo("SKIPPED");
        assertThat(statusOf(job, "too-large.png")).isEqualTo("SKIPPED");
        assertThat(statusOf(job, "broken.png")).isEqualTo("FAILED");
        assertThat(job.read("$.problems[?(@.filename == 'copy.png')].existingImageId", List.class)).isNotEmpty();
        assertThat(job.read("$.problems[*].filename", List.class)).as("only files that were not added")
                .doesNotContain("day 2/harbor.jpg");

        // characters, tags and artist apply to all images; the name comes from the file name
        mvc.perform(get("/api/images").param("tags", "holiday").param("sort", "name,asc"))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.content[*].name", contains("animation", "beach sunset", "harbor")))
                .andExpect(jsonPath("$.content[*].characters[*].name", everyItem(oneOf("Holiday Hero", "Sidekick"))))
                .andExpect(jsonPath("$.content[0].characters[*].name", contains("Holiday Hero", "Sidekick")))
                .andExpect(jsonPath("$.content[2].characters[*].name", contains("Holiday Hero", "Sidekick")))
                .andExpect(jsonPath("$.content[*].artist", everyItem(is("Yannick"))))
                .andExpect(jsonPath("$.content[*].tags", everyItem(contains("2024", "holiday"))))
                .andExpect(jsonPath("$.content[?(@.name == 'harbor')].originalFilename").value("harbor.jpg"))
                .andExpect(jsonPath("$.content[?(@.name == 'harbor')].width").value(1600));

        assertThat(storedFiles()).as("3 images x (original, medium, thumbnail)").hasSize(9);
    }

    @Test
    void startReturns202WithLocationAndCanBeFollowed() throws Exception {
        var result = mvc.perform(bulk(Map.of("a.png", TestImages.png())))
                .andExpect(status().isAccepted())
                .andExpect(header().string("Location", containsString("/api/images/bulk/")))
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.status", oneOf("QUEUED", "RUNNING", "COMPLETED")))
                .andReturn();
        String id = JsonPath.read(result.getResponse().getContentAsString(), "$.id");
        assertThat(waitUntilFinished(id).read("$.created", Integer.class)).isEqualTo(1);

        mvc.perform(get("/api/images/bulk/{id}", UUID.randomUUID())).andExpect(status().isNotFound());
    }

    @Test
    void cancelStopsProcessingButKeepsWhatWasDone() throws Exception {
        Map<String, byte[]> files = new LinkedHashMap<>();
        for (int i = 0; i < 80; i++) {
            files.put("photo-" + i + ".jpg", TestImages.jpeg(new Color(i * 3, 100, 200 - i * 2), 1600, 1200));
        }
        var result = mvc.perform(bulk(files)).andExpect(status().isAccepted()).andReturn();
        String id = JsonPath.read(result.getResponse().getContentAsString(), "$.id");

        mvc.perform(delete("/api/images/bulk/{id}", id)).andExpect(status().isOk());
        DocumentContext job = waitUntilFinished(id);

        assertThat(job.read("$.status", String.class)).isEqualTo("CANCELLED");
        int created = job.read("$.created", Integer.class);
        assertThat(created).as("stopped before everything was processed").isLessThan(80);
        mvc.perform(get("/api/images").param("size", "100"))
                .andExpect(jsonPath("$.totalElements").value(created));
    }

    @Test
    void duplicatesCanBeAllowed() throws Exception {
        byte[] png = TestImages.png();
        upload("Already exists", png);

        assertThat(runToCompletion(bulk(Map.of("a.png", png))).read("$.duplicates", Integer.class)).isEqualTo(1);
        assertThat(runToCompletion(bulk(Map.of("a.png", png)).param("allowDuplicate", "true"))
                .read("$.created", Integer.class)).isEqualTo(1);
    }

    @Test
    void rejectsInvalidInputImmediately() throws Exception {
        // not a zip
        mvc.perform(multipart("/api/images/bulk")
                        .file(new MockMultipartFile("file", "photo.png", "image/png", TestImages.png())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("not a valid zip")));

        // only ignored files
        Map<String, byte[]> onlyJunk = new LinkedHashMap<>();
        onlyJunk.put("folder/", null);
        onlyJunk.put(".DS_Store", new byte[]{1});
        mvc.perform(bulk(onlyJunk))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("contains no files")));

        // unknown character: nothing is started
        UUID unknown = UUID.randomUUID();
        mvc.perform(bulk(Map.of("a.png", TestImages.png())).param("characterIds", unknown.toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Character with id " + unknown + " does not exist"));

        assertThat(storedFiles()).isEmpty();
    }

    @Test
    void singleUploadIsStillLimitedTo10Mb() throws Exception {
        // the multipart limit was raised for zips; single images stay limited to 10 MB
        mvc.perform(multipart("/api/images")
                        .file(new MockMultipartFile("file", "large.png", "image/png",
                                withPadding(PNG_MAGIC, 11 * 1024 * 1024)))
                        .param("name", "Too large"))
                .andExpect(status().isContentTooLarge())
                .andExpect(jsonPath("$.detail").value("Image is larger than 10 MB"));
    }

    // ---------- helpers ----------

    private MockMultipartHttpServletRequestBuilder bulk(Map<String, byte[]> files) throws IOException {
        return multipart("/api/images/bulk")
                .file(new MockMultipartFile("file", "upload.zip", "application/zip", zip(files)));
    }

    /** Starts the bulk upload and waits until it has finished. */
    private DocumentContext runToCompletion(MockMultipartHttpServletRequestBuilder request) throws Exception {
        var result = mvc.perform(request).andExpect(status().isAccepted()).andReturn();
        return waitUntilFinished(JsonPath.read(result.getResponse().getContentAsString(), "$.id"));
    }

    private DocumentContext waitUntilFinished(String id) throws Exception {
        long deadline = System.currentTimeMillis() + 60_000;
        while (true) {
            String json = mvc.perform(get("/api/images/bulk/{id}", id))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            DocumentContext job = JsonPath.parse(json);
            if (List.of("COMPLETED", "CANCELLED", "FAILED").contains(job.read("$.status", String.class))) {
                return job;
            }
            if (System.currentTimeMillis() > deadline) {
                throw new AssertionError("Bulk upload not finished within 60s: " + json);
            }
            Thread.sleep(50);
        }
    }

    private static String statusOf(DocumentContext job, String filename) {
        List<String> statuses = job.read("$.problems[?(@.filename == '" + filename + "')].status");
        assertThat(statuses).as(filename).hasSize(1);
        return statuses.getFirst();
    }

    private static byte[] zip(Map<String, byte[]> files) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            for (var file : files.entrySet()) {
                zip.putNextEntry(new ZipEntry(file.getKey()));
                if (file.getValue() != null) {
                    zip.write(file.getValue());
                }
                zip.closeEntry();
            }
        }
        return out.toByteArray();
    }

    private static byte[] withPadding(byte[] header, int size) {
        byte[] data = new byte[size];
        System.arraycopy(header, 0, data, 0, header.length);
        return data;
    }
}
