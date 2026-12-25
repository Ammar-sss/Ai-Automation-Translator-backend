package com.just.AiAutomationTranslater.translatorservice.config;

import com.github.benmanes.caffeine.cache.Caffeine;
import com.just.AiAutomationTranslater.translatorservice.common.cache.CacheNames;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

@Configuration
@EnableCaching
public class CacheConfig {

    @Bean
    public CacheManager cacheManager(@Value("${app.cache.tts-max-mb:64}") long ttsMaxMb) {
        CaffeineCacheManager manager = new CaffeineCacheManager();

        // Small JSON answers: counting entries is fine
        manager.registerCustomCache(CacheNames.TRANSLATIONS, Caffeine.newBuilder()
                .maximumSize(1000)
                .expireAfterWrite(Duration.ofHours(24))
                .recordStats()
                .build());

        // MP3 audio: limit by total bytes, not by number of entries
        manager.registerCustomCache(CacheNames.TTS, Caffeine.newBuilder()
                .maximumWeight(ttsMaxMb * 1024 * 1024)
                .weigher((Object _, Object value) -> value instanceof byte[] b ? b.length : 1)
                .expireAfterWrite(Duration.ofHours(24))
                .recordStats()
                .build());

        return manager;
    }
}