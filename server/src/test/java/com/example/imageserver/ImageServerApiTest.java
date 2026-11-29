package com.example.imageserver;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;

import java.time.LocalDate;
import java.util.Locale;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Basic CRUD, searching, sorting and error handling. */
class ImageServerApiTest extends AbstractApiTest {

    @Autowired
    private Validator validator;

    @Test
    void imageUploadViewUpdateReplaceDelete() throws Exception {
        String mona = createCharacter("Mona");
        String lisa = createCharacter("Lisa");
        String giocondo = createCharacter("Giocondo");
        byte[] png = TestImages.png();
        // repeated characterIds fields
        String id = upload("Mona", png, "artist", "Leonardo", "characterIds", mona, "characterIds", lisa);

        mvc.perform(get("/api/images/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Mona"))
                .andExpect(jsonPath("$.artist").value("Leonardo"))
                .andExpect(jsonPath("$.characters[*].name", contains("Lisa", "Mona")))
                .andExpect(jsonPath("$.characters[0].id").value(lisa))
                .andExpect(jsonPath("$.contentType").value("image/png"))
                .andExpect(jsonPath("$.url", containsString("/api/images/" + id + "/file?v=")))
                .andExpect(jsonPath("$.createdAt").exists());

        mvc.perform(get("/api/images/{id}/file", id))
                .andExpect(status().isOk())
                .andExpect(content().contentType("image/png"))
                .andExpect(content().bytes(png));

        mvc.perform(put("/api/images/{id}", id).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Mona Lisa\",\"artist\":\"Da Vinci\",\"characterIds\":[\"%s\",\"%s\"]}"
                                .formatted(giocondo, mona)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Mona Lisa"))
                .andExpect(jsonPath("$.characters[*].name", contains("Giocondo", "Mona")));

        // update replaces the set; omitted = none
        mvc.perform(put("/api/images/{id}", id).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Mona Lisa\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.characters", hasSize(0)));

        assertThat(storedFiles()).as("original + medium + thumbnail").hasSize(3);

        mvc.perform(multipart("/api/images/{id}/file", id)
                        .file(new MockMultipartFile("file", "new.gif", "image/gif", TestImages.gif()))
                        .with(r -> { r.setMethod("PUT"); return r; }))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.contentType").value("image/gif"));

        assertThat(storedFiles()).as("old files were cleaned up").hasSize(3);

        mvc.perform(delete("/api/images/{id}", id)).andExpect(status().isNoContent());
        mvc.perform(get("/api/images/{id}", id)).andExpect(status().isNotFound());
        assertThat(storedFiles()).isEmpty();
    }

    @Test
    void rejectsNonImagesAndMissingFields() throws Exception {
        mvc.perform(multipart("/api/images")
                        .file(new MockMultipartFile("file", "evil.png", "image/png", "<script>".getBytes()))
                        .param("name", "Fake"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("not supported")));

        // correct "magic bytes" but not a valid image
        byte[] broken = new byte[100];
        System.arraycopy(new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A}, 0, broken, 0, 8);
        mvc.perform(multipart("/api/images")
                        .file(new MockMultipartFile("file", "broken.png", "image/png", broken))
                        .param("name", "Broken"))
                .andExpect(status().isBadRequest());

        mvc.perform(multipart("/api/images")
                        .file(new MockMultipartFile("file", "a.png", "image/png", TestImages.png())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.name").exists());

        mvc.perform(multipart("/api/images")
                        .file(new MockMultipartFile("file", "a.png", "image/png", TestImages.png()))
                        .param("name", "x").param("characterIds", UUID.randomUUID().toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", allOf(startsWith("Character with id "), endsWith(" does not exist"))));

        assertThat(storedFiles()).as("no files left behind after errors").isEmpty();
    }

    @Test
    void listSearchSortAndPaginate() throws Exception {
        String hero = createCharacter("Hero");
        String villain = createCharacter("Villain");
        createCharacter("Nobody");
        // comma-separated characterIds in a single field
        upload("banana", TestImages.png(), "artist", "Bob", "characterIds", hero + "," + villain);
        upload("Apple", TestImages.png(), "artist", "Anna");
        upload("cherry", TestImages.png(), "artist", "Carl", "characterIds", hero);
        upload("date", TestImages.png(), "artist", "Dave", "characterIds", villain);

        // alphabetical A-Z (case-insensitive)
        mvc.perform(get("/api/images").param("sort", "name,asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].name", contains("Apple", "banana", "cherry", "date")))
                .andExpect(jsonPath("$.content[0].characters", hasSize(0)))
                .andExpect(jsonPath("$.totalElements").value(4));

        // Z-A
        mvc.perform(get("/api/images").param("sort", "name,desc"))
                .andExpect(jsonPath("$.content[*].name", contains("date", "cherry", "banana", "Apple")));

        // choose page size
        mvc.perform(get("/api/images").param("size", "3").param("page", "1").param("sort", "name,asc"))
                .andExpect(jsonPath("$.content[*].name", contains("date")))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.last").value(true));
        // the gallery offers up to 500 per page; larger sizes are capped at 500
        mvc.perform(get("/api/images").param("size", "500"))
                .andExpect(jsonPath("$.size").value(500));
        mvc.perform(get("/api/images").param("size", "1000"))
                .andExpect(jsonPath("$.size").value(500));

        // search by name
        mvc.perform(get("/api/images").param("search", "AN"))
                .andExpect(jsonPath("$.content[*].name", contains("banana")));

        // search by upload date
        String today = LocalDate.now().toString();
        mvc.perform(get("/api/images").param("createdFrom", today).param("createdTo", today))
                .andExpect(jsonPath("$.totalElements").value(4));
        mvc.perform(get("/api/images").param("createdTo", LocalDate.now().minusDays(1).toString()))
                .andExpect(jsonPath("$.totalElements").value(0));

        // filter by character: images showing ANY of the given characters
        mvc.perform(get("/api/images").param("characterId", hero).param("sort", "name,asc"))
                .andExpect(jsonPath("$.content[*].name", contains("banana", "cherry")));
        mvc.perform(get("/api/images").param("characterId", hero).param("characterId", villain).param("sort", "name,asc"))
                .andExpect(jsonPath("$.content[*].name", contains("banana", "cherry", "date")))
                .andExpect(jsonPath("$.totalElements").value(3));
        // combined with other filters
        mvc.perform(get("/api/images").param("characterId", hero).param("characterId", villain).param("artist", "da"))
                .andExpect(jsonPath("$.content[*].name", contains("date")));
        mvc.perform(get("/api/characters/{id}/images", hero).param("sort", "name,desc"))
                .andExpect(jsonPath("$.content[*].name", contains("cherry", "banana")));
        mvc.perform(get("/api/images").param("noCharacter", "true"))
                .andExpect(jsonPath("$.content[*].name", contains("Apple")));

        mvc.perform(get("/api/characters"))
                .andExpect(jsonPath("$.content[*].name", contains("Hero", "Nobody", "Villain")))
                .andExpect(jsonPath("$.content[*].imageCount", contains(2, 0, 2)));

        // unknown sort field -> 400 instead of 500
        mvc.perform(get("/api/images").param("sort", "storageKey,asc"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void validationMessagesAreEnglishRegardlessOfAcceptLanguage() throws Exception {
        // Our own messages and Hibernate Validator's built-in (localized) messages
        mvc.perform(post("/api/characters").contentType(MediaType.APPLICATION_JSON)
                        .header("Accept-Language", "nl-NL,nl;q=0.9")
                        .content("{\"name\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Validation failed"))
                .andExpect(jsonPath("$.errors.name").value("Name is required"));

    }

    record Named(@NotBlank String name) {
    }

    @Test
    void builtInValidationMessagesAreEnglishEvenWithDutchLocale() {
        Locale jvmDefault = Locale.getDefault();
        try {
            Locale.setDefault(Locale.of("nl", "NL"));
            LocaleContextHolder.setLocale(Locale.of("nl"));
            var violations = validator.validate(new Named(" "));
            assertThat(violations).extracting(ConstraintViolation::getMessage).containsExactly("must not be blank");
        } finally {
            LocaleContextHolder.resetLocaleContext();
            Locale.setDefault(jvmDefault);
        }
    }

    @Test
    void unknownOrInvalidIds() throws Exception {
        mvc.perform(get("/api/images/{id}", UUID.randomUUID())).andExpect(status().isNotFound());
        mvc.perform(get("/api/characters/{id}", UUID.randomUUID())).andExpect(status().isNotFound());
        mvc.perform(get("/api/images/{id}", "123")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/images").param("characterId", "abc")).andExpect(status().isBadRequest());
    }

    @Test
    void corsAllowsViteDevServer() throws Exception {
        mvc.perform(options("/api/images")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"));
    }
}
