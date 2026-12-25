package com.just.AiAutomationTranslater.translatorservice.config;

import com.github.benmanes.caffeine.cache.Cache;
import com.just.AiAutomationTranslater.translatorservice.common.cache.CacheNames;
import org.junit.jupiter.api.Test;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCache;

import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

class CacheConfigTest {

    @Test
    void cacheManager_registersTranslationAndTtsCachesWithExpectedLimits() {
        CacheManager cacheManager = new CacheConfig().cacheManager(1);
        Cache<Object, Object> translations = nativeCache(cacheManager, CacheNames.TRANSLATIONS);
        Cache<Object, Object> tts = nativeCache(cacheManager, CacheNames.TTS);

        assertThat(translations.policy().eviction().orElseThrow().getMaximum()).isEqualTo(1000);
        assertThat(tts.policy().eviction().orElseThrow().getMaximum()).isEqualTo(1024 * 1024);
    }

    @Test
    void ttsCache_evictsEntriesWhenTheirCombinedByteWeightExceedsLimit() {
        Cache<Object, Object> tts = nativeCache(new CacheConfig().cacheManager(1), CacheNames.TTS);
        byte[] firstAudio = new byte[600_000];
        byte[] secondAudio = new byte[600_000];

        tts.put("first", firstAudio);
        tts.put("second", secondAudio);
        tts.cleanUp();

        long weightedSize = tts.policy().eviction().orElseThrow().weightedSize().orElseThrow();
        assertThat(weightedSize).isLessThanOrEqualTo(1024 * 1024L);
        assertThat(tts.getIfPresent("first") == null)
                .isNotEqualTo(tts.getIfPresent("second") == null);
        assertThat(tts.estimatedSize()).isEqualTo(1);
    }

    private Cache<Object, Object> nativeCache(CacheManager cacheManager, String name) {
        return ((CaffeineCache) Objects.requireNonNull(cacheManager.getCache(name))).getNativeCache();
    }
}