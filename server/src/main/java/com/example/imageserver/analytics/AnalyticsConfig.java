package com.example.imageserver.analytics;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Turns on @Scheduled, used for the nightly deletion of old visits. */
@Configuration
@EnableScheduling
class AnalyticsConfig {
}
