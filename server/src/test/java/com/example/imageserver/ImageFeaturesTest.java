package com.example.imageserver;

import com.drew.imaging.ImageMetadataReader;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.ExifIFD0Directory;
import com.drew.metadata.exif.GpsDirectory;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Thumbnails, dimensions/placeholder, EXIF/GPS, tags, duplicates, favorites and random image. */
class ImageFeaturesTest extends AbstractApiTest {

    @Test
    void thumbnailsDimensionsAndPlaceholder() throws Exception {
        String id = upload("Red", TestImages.jpeg(new Color(220, 20, 20), 2000, 1000));

        mvc.perform(get("/api/images/{id}", id))
                .andExpect(jsonPath("$.width").value(2000))
                .andExpect(jsonPath("$.height").value(1000))
                .andExpect(jsonPath("$.dominantColor", matchesPattern("#[0-9a-f]{6}")))
                .andExpect(jsonPath("$.blurhash", hasLength(28)))
                .andExpect(jsonPath("$.thumbnailUrl", containsString("size=thumbnail")))
                .andExpect(jsonPath("$.mediumUrl", containsString("size=medium")));

        // dominant color is (roughly) red
        String color = jsonValue(mvc.perform(get("/api/images/{id}", id)).andReturn(), "dominantColor");
        assertThat(Integer.parseInt(color.substring(1, 3), 16)).isGreaterThan(180);
        assertThat(Integer.parseInt(color.substring(3, 5), 16)).isLessThan(60);

        BufferedImage thumb = fetch(id, "thumbnail", "image/jpeg");
        assertThat(thumb.getWidth()).isEqualTo(400);
        assertThat(thumb.getHeight()).isEqualTo(200);

        BufferedImage medium = fetch(id, "medium", "image/jpeg");
        assertThat(medium.getWidth()).isEqualTo(1200);
        assertThat(medium.getHeight()).isEqualTo(600);

        // small images are not upscaled
        String small = upload("Small", TestImages.png(Color.BLUE, 120, 80));
        assertThat(fetch(small, "thumbnail", "image/jpeg").getWidth()).isEqualTo(120);

        mvc.perform(get("/api/images/{id}/file", id).param("size", "huge"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void transparentImagesGetPngThumbnails() throws Exception {
        String id = upload("Transparent", TestImages.pngWithAlpha(800, 600));
        BufferedImage thumb = fetch(id, "thumbnail", "image/png");
        assertThat(thumb.getColorModel().hasAlpha()).isTrue();
        assertThat(thumb.getWidth()).isEqualTo(400);
    }

    @Test
    void exifIsReadAndGpsIsRemoved() throws Exception {
        // orientation 6 = camera rotated 90°: 600x400 pixels, but 400x600 "upright"
        byte[] photo = TestImages.jpegWithExif(600, 400, 6, true);
        assertThat(hasGps(photo)).as("test file contains GPS").isTrue();

        String id = upload("Holiday", photo);
        mvc.perform(get("/api/images/{id}", id))
                .andExpect(jsonPath("$.takenAt").value("2024-07-14T21:35:10"))
                .andExpect(jsonPath("$.cameraMake").value("Canon"))
                .andExpect(jsonPath("$.cameraModel").value("EOS R6"))
                .andExpect(jsonPath("$.width").value(400))
                .andExpect(jsonPath("$.height").value(600));

        byte[] stored = mvc.perform(get("/api/images/{id}/file", id)).andReturn().getResponse().getContentAsByteArray();
        assertThat(hasGps(stored)).as("GPS was removed").isFalse();
        Metadata md = ImageMetadataReader.readMetadata(new ByteArrayInputStream(stored));
        ExifIFD0Directory ifd0 = md.getFirstDirectoryOfType(ExifIFD0Directory.class);
        assertThat(ifd0.getString(ExifIFD0Directory.TAG_MAKE)).as("other EXIF is kept").isEqualTo("Canon");
        assertThat(ifd0.getInt(ExifIFD0Directory.TAG_ORIENTATION)).isEqualTo(6);

        // thumbnail is already rotated upright
        BufferedImage thumb = fetch(id, "thumbnail", "image/jpeg");
        assertThat(thumb.getWidth()).isEqualTo(267);
        assertThat(thumb.getHeight()).isEqualTo(400);

        // search by camera and date taken, sort by date taken
        upload("Without exif", TestImages.png());
        mvc.perform(get("/api/images").param("camera", "eos"))
                .andExpect(jsonPath("$.content[*].name", contains("Holiday")));
        mvc.perform(get("/api/images").param("takenFrom", "2024-07-14").param("takenTo", "2024-07-14"))
                .andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get("/api/images").param("takenFrom", "2024-07-15"))
                .andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get("/api/images").param("sort", "takenAt,desc"))
                .andExpect(status().isOk());
    }

    @Test
    void tagsCanBeAddedFilteredAndCleanedUp() throws Exception {
        String a = upload("Beach", TestImages.png(), "tags", "Sea, evening");
        upload("Harbor", TestImages.png(), "tags", "sea", "tags", "Boats");
        upload("Forest", TestImages.png());

        mvc.perform(get("/api/images/{id}", a))
                .andExpect(jsonPath("$.tags", contains("evening", "sea")));

        // all given tags must be present
        mvc.perform(get("/api/images").param("tags", "sea").param("sort", "name,asc"))
                .andExpect(jsonPath("$.content[*].name", contains("Beach", "Harbor")));
        mvc.perform(get("/api/images").param("tags", "sea,EVENING"))
                .andExpect(jsonPath("$.content[*].name", contains("Beach")));

        mvc.perform(get("/api/tags"))
                .andExpect(jsonPath("$[0].name").value("sea"))
                .andExpect(jsonPath("$[0].imageCount").value(2))
                .andExpect(jsonPath("$[*].name", containsInAnyOrder("sea", "evening", "boats")));
        mvc.perform(get("/api/tags").param("search", "bo"))
                .andExpect(jsonPath("$[*].name", contains("boats")));

        // replace tags; 'evening' is no longer used and disappears
        mvc.perform(put("/api/images/{id}", a).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Beach\",\"tags\":[\"sea\",\"summer\"]}"))
                .andExpect(jsonPath("$.tags", contains("sea", "summer")));
        mvc.perform(get("/api/tags"))
                .andExpect(jsonPath("$[*].name", containsInAnyOrder("sea", "summer", "boats")));
    }

