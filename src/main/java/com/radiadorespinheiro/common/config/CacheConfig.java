package com.radiadorespinheiro.common.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.cache.transaction.TransactionAwareCacheManagerProxy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class CacheConfig {

    @Bean
    public CacheManager cacheManager(@Value("${spring.cache.caffeine.spec}") String spec) {
        CaffeineCacheManager manager = new CaffeineCacheManager(
                "dashboard-summary", "categories", "products", "products-active");
        manager.setCacheSpecification(spec);
        manager.setAllowNullValues(false);
        // Mutations inside a transaction invalidate only after a successful commit.
        return new TransactionAwareCacheManagerProxy(manager);
    }
}
