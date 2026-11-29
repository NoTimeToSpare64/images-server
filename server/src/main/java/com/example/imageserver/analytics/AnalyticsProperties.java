package com.example.imageserver.analytics;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.time.ZoneId;

/**
 * Visitor statistics (see {@link AnalyticsService}).
 *
 * @param enabled               false = visits are not recorded (the dashboard still shows older data)
 * @param retention             visits older than this are deleted (daily, and on startup)
 * @param maxEventsPerMinute    per IP address; more are silently dropped (protection against spam)
 * @param timeZone              the dashboard's days are days in this zone; default: the server's zone
 */
@ConfigurationProperties("app.analytics")
public record AnalyticsProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("90d") Duration retention,
        @DefaultValue("120") int maxEventsPerMinute,
        ZoneId timeZone) {

    public AnalyticsProperties {
        if (timeZone == null) {
            timeZone = ZoneId.systemDefault();
        }
    }
}
