package com.qpaperqc.backend.infrastructure.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;

@Configuration
@EnableAsync
public class AsyncConfig {

    /**
     * Backs every {@code @Async} method in the app (currently just manuscript extraction jobs).
     * Bounded deliberately — extraction jobs are long-running (minutes, chunked Gemini calls),
     * so this is sized for a handful of concurrent uploads, not high throughput. Core = max: a
     * ThreadPoolTaskExecutor only grows past its core size once the queue is full, so a smaller
     * core would leave the third job waiting while two run.
     */
    @Bean(name = "taskExecutor")
    public Executor taskExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(4);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(50);
        executor.setThreadNamePrefix("async-job-");
        executor.initialize();
        return executor;
    }
}
