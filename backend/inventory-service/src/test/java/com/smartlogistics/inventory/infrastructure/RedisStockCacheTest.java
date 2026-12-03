package com.smartlogistics.inventory.infrastructure;

import com.smartlogistics.inventory.domain.model.StockItem;
import com.smartlogistics.inventory.infrastructure.cache.RedisStockCache;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Redis erisilemez oldugunda cache istisna firlatmamali; servis cache'siz devam etmeli. */
class RedisStockCacheTest {

    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final RedisStockCache cache = new RedisStockCache(redis, Duration.ofSeconds(30));
    private final UUID warehouseId = UUID.randomUUID();
    private final UUID productId = UUID.randomUUID();

    @Test
    void readFailureFallsBackToEmpty() {
        when(redis.opsForHash()).thenThrow(new RedisConnectionFailureException("down"));

        assertThat(cache.get(warehouseId, productId)).isEmpty();
    }

    @Test
    void writeAndEvictFailuresAreSwallowed() {
        when(redis.opsForHash()).thenThrow(new RedisConnectionFailureException("down"));
        when(redis.delete(org.mockito.ArgumentMatchers.anyString()))
                .thenThrow(new RedisConnectionFailureException("down"));
        StockItem item = new StockItem(UUID.randomUUID(), warehouseId, productId, BigDecimal.TEN, BigDecimal.ONE,
                0, Instant.now(), Instant.now());

        assertThatCode(() -> cache.put(item)).doesNotThrowAnyException();
        assertThatCode(() -> cache.evict(warehouseId, productId)).doesNotThrowAnyException();
    }
}
