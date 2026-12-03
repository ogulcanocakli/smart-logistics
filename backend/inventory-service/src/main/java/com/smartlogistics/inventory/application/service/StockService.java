package com.smartlogistics.inventory.application.service;

import com.smartlogistics.inventory.application.command.AdjustStockCommand;
import com.smartlogistics.inventory.application.port.InventoryEventPublisher;
import com.smartlogistics.inventory.application.port.StockCache;
import com.smartlogistics.inventory.domain.exception.IdempotencyConflictException;
import com.smartlogistics.inventory.domain.exception.InsufficientStockException;
import com.smartlogistics.inventory.domain.exception.StockItemNotFoundException;
import com.smartlogistics.inventory.domain.model.StockAdjustment;
import com.smartlogistics.inventory.domain.model.StockItem;
import com.smartlogistics.inventory.domain.model.StockMovement;
import com.smartlogistics.inventory.domain.repository.PageQuery;
import com.smartlogistics.inventory.domain.repository.PageResult;
import com.smartlogistics.inventory.domain.repository.StockMovementRepository;
import com.smartlogistics.inventory.domain.repository.StockRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Service
public class StockService {

    private static final Logger log = LoggerFactory.getLogger(StockService.class);
    static final int MAX_IDEMPOTENCY_KEY_LENGTH = 128;

    private final StockRepository stock;
    private final StockMovementRepository movements;
    private final StockCache cache;
    private final InventoryEventPublisher events;
    private final TransactionTemplate tx;
    private final Clock clock;

    public StockService(StockRepository stock, StockMovementRepository movements, StockCache cache,
                        InventoryEventPublisher events, PlatformTransactionManager txManager, Clock clock) {
        this.stock = stock;
        this.movements = movements;
        this.cache = cache;
        this.events = events;
        this.tx = new TransactionTemplate(txManager);
        this.clock = clock;
    }

    /**
     * Stok giris / cikis / duzeltme. Idempotency-Key verilirse ayni anahtarla tekrar gelen istek ikinci kez
     * uygulanmaz (eszamanli tekrarlar dahil: benzersiz anahtar ihlali -> rollback -> mevcut sonucu dondur).
     */
    public AdjustmentResult adjust(AdjustStockCommand cmd) {
        String key = normalizeKey(cmd.idempotencyKey());
        StockAdjustment adjustment = StockAdjustment.of(cmd.type(), cmd.quantity(), cmd.reason());

        if (key != null) {
            Optional<AdjustmentResult> replay = replay(key, cmd, adjustment);
            if (replay.isPresent()) {
                return replay.get();
            }
        }
        try {
            return tx.execute(status -> doAdjust(cmd, adjustment, key));
        } catch (DuplicateKeyException e) {
            if (key == null) {
                throw e;
            }
            return replay(key, cmd, adjustment).orElseThrow(() -> e);
        }
    }

    private AdjustmentResult doAdjust(AdjustStockCommand cmd, StockAdjustment adjustment, String key) {
        Instant now = Instant.now(clock);
        UUID warehouseId = cmd.warehouseId();
        UUID productId = cmd.productId();
        BigDecimal delta = adjustment.onHandDelta();

        // Once defter kaydi: idempotency ihlali stok satiri kilitlenmeden, erken ve ucuza yakalanir.
        StockMovement movement = new StockMovement(UUID.randomUUID(), warehouseId, productId, adjustment.type(),
                adjustment.quantity(), delta, BigDecimal.ZERO, cmd.referenceId(), blankToNull(cmd.reason()), key, now);
        movements.insert(movement);

        if (delta.signum() > 0) {
            stock.ensureExists(warehouseId, productId, now);
        }
        StockItem updated = stock.applyOnHandDelta(warehouseId, productId, delta, now)
                .orElseThrow(() -> new InsufficientStockException(warehouseId, productId, delta.negate(),
                        stock.find(warehouseId, productId).map(StockItem::availableQuantity)
                                .orElse(BigDecimal.ZERO)));

        events.stockAdjusted(movement, updated);
        TransactionHooks.afterCommit(() -> cache.evict(warehouseId, productId));
        log.info("Stock adjusted warehouse={} product={} type={} delta={} onHand={}", warehouseId, productId,
                adjustment.type(), delta, updated.onHandQuantity());
        return new AdjustmentResult(movement, updated, false);
    }

    private Optional<AdjustmentResult> replay(String key, AdjustStockCommand cmd, StockAdjustment adjustment) {
        return movements.findByIdempotencyKey(key).map(existing -> {
            boolean same = existing.warehouseId().equals(cmd.warehouseId())
                    && existing.productId().equals(cmd.productId())
                    && existing.type() == adjustment.type()
                    && existing.onHandDelta().compareTo(adjustment.onHandDelta()) == 0;
            if (!same) {
                throw new IdempotencyConflictException(
                        "Idempotency-Key was already used with a different request");
            }
            StockItem current = stock.find(cmd.warehouseId(), cmd.productId()).orElseThrow(
                    () -> new StockItemNotFoundException(cmd.warehouseId(), cmd.productId()));
            return new AdjustmentResult(existing, current, true);
        });
    }

    /** Cache-aside okuma. Yalnizca goruntuleme icindir; en fazla TTL kadar eski olabilir. */
    public StockItem get(UUID warehouseId, UUID productId) {
        Optional<StockItem> cached = cache.get(warehouseId, productId);
        if (cached.isPresent()) {
            return cached.get();
        }
        StockItem item = stock.find(warehouseId, productId)
                .orElseThrow(() -> new StockItemNotFoundException(warehouseId, productId));
        cache.put(item);
        return item;
    }

    public PageResult<StockItem> search(UUID warehouseId, UUID productId, PageQuery pageQuery) {
        return stock.search(warehouseId, productId, pageQuery);
    }

    public PageResult<StockMovement> movements(UUID warehouseId, UUID productId, UUID referenceId,
                                               PageQuery pageQuery) {
        return movements.search(warehouseId, productId, referenceId, pageQuery);
    }

    private static String normalizeKey(String key) {
        if (key == null || key.isBlank()) {
            return null;
        }
        String trimmed = key.trim();
        if (trimmed.length() > MAX_IDEMPOTENCY_KEY_LENGTH) {
            throw new IllegalArgumentException(
                    "Idempotency-Key must be at most " + MAX_IDEMPOTENCY_KEY_LENGTH + " characters");
        }
        return trimmed;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
