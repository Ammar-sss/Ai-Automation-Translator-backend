package com.just.AiAutomationTranslater.translatorservice.config;

import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration
@Slf4j
public class MailAsyncConfig {

    @Bean(name = "mailExecutor")
    public ThreadPoolTaskExecutor mailExecutor(MeterRegistry meterRegistry) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("mail-");
        executor.setCorePoolSize(4);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(500);
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        // Never throw on overflow: the publisher runs in the request thread's
        // after-commit callback, and a thrown rejection would 500 a registration
        // that already committed. Drop, log and count instead.
        executor.setRejectedExecutionHandler((_, _) -> {
            meterRegistry.counter("auth.verification_email", "result", "rejected").increment();
            log.error("Mail queue full; verification email dropped");
        });
        return executor;
    }
}