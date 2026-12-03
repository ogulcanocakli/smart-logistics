package com.smartlogistics.inventory.infrastructure.cache;

import com.smartlogistics.inventory.application.port.StockCache;
import com.smartlogistics.inventory.domain.model.StockItem;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Redis hash tabanli cache; Redis erisilemezse sessizce (log ile) cache'siz calisir. */
@Component
public class RedisStockCache implements StockCache {

    private static final Logger log = LoggerFactory.getLogger(RedisStockCache.class);

    private final StringRedisTemplate redis;
    private final Duration ttl;

    public RedisStockCache(StringRedisTemplate redis, @Value("${inventory.cache.ttl:30s}") Duration ttl) {
        this.redis = redis;
        this.ttl = ttl;
    }

    static String key(UUID warehouseId, UUID productId) {
        return "stock:" + warehouseId + ":" + productId;
    }

    @Override
    public Optional<StockItem> get(UUID warehouseId, UUID productId) {
        try {
            Map<Object, Object> h = redis.opsForHash().entries(key(warehouseId, productId));
            if (h.isEmpty()) {
                return Optional.empty();
            }
            return Optional.of(new StockItem(UUID.fromString((String) h.get("id")), warehouseId, productId,
                    new BigDecimal((String) h.get("onHand")), new BigDecimal((String) h.get("reserved")),
                    Long.parseLong((String) h.get("version")), Instant.parse((String) h.get("createdAt")),
                    Instant.parse((String) h.get("updatedAt"))));
        } catch (RuntimeException e) {
            log.warn("Stock cache read failed, falling back to database: {}", e.toString());
            return Optional.empty();
        }
    }

    @Override
    public void put(StockItem item) {
        try {
            String key = key(item.warehouseId(), item.productId());
            Map<String, String> h = new HashMap<>();
            h.put("id", item.id().toString());
            h.put("onHand", item.onHandQuantity().toPlainString());
            h.put("reserved", item.reservedQuantity().toPlainString());
            h.put("version", Long.toString(item.version()));
            h.put("createdAt", item.createdAt().toString());
            h.put("updatedAt", item.updatedAt().toString());
            redis.opsForHash().putAll(key, h);
            redis.expire(key, ttl);
        } catch (RuntimeException e) {
            log.warn("Stock cache write failed: {}", e.toString());
        }
    }

    @Override
    public void evict(UUID warehouseId, UUID productId) {
        try {
            redis.delete(key(warehouseId, productId));
        } catch (RuntimeException e) {
            log.warn("Stock cache eviction failed (entry expires by TTL): {}", e.toString());
        }
    }
}
