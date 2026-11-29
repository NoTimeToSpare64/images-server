package com.example.imageserver.bulk;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration
class BulkUploadConfig {

    /** Separate, bounded thread pool so bulk uploads don't slow down the rest of the server. */
    @Bean
    ThreadPoolTaskExecutor bulkUploadExecutor(BulkUploadProperties properties) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("bulk-upload-");
        executor.setCorePoolSize(properties.parallelJobs());
        executor.setMaxPoolSize(properties.parallelJobs());
        executor.setQueueCapacity(properties.queueCapacity());
        executor.setWaitForTasksToCompleteOnShutdown(false);
        executor.initialize();
        return executor;
    }
}
