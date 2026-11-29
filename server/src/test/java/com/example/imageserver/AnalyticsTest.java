package com.example.imageserver;

import com.example.imageserver.analytics.AnalyticsService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Recording visits (POST /api/visits) and the admin statistics (GET /api/analytics). */
class AnalyticsTest extends AbstractApiTest {

    private static final String MAC_CHROME = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/142.0.0.0 Safari/537.36";
    private static final String IPHONE_SAFARI = "Mozilla/5.0 (iPhone; CPU iPhone OS 18_1 like Mac OS X) "
            + "AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.1 Mobile/15E148 Safari/604.1";
    private static final String GOOGLEBOT = "Mozilla/5.0 (compatible; Googlebot/2.1; +http://www.google.com/bot.html)";

    @Autowired
    private AnalyticsService analytics;

    @Test
    void recordsVisitsAndSummarizesThem() throws Exception {
        String img = upload("sunset", TestImages.png());

        // visitor 1: came from Google, opened the gallery (with filters) and an image
        visit(MAC_CHROME, "{\"type\":\"PAGE\",\"path\":\"/gallery?search=sun#x\","
                + "\"referrer\":\"https://www.Google.com/search?q=sunset\"}").andExpect(status().isNoContent());
        visit(MAC_CHROME, image(img)).andExpect(status().isNoContent());
        // visitor 2: home page, gallery and the same image
        visit(IPHONE_SAFARI, "{\"type\":\"PAGE\",\"path\":\"/\"}").andExpect(status().isNoContent());
        visit(IPHONE_SAFARI, "{\"type\":\"PAGE\",\"path\":\"/gallery\"}").andExpect(status().isNoContent());
        visit(IPHONE_SAFARI, image(img)).andExpect(status().isNoContent());

        // not counted: a bot, Do Not Track / Global Privacy Control, an administrator, an unknown image
        visit(GOOGLEBOT, "{\"type\":\"PAGE\",\"path\":\"/\"}").andExpect(status().isNoContent());
        anonymousMvc.perform(post("/api/visits").with(xsrf()).header("User-Agent", MAC_CHROME).header("DNT", "1")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"type\":\"PAGE\",\"path\":\"/\"}"))
                .andExpect(status().isNoContent());
        anonymousMvc.perform(post("/api/visits").with(xsrf()).header("User-Agent", MAC_CHROME)
                        .header("Sec-GPC", "1")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"type\":\"PAGE\",\"path\":\"/\"}"))
                .andExpect(status().isNoContent());
        mvc.perform(post("/api/visits").header("User-Agent", MAC_CHROME)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"type\":\"PAGE\",\"path\":\"/\"}"))
                .andExpect(status().isNoContent());
        visit(MAC_CHROME, image(UUID.randomUUID().toString())).andExpect(status().isNoContent());

        assertThat(jdbc.queryForObject("select count(*) from visit_events", Long.class)).isEqualTo(5);
        assertThat(jdbc.queryForObject("select count(*) from visit_events where visitor_hash like '%.%'"
                + " or visitor_hash like '%:%'", Long.class)).as("no IP address stored").isZero();

        mvc.perform(get("/api/analytics"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.to").value(LocalDate.now().toString()))
                .andExpect(jsonPath("$.days", hasSize(30)))
                .andExpect(jsonPath("$.days[29].pageViews").value(3))
                .andExpect(jsonPath("$.days[0].pageViews").value(0))
                .andExpect(jsonPath("$.totals.pageViews").value(3))
                .andExpect(jsonPath("$.totals.imageViews").value(2))
                .andExpect(jsonPath("$.totals.visitors").value(2))
                .andExpect(jsonPath("$.topPages[0].path").value("/gallery"))
                .andExpect(jsonPath("$.topPages[0].views").value(2))
                .andExpect(jsonPath("$.topPages[0].visitors").value(2))
                .andExpect(jsonPath("$.topPages[1].path").value("/"))
                .andExpect(jsonPath("$.topImages[0].imageId").value(img))
                .andExpect(jsonPath("$.topImages[0].image.name").value("sunset"))
                .andExpect(jsonPath("$.topImages[0].image.thumbnailUrl", containsString(img)))
                .andExpect(jsonPath("$.topImages[0].views").value(2))
                .andExpect(jsonPath("$.referrers[*].name", contains("www.google.com")))
                .andExpect(jsonPath("$.browsers[*].name", containsInAnyOrder("Chrome", "Safari")))
                .andExpect(jsonPath("$.operatingSystems[*].name", containsInAnyOrder("macOS", "iOS")))
                .andExpect(jsonPath("$.devices[*].name", containsInAnyOrder("Desktop", "Mobile")));

        // a chosen period
        mvc.perform(get("/api/analytics").param("from", "2026-01-01").param("to", "2026-01-07"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.days", hasSize(7)))
                .andExpect(jsonPath("$.totals.pageViews").value(0));

        // deleting the image keeps the visits, without the image
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/images/{id}", img))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/analytics"))
                .andExpect(jsonPath("$.totals.imageViews").value(2))
                .andExpect(jsonPath("$.topImages", hasSize(0)));
    }

    @Test
    void statisticsAreForAdministratorsOnly() throws Exception {
        anonymousMvc.perform(get("/api/analytics")).andExpect(status().isUnauthorized());
        // recording needs the CSRF token like every other write (rejected the way SecurityConfig
        // rejects any anonymous request without one: 401)
        anonymousMvc.perform(post("/api/visits").header("User-Agent", MAC_CHROME)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"type\":\"PAGE\",\"path\":\"/\"}"))
                .andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("select count(*) from visit_events", Long.class)).isZero();
    }

    @Test
    void rejectsInvalidVisitsAndPeriods() throws Exception {
        visit(MAC_CHROME, "{\"type\":\"PAGE\",\"path\":\"https://evil.example/\"}").andExpect(status().isBadRequest());
        visit(MAC_CHROME, "{\"type\":\"PAGE\",\"path\":\"//evil.example/\"}").andExpect(status().isBadRequest());
        visit(MAC_CHROME, "{\"type\":\"PAGE\"}").andExpect(status().isBadRequest());
        visit(MAC_CHROME, "{\"type\":\"IMAGE\",\"path\":\"/gallery\"}").andExpect(status().isBadRequest());
        visit(MAC_CHROME, "{\"type\":\"CLICK\",\"path\":\"/\"}").andExpect(status().isBadRequest());

        mvc.perform(get("/api/analytics").param("from", "2026-02-01").param("to", "2026-01-01"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/analytics").param("from", "2024-01-01").param("to", "2026-01-01"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void deletesVisitsAfterTheRetentionPeriod() {
        String insert = """
                insert into visit_events (day, occurred_at, type, path, visitor_hash, browser, os, device)
                values (?, now(6), 'PAGE', '/', repeat('a', 64), 'Chrome', 'macOS', 'Desktop')""";
        jdbc.update(insert, LocalDate.now().minusDays(91));
        jdbc.update(insert, LocalDate.now().minusDays(89));

        analytics.deleteExpired();

        assertThat(jdbc.queryForList("select day from visit_events", LocalDate.class))
                .containsExactly(LocalDate.now().minusDays(89));
    }

    private ResultActions visit(String userAgent, String json) throws Exception {
        return anonymousMvc.perform(post("/api/visits").with(xsrf()).header("User-Agent", userAgent)
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private static String image(String id) {
        return "{\"type\":\"IMAGE\",\"path\":\"/gallery\",\"imageId\":\"%s\"}".formatted(id);
    }
}
