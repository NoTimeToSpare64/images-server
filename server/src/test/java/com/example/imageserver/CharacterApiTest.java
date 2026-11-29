package com.example.imageserver;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.util.UUID;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Characters: CRUD, aliases, search, profile image and their link to images. */
class CharacterApiTest extends AbstractApiTest {

    @Test
    void characterCrud() throws Exception {
        String id = createCharacter("Sherlock Holmes");

        mvc.perform(get("/api/characters/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Sherlock Holmes"))
                .andExpect(jsonPath("$.aliases", hasSize(0)))
                .andExpect(jsonPath("$.profileImage").value(nullValue()))
                .andExpect(jsonPath("$.imageCount").value(0))
                .andExpect(jsonPath("$.createdAt").exists())
                .andExpect(jsonPath("$.updatedAt").exists());

        mvc.perform(put("/api/characters/{id}", id).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Holmes\",\"description\":\"Consulting detective\",\"aliases\":[\"Sherlock\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Holmes"))
                .andExpect(jsonPath("$.description").value("Consulting detective"))
                .andExpect(jsonPath("$.aliases", contains("Sherlock")));

        // validation -> 400 with field error
        mvc.perform(post("/api/characters").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\" \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Validation failed"))
                .andExpect(jsonPath("$.errors.name").value("Name is required"));
        mvc.perform(post("/api/characters").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"%s\"}".formatted("x".repeat(101))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.name").value("Name must be at most 100 characters"));

        // PUT replaces everything: omitted aliases = none
        mvc.perform(put("/api/characters/{id}", id).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Holmes\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.aliases", hasSize(0)))
                .andExpect(jsonPath("$.description").value(nullValue()));

        mvc.perform(delete("/api/characters/{id}", id)).andExpect(status().isNoContent());
        mvc.perform(get("/api/characters/{id}", id)).andExpect(status().isNotFound());
        mvc.perform(put("/api/characters/{id}", id).contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"x\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/characters/{id}", id)).andExpect(status().isNotFound());
        mvc.perform(get("/api/characters/{id}/images", id)).andExpect(status().isNotFound());
    }

    @Test
    void nameIsUniqueCaseInsensitive() throws Exception {
        createCharacter("Watson");
        String other = createCharacter("Moriarty");

        mvc.perform(post("/api/characters").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\" watson \"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Conflict"))
                .andExpect(jsonPath("$.detail").value("A character named 'watson' already exists"));
        mvc.perform(put("/api/characters/{id}", other).contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"WATSON\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("A character named 'WATSON' already exists"));
        // renaming to itself (different case) is fine
        mvc.perform(put("/api/characters/{id}", other).contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"MORIARTY\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("MORIARTY"));
    }

    @Test
    void aliasesAreNormalized() throws Exception {
        mvc.perform(post("/api/characters").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Bruce Wayne","aliases":["  Batman ","batman","", "   ","bruce wayne","The Dark Knight","Zoë","zoe"]}"""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Bruce Wayne"))
                // trimmed, blanks/duplicates/own name dropped, first spelling wins, sorted
                .andExpect(jsonPath("$.aliases", contains("Batman", "The Dark Knight", "Zoë")));

        // too long
        mvc.perform(post("/api/characters").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"A\",\"aliases\":[\"%s\"]}".formatted("y".repeat(101))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("is longer than 100 characters")));

        // too many (after removing duplicates)
        StringBuilder many = new StringBuilder();
        for (int i = 0; i < 21; i++) {
            many.append(i == 0 ? "" : ",").append("\"alias ").append(i).append('"');
        }
        mvc.perform(post("/api/characters").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"B\",\"aliases\":[" + many + "]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("At most 20 aliases per character"));
        mvc.perform(post("/api/characters").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"C\",\"aliases\":[" + many.toString().replace("\"alias 20\"", "\"ALIAS 1\"") + "]}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.aliases", hasSize(20)));
    }

    @Test
    void searchMatchesNameOrAlias() throws Exception {
        mvc.perform(post("/api/characters").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Clark Kent\",\"aliases\":[\"Superman\",\"Kal-El\"]}")).andExpect(status().isCreated());
        mvc.perform(post("/api/characters").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Diana Prince\",\"aliases\":[\"Wonder Woman\"]}")).andExpect(status().isCreated());
        mvc.perform(post("/api/characters").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Lois Lane\"}")).andExpect(status().isCreated());

        mvc.perform(get("/api/characters").param("search", "SUPER"))
                .andExpect(jsonPath("$.content[*].name", contains("Clark Kent")))
                .andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get("/api/characters").param("search", "an"))   // Diana, Lane, Superman
                .andExpect(jsonPath("$.content[*].name", contains("Clark Kent", "Diana Prince", "Lois Lane")));
        mvc.perform(get("/api/characters").param("search", "an").param("sort", "name,desc").param("size", "2"))
                .andExpect(jsonPath("$.content[*].name", contains("Lois Lane", "Diana Prince")))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(2));
        mvc.perform(get("/api/characters").param("search", "%"))
                .andExpect(jsonPath("$.totalElements").value(0));
        // a character with several matching aliases is listed once
        mvc.perform(get("/api/characters").param("search", "e"))
                .andExpect(jsonPath("$.content[*].name", contains("Clark Kent", "Diana Prince", "Lois Lane")));

        mvc.perform(get("/api/characters").param("sort", "createdAt,desc"))
                .andExpect(jsonPath("$.content[*].name", contains("Lois Lane", "Diana Prince", "Clark Kent")));
        mvc.perform(get("/api/characters").param("sort", "description,asc"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void profileImageIsSetAndClearedWhenTheImageIsDeleted() throws Exception {
        String img = upload("Portrait", TestImages.png());

        String body = "{\"name\":\"Alice\",\"profileImageId\":\"%s\"}".formatted(img);
        String id = idOf(mvc.perform(post("/api/characters").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.profileImage.id").value(img))
                .andExpect(jsonPath("$.profileImage.name").value("Portrait"))
                .andExpect(jsonPath("$.profileImage.thumbnailUrl", containsString("/api/images/" + img + "/file?size=thumbnail&v=")))
                .andExpect(jsonPath("$.profileImage.mediumUrl", containsString("size=medium")))
                .andExpect(jsonPath("$.profileImage.width").isNumber())
                .andExpect(jsonPath("$.profileImage.blurhash").isString())
                .andExpect(jsonPath("$.imageCount").value(0))
                .andReturn());

        // unknown image -> 400
        UUID unknown = UUID.randomUUID();
        mvc.perform(put("/api/characters/{id}", id).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Alice\",\"profileImageId\":\"%s\"}".formatted(unknown)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Image with id " + unknown + " does not exist"));

        mvc.perform(delete("/api/images/{id}", img)).andExpect(status().isNoContent());
        mvc.perform(get("/api/characters/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profileImage").value(nullValue()));
    }

    @Test
    void imageCountAndImagesOfCharacter() throws Exception {
        String alice = createCharacter("Alice");
        String bob = createCharacter("Bob");
        String a = upload("a", TestImages.png(), "characterIds", alice);
        upload("b", TestImages.png(), "characterIds", alice + "," + bob);
        upload("c", TestImages.png());

        mvc.perform(get("/api/characters/{id}", alice)).andExpect(jsonPath("$.imageCount").value(2));
        mvc.perform(get("/api/characters/{id}", bob)).andExpect(jsonPath("$.imageCount").value(1));

        mvc.perform(get("/api/characters/{id}/images", alice).param("sort", "name,asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].name", contains("a", "b")))
                .andExpect(jsonPath("$.content[1].characters[*].name", contains("Alice", "Bob")))
                .andExpect(jsonPath("$.totalElements").value(2));
        // other filters still apply
        mvc.perform(get("/api/characters/{id}/images", alice).param("search", "b"))
                .andExpect(jsonPath("$.content[*].name", contains("b")));

        // deleting a character keeps its images
        mvc.perform(delete("/api/characters/{id}", alice)).andExpect(status().isNoContent());
        mvc.perform(get("/api/images/{id}", a))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.characters", hasSize(0)));
        mvc.perform(get("/api/images")).andExpect(jsonPath("$.totalElements").value(3));
        mvc.perform(get("/api/characters/{id}", bob)).andExpect(jsonPath("$.imageCount").value(1));
    }

    @Test
    void imageCharacterIdsAreValidated() throws Exception {
        String alice = createCharacter("Alice");
        String img = upload("a", TestImages.png(), "characterIds", alice, "characterIds", alice);
        mvc.perform(get("/api/images/{id}", img)).andExpect(jsonPath("$.characters", hasSize(1)));

        UUID unknown = UUID.randomUUID();
        mvc.perform(put("/api/images/{id}", img).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"a\",\"characterIds\":[\"%s\",\"%s\"]}".formatted(alice, unknown)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Character with id " + unknown + " does not exist"));

        StringBuilder ids = new StringBuilder();
        for (int i = 0; i < 51; i++) {
            ids.append(i == 0 ? "" : ",").append('"').append(UUID.randomUUID()).append('"');
        }
        mvc.perform(put("/api/images/{id}", img).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"a\",\"characterIds\":[" + ids + "]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.characterIds").value("At most 50 characters per image"));

        // unchanged
        mvc.perform(get("/api/images/{id}", img)).andExpect(jsonPath("$.characters[*].name", contains("Alice")));
    }
}
