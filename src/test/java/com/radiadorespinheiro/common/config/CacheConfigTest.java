package com.radiadorespinheiro.common.config;

import com.github.benmanes.caffeine.cache.Cache;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class CacheConfigTest {
    @Test
    void shouldApplyConfiguredCapacityAndExpirationToEachCache() {
        var manager = new CacheConfig().cacheManager("maximumSize=2,expireAfterWrite=5m,recordStats");
        for (String name : manager.getCacheNames()) {
            var cache = manager.getCache(name);
            assertThat(cache).isNotNull();
            var nativeCache = (Cache<?, ?>) cache.getNativeCache();
            assertThat(nativeCache.policy().expireAfterWrite().orElseThrow().getExpiresAfter())
                    .isEqualTo(Duration.ofMinutes(5));
            for (int i = 0; i < 10; i++) {
                cache.put(i, "result");
            }
            nativeCache.cleanUp();
            assertThat(nativeCache.estimatedSize()).isLessThanOrEqualTo(2);
        }
    }

    @Test
    void shouldDiscardExpiredEntries() {
        var cache = new CacheConfig().cacheManager("maximumSize=2,expireAfterWrite=0s")
                .getCache("dashboard-revenue");
        cache.put("period", "summary");
        assertThat(cache.get("period")).isNull();
    }
}