    @Test
    void duplicateUploadsAreDetected() throws Exception {
        byte[] bytes = TestImages.png();
        String first = upload("Original", bytes);

        mvc.perform(multipart("/api/images")
                        .file(new MockMultipartFile("file", "copy.png", "image/png", bytes))
                        .param("name", "Copy"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.existingImageId").value(first));

        mvc.perform(multipart("/api/images")
                        .file(new MockMultipartFile("file", "copy.png", "image/png", bytes))
                        .param("name", "Copy").param("allowDuplicate", "true"))
                .andExpect(status().isCreated());

        // also when replacing a file
        String other = upload("Other", TestImages.png());
        mvc.perform(multipart("/api/images/{id}/file", other)
                        .file(new MockMultipartFile("file", "copy.png", "image/png", bytes))
                        .with(r -> { r.setMethod("PUT"); return r; }))
                .andExpect(status().isConflict());
    }

    @Test
    void favorites() throws Exception {
        String id = upload("Beautiful", TestImages.png());
        upload("Plain", TestImages.png());
        String url = jsonValue(mvc.perform(get("/api/images/{id}", id)).andReturn(), "url");

        mvc.perform(put("/api/images/{id}/favorite", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.favorite").value(true))
                // changing metadata does not change the file's cache version
                .andExpect(jsonPath("$.url").value(url));

        mvc.perform(get("/api/images").param("favorite", "true"))
                .andExpect(jsonPath("$.content[*].name", contains("Beautiful")));

        mvc.perform(delete("/api/images/{id}/favorite", id))
                .andExpect(jsonPath("$.favorite").value(false));
        mvc.perform(get("/api/images").param("favorite", "true"))
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void randomImage() throws Exception {
        mvc.perform(get("/api/images/random")).andExpect(status().isNotFound());

        String garfield = createCharacter("Garfield");
        String odie = createCharacter("Odie");
        upload("Cat", TestImages.png(), "characterIds", garfield);
        upload("Dog", TestImages.png(), "characterIds", odie);
        upload("Both", TestImages.png(), "characterIds", garfield, "characterIds", odie);
        upload("Car", TestImages.png());

        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 40; i++) {
            seen.add(jsonValue(mvc.perform(get("/api/images/random").param("characterId", garfield)).andReturn(), "name"));
        }
        assertThat(seen).containsExactlyInAnyOrder("Cat", "Both");

        // noCharacter
        for (int i = 0; i < 5; i++) {
            mvc.perform(get("/api/images/random").param("noCharacter", "true"))
                    .andExpect(jsonPath("$.name").value("Car"));
        }

        String daily = jsonValue(mvc.perform(get("/api/images/random").param("daily", "true")).andReturn(), "id");
        for (int i = 0; i < 5; i++) {
            mvc.perform(get("/api/images/random").param("daily", "true"))
                    .andExpect(jsonPath("$.id").value(daily));
        }
    }

    // ---------- helpers ----------

    @Test
    void olderAndNewerImages() throws Exception {
        String[] ids = new String[5];
        for (int i = 0; i < ids.length; i++) {
            // tag every other image, so the filter can be checked
            ids[i] = upload("N" + i, TestImages.png(new Color(40 * i, 90, 160), 60, 40),
                    "tags", i % 2 == 0 ? "even" : "odd");
        }

        mvc.perform(get("/api/images/{id}/neighbors", ids[2]))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.older[*].id", contains(ids[1], ids[0])))
                .andExpect(jsonPath("$.newer[*].id", contains(ids[3], ids[4])));

        anonymousMvc.perform(get("/api/images/{id}/neighbors", ids[0]).param("count", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.older", empty()))
                .andExpect(jsonPath("$.newer[*].id", contains(ids[1])));

        // within the gallery's filters
        mvc.perform(get("/api/images/{id}/neighbors", ids[2]).param("tags", "even"))
                .andExpect(jsonPath("$.older[*].id", contains(ids[0])))
                .andExpect(jsonPath("$.newer[*].id", contains(ids[4])));

        mvc.perform(get("/api/images/{id}/neighbors", "00000000-0000-7000-8000-000000000000"))
                .andExpect(status().isNotFound());
    }

    private BufferedImage fetch(String id, String size, String expectedType) throws Exception {
        byte[] bytes = mvc.perform(get("/api/images/{id}/file", id).param("size", size))
                .andExpect(status().isOk())
                .andExpect(content().contentType(expectedType))
                .andReturn().getResponse().getContentAsByteArray();
        return TestImages.read(bytes);
    }

    private static boolean hasGps(byte[] bytes) throws Exception {
        Metadata md = ImageMetadataReader.readMetadata(new ByteArrayInputStream(bytes));
        GpsDirectory gps = md.getFirstDirectoryOfType(GpsDirectory.class);
        return gps != null && gps.getGeoLocation() != null;
    }

    private static String jsonValue(MvcResult res, String field) throws Exception {
        var m = java.util.regex.Pattern.compile("\"" + field + "\":\"([^\"]*)\"")
                .matcher(res.getResponse().getContentAsString());
        assertThat(m.find()).as(field).isTrue();
        return m.group(1);
    }
}
