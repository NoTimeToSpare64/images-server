package com.example.imageserver.analytics;

import com.example.imageserver.common.BadRequestException;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AnalyticsUnitTest {

    @Test
    void parsesUserAgents() {
        assertThat(UserAgents.parse("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) "
                + "Chrome/142.0.0.0 Safari/537.36 Edg/142.0.0.0"))
                .isEqualTo(new UserAgents.Client("Edge", "Windows", "Desktop"));
        assertThat(UserAgents.parse("Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) "
                + "Chrome/142.0.0.0 Mobile Safari/537.36"))
                .isEqualTo(new UserAgents.Client("Chrome", "Android", "Mobile"));
        assertThat(UserAgents.parse("Mozilla/5.0 (iPad; CPU OS 18_1 like Mac OS X) AppleWebKit/605.1.15 "
                + "(KHTML, like Gecko) Version/18.1 Mobile/15E148 Safari/604.1"))
                .isEqualTo(new UserAgents.Client("Safari", "iOS", "Tablet"));
        assertThat(UserAgents.parse("Mozilla/5.0 (X11; Linux x86_64; rv:145.0) Gecko/20100101 Firefox/145.0"))
                .isEqualTo(new UserAgents.Client("Firefox", "Linux", "Desktop"));

        assertThat(UserAgents.isBot("Mozilla/5.0 (compatible; bingbot/2.0)")).isTrue();
        assertThat(UserAgents.isBot("curl/8.7.1")).isTrue();
        assertThat(UserAgents.isBot(null)).isTrue();
        assertThat(UserAgents.isBot("Mozilla/5.0 (X11; Linux x86_64; rv:145.0) Gecko/20100101 Firefox/145.0")).isFalse();
    }

    @Test
    void keepsOnlyThePathAndTheReferrerHost() {
        assertThat(AnalyticsService.normalizePath(" /gallery?search=x&tags=a#top ")).isEqualTo("/gallery");
        assertThat(AnalyticsService.normalizePath("/" + "a".repeat(300))).hasSize(255);
        assertThatThrownBy(() -> AnalyticsService.normalizePath("gallery")).isInstanceOf(BadRequestException.class);

        assertThat(AnalyticsService.referrerHost("https://www.Google.com/search?q=x")).isEqualTo("www.google.com");
        assertThat(AnalyticsService.referrerHost("android-app://com.reddit")).isNull();
        assertThat(AnalyticsService.referrerHost("not a url")).isNull();
        assertThat(AnalyticsService.referrerHost("")).isNull();
    }

    @Test
    void hashesVisitorsPerDay() {
        VisitorHasher hasher = new VisitorHasher();
        LocalDate today = LocalDate.of(2026, 11, 29);
        String a = hasher.hash(today, "203.0.113.5", "Firefox");
        assertThat(a).hasSize(64).doesNotContain("203.0.113.5");
        assertThat(hasher.hash(today, "203.0.113.5", "Firefox")).isEqualTo(a);
        assertThat(hasher.hash(today, "203.0.113.6", "Firefox")).isNotEqualTo(a);
        // a new salt every day: the same visitor cannot be followed across days
        assertThat(hasher.hash(today.plusDays(1), "203.0.113.5", "Firefox")).isNotEqualTo(a);
    }

    @Test
    void limitsVisitsPerAddressPerMinute() {
        var limiter = new VisitRateLimiter(new AnalyticsProperties(true, Duration.ofDays(90), 2, ZoneOffset.UTC));
        long minute = 60_000L * 1000;
        assertThat(limiter.tryAcquire("a", minute)).isTrue();
        assertThat(limiter.tryAcquire("a", minute + 1)).isTrue();
        assertThat(limiter.tryAcquire("a", minute + 2)).isFalse();
        assertThat(limiter.tryAcquire("b", minute + 3)).as("per address").isTrue();
        assertThat(limiter.tryAcquire("a", minute + 60_000)).as("next minute").isTrue();
    }
}
