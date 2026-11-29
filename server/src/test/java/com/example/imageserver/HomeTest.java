package com.example.imageserver;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.util.UUID;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Home page slots chosen by an administrator. */
class HomeTest extends AbstractApiTest {

    @Test
    void emptyHomeHasAllSlotsAsNull() throws Exception {
        anonymousMvc.perform(get("/api/home"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.slots", aMapWithSize(2)))
                .andExpect(jsonPath("$.slots.intro").value(nullValue()))
                .andExpect(jsonPath("$.slots.featured").value(nullValue()))
                .andExpect(content().string(containsString("\"intro\":null")))
                .andExpect(content().string(containsString("\"featured\":null")));
    }

    @Test
    void setAndClearSlots() throws Exception {
        String hero = createCharacter("Hero");
        String a = upload("Intro image", TestImages.png(), "characterIds", hero);
        String b = upload("Featured image", TestImages.jpeg(java.awt.Color.RED, 300, 200));

        mvc.perform(put("/api/home/slots/intro").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"imageId\":\"%s\"}".formatted(a)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.slots.intro.id").value(a))
                .andExpect(jsonPath("$.slots.intro.name").value("Intro image"))
                .andExpect(jsonPath("$.slots.intro.characters[*].name", contains("Hero")))
                .andExpect(jsonPath("$.slots.intro.blurhash").isString())
                .andExpect(jsonPath("$.slots.featured").value(nullValue()));

        mvc.perform(put("/api/home/slots/featured").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"imageId\":\"%s\"}".formatted(b)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.slots.intro.id").value(a))
                .andExpect(jsonPath("$.slots.featured.id").value(b));

        // replace
        mvc.perform(put("/api/home/slots/intro").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"imageId\":\"%s\"}".formatted(b)))
                .andExpect(jsonPath("$.slots.intro.id").value(b));

        anonymousMvc.perform(get("/api/home"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.slots.intro.id").value(b))
                .andExpect(jsonPath("$.slots.featured.id").value(b));

        // clear
        mvc.perform(put("/api/home/slots/intro").contentType(MediaType.APPLICATION_JSON).content("{\"imageId\":null}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.slots.intro").value(nullValue()))
                .andExpect(jsonPath("$.slots.featured.id").value(b));
        mvc.perform(put("/api/home/slots/featured").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(jsonPath("$.slots.featured").value(nullValue()));
    }

    @Test
    void errors() throws Exception {
        mvc.perform(put("/api/home/slots/banner").contentType(MediaType.APPLICATION_JSON).content("{\"imageId\":null}"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Unknown home slot 'banner'. Allowed: intro, featured"));

        UUID unknown = UUID.randomUUID();
        mvc.perform(put("/api/home/slots/intro").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"imageId\":\"%s\"}".formatted(unknown)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Image with id " + unknown + " does not exist"));

        mvc.perform(put("/api/home/slots/intro").contentType(MediaType.APPLICATION_JSON).content("{\"imageId\":\"abc\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void deletingTheImageClearsTheSlot() throws Exception {
        String a = upload("a", TestImages.png());
        mvc.perform(put("/api/home/slots/featured").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"imageId\":\"%s\"}".formatted(a)))
                .andExpect(jsonPath("$.slots.featured.id").value(a));

        mvc.perform(delete("/api/images/{id}", a)).andExpect(status().isNoContent());

        mvc.perform(get("/api/home"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.slots.featured").value(nullValue()))
                .andExpect(jsonPath("$.slots.intro").value(nullValue()));
    }

    @Test
    void onlyAdministratorsCanSetSlots() throws Exception {
        String a = upload("a", TestImages.png());
        String body = "{\"imageId\":\"%s\"}".formatted(a);

        anonymousMvc.perform(put("/api/home/slots/intro").with(xsrf()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        anonymousMvc.perform(put("/api/home/slots/intro").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        anonymousMvc.perform(put("/api/home/slots/intro")
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors
                                .user("viewer").roles("USER"))
                        .with(xsrf()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());

        mvc.perform(get("/api/home")).andExpect(jsonPath("$.slots.intro").value(nullValue()));
    }
}
