package com.example.imageserver;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Comments on images: anyone with a name, visible right away, administrators can delete. */
class CommentTest extends AbstractApiTest {

    @Test
    void visitorsCommentAndAdministratorsDelete() throws Exception {
        String img = upload("sunset", TestImages.png());
        RequestPostProcessor visitor = from("10.0.0.1");

        comment(img, visitor, "{\"name\":\"  Anna   B \",\"text\":\" Lovely colours!\\r\\n\\n\\n\\nWhere is this? \"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Anna B"))
                .andExpect(jsonPath("$.text").value("Lovely colours!\n\nWhere is this?"))
                .andExpect(jsonPath("$.admin").value(false))
                .andExpect(jsonPath("$.imageId").value(img));
        // an administrator may leave the name empty: their username is used
        mvc.perform(post("/api/images/{id}/comments", img).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"Taken in Zeeland.\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value(ADMIN_USERNAME))
                .andExpect(jsonPath("$.admin").value(true));

        String firstId = anonymousMvc.perform(get("/api/images/{id}/comments", img))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].text", contains("Lovely colours!\n\nWhere is this?", "Taken in Zeeland.")))
                .andReturn().getResponse().getContentAsString().replaceAll("(?s).*?\"id\":\"([0-9a-f-]{36})\".*", "$1");

        // deleting is for administrators
        anonymousMvc.perform(delete("/api/comments/{id}", firstId).with(xsrf())).andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/comments/{id}", firstId)).andExpect(status().isNoContent());
        mvc.perform(delete("/api/comments/{id}", firstId)).andExpect(status().isNotFound());
        anonymousMvc.perform(get("/api/images/{id}/comments", img))
                .andExpect(jsonPath("$[*].text", contains("Taken in Zeeland.")));

        // deleting the image deletes its comments
        mvc.perform(delete("/api/images/{id}", img)).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("select count(*) from image_comments", Long.class)).isZero();
        anonymousMvc.perform(get("/api/images/{id}/comments", img)).andExpect(status().isNotFound());
    }

    @Test
    void rejectsInvalidComments() throws Exception {
        String img = upload("sunset", TestImages.png());
        RequestPostProcessor visitor = from("10.0.0.2");

        comment(img, visitor, "{\"name\":\"\",\"text\":\"Hi\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Enter your name"));
        comment(img, visitor, "{\"name\":\"Anna\",\"text\":\"   \"}").andExpect(status().isBadRequest());
        comment(img, visitor, "{\"name\":\"Anna\",\"text\":\"%s\"}".formatted("x".repeat(2001)))
                .andExpect(status().isBadRequest());
        comment(img, visitor, "{\"name\":\"%s\",\"text\":\"Hi\"}".formatted("x".repeat(51)))
                .andExpect(status().isBadRequest());
        comment(UUID.randomUUID().toString(), visitor, "{\"name\":\"Anna\",\"text\":\"Hi\"}")
                .andExpect(status().isNotFound());
        // without the CSRF token
        anonymousMvc.perform(post("/api/images/{id}/comments", img).with(visitor)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Anna\",\"text\":\"Hi\"}"))
                .andExpect(status().isUnauthorized());

        assertThat(jdbc.queryForObject("select count(*) from image_comments", Long.class)).isZero();
    }

    @Test
    void stopsSpam() throws Exception {
        String img = upload("sunset", TestImages.png());
        RequestPostProcessor visitor = from("10.0.0.3");

        // the hidden "website" field is only filled in by bots: looks fine, nothing is stored
        comment(img, visitor, "{\"name\":\"Bot\",\"text\":\"Buy now\",\"website\":\"http://spam.example\"}")
                .andExpect(status().isCreated());
        assertThat(jdbc.queryForObject("select count(*) from image_comments", Long.class)).isZero();

        // at most 3 per minute per IP address
        for (int i = 1; i <= 3; i++) {
            comment(img, visitor, "{\"name\":\"Anna\",\"text\":\"Comment %d\"}".formatted(i)).andExpect(status().isCreated());
        }
        comment(img, visitor, "{\"name\":\"Anna\",\"text\":\"Comment 4\"}")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.detail", containsString("too quickly")));
        // another address is not affected, and administrators are never limited
        comment(img, from("10.0.0.4"), "{\"name\":\"Bob\",\"text\":\"Me too\"}").andExpect(status().isCreated());
        mvc.perform(post("/api/images/{id}/comments", img).with(from("10.0.0.3"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"Thanks!\"}"))
                .andExpect(status().isCreated());
    }

    private ResultActions comment(String imageId, RequestPostProcessor from, String json) throws Exception {
        return anonymousMvc.perform(post("/api/images/{id}/comments", imageId).with(from).with(xsrf())
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private static RequestPostProcessor from(String ip) {
        return request -> {
            request.setRemoteAddr(ip);
            return request;
        };
    }
}
