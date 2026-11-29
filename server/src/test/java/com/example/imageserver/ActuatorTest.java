package com.example.imageserver;

import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.json.JsonCompareMode;

import java.awt.Color;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItems;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Health, info and metrics (Spring Boot Actuator) and who may see them. */
class ActuatorTest extends AbstractApiTest {

    @Autowired
    MeterRegistry registry;

    @Test
    void anonymousHealthIsOnlyTheStatus() throws Exception {
        anonymousMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"status\":\"UP\"}", JsonCompareMode.STRICT));
    }

    @Test
    void adminHealthHasDetails() throws Exception {
        upload("One", TestImages.png());
        mvc.perform(get("/actuator/health"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("UP"))
                    .andExpect(jsonPath("$.components.db.status").value("UP"))
                    .andExpect(jsonPath("$.components.diskSpace.status").value("UP"))
                    .andExpect(jsonPath("$.components.imageStorage.status").value("UP"))
                    .andExpect(jsonPath("$.components.imageStorage.details.location").value(STORAGE.toAbsolutePath().normalize().toString()))
                    .andExpect(jsonPath("$.components.imageStorage.details.files").value(allStoredFiles().size()))
                    .andExpect(jsonPath("$.components.imageStorage.details.freeBytes").isNumber());
        // also with HTTP Basic (Postman, monitoring tools)
        anonymousMvc.perform(get("/actuator/health").with(httpBasic(ADMIN_USERNAME, ADMIN_PASSWORD)))
                .andExpect(jsonPath("$.components.imageStorage.status").value("UP"));
        // a logged-in user without the ADMIN role gets the status only
        anonymousMvc.perform(get("/actuator/health").with(user("viewer").roles("USER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components").doesNotExist());
    }

    @Test
    void infoIsPublic() throws Exception {
        anonymousMvc.perform(get("/actuator/info"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.app.name").value("image-server"))
                .andExpect(jsonPath("$.build.version").isString())
                .andExpect(jsonPath("$.build.artifact").value("image-server"))
                .andExpect(jsonPath("$.java.version").value(System.getProperty("java.version")))
                .andExpect(jsonPath("$.imageFormats.webp").isBoolean())
                .andExpect(jsonPath("$.imageFormats.avif").isBoolean())
                .andExpect(jsonPath("$.imageFormats.heic").isBoolean());
    }

    @Test
    void metricsAreForAdminsOnly() throws Exception {
        anonymousMvc.perform(get("/actuator/metrics"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Unauthorized"));
        anonymousMvc.perform(get("/actuator/metrics/images.count")).andExpect(status().isUnauthorized());
        anonymousMvc.perform(get("/actuator/prometheus")).andExpect(status().isUnauthorized());
        anonymousMvc.perform(get("/actuator/metrics").with(user("viewer").roles("USER")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.title").value("Forbidden"));

        mvc.perform(get("/actuator/metrics"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.names", hasItems("images.count", "images.uploaded", "images.deleted",
                        "images.processing", "jvm.memory.used")));
    }

    @Test
    void customMetrics() throws Exception {
        double uploaded = registry.get("images.uploaded").tag("source", "single").counter().count();
        double deleted = registry.get("images.deleted").counter().count();
        long processed = registry.find("images.processing").tag("operation", "upload").timers().stream()
                .mapToLong(t -> t.count()).sum();

        String id = upload("Counted", TestImages.jpeg(Color.BLUE, 300, 200));
        upload("Counted too", TestImages.png());

        assertThat(registry.get("images.uploaded").tag("source", "single").counter().count()).isEqualTo(uploaded + 2);
        assertThat(registry.get("images.processing").tag("operation", "upload").timer().count()).isEqualTo(processed + 2);
        mvc.perform(get("/actuator/metrics/images.count"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.measurements[0].statistic").value("VALUE"))
                .andExpect(jsonPath("$.measurements[0].value").value(2.0));
        mvc.perform(get("/actuator/metrics/images.uploaded").param("tag", "source:single"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.measurements[0].value").value(uploaded + 2));

        mvc.perform(delete("/api/images/{id}", id)).andExpect(status().isNoContent());
        assertThat(registry.get("images.deleted").counter().count()).isEqualTo(deleted + 1);
        mvc.perform(get("/actuator/metrics/images.count"))
                .andExpect(jsonPath("$.measurements[0].value").value(1.0));

        String prometheus = mvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(prometheus).contains("images_count 1.0").contains("images_uploaded_total{source=\"single\"}")
                .contains("images_processing_seconds_count{operation=\"upload\"}");
    }

    @Test
    void otherEndpointsAreNotExposed() throws Exception {
        for (String path : new String[]{"/actuator/env", "/actuator/beans", "/actuator/heapdump",
                "/actuator/configprops", "/actuator/loggers", "/actuator/shutdown"}) {
            anonymousMvc.perform(get(path)).andExpect(status().isUnauthorized());
            mvc.perform(get(path)).andExpect(status().isNotFound());
        }
    }
}
