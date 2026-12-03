package com.smartlogistics.inventory.application.service;

import com.smartlogistics.inventory.application.command.ReserveStockCommand;
import com.smartlogistics.inventory.application.port.InventoryEventPublisher;
import com.smartlogistics.inventory.application.port.StockCache;
import com.smartlogistics.inventory.domain.exception.InsufficientStockException;
import com.smartlogistics.inventory.domain.exception.ReservationConflictException;
import com.smartlogistics.inventory.domain.exception.ReservationNotFoundException;
import com.smartlogistics.inventory.domain.model.ReservationStatus;
import com.smartlogistics.inventory.domain.model.StockItem;
import com.smartlogistics.inventory.domain.model.StockMovement;
import com.smartlogistics.inventory.domain.model.StockReservation;
import com.smartlogistics.inventory.domain.repository.StockMovementRepository;
import com.smartlogistics.inventory.domain.repository.StockRepository;
import com.smartlogistics.inventory.domain.repository.StockReservationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
public class ReservationService {

    private static final Logger log = LoggerFactory.getLogger(ReservationService.class);

    private final StockRepository stock;
    private final StockMovementRepository movements;
    private final StockReservationRepository reservations;
    private final StockCache cache;
    private final InventoryEventPublisher events;
    private final PlatformTransactionManager txManager;
    private final TransactionTemplate tx;
    private final Clock clock;

    public ReservationService(StockRepository stock, StockMovementRepository movements,
                              StockReservationRepository reservations, StockCache cache,
                              InventoryEventPublisher events, PlatformTransactionManager txManager, Clock clock) {
        this.stock = stock;
        this.movements = movements;
        this.reservations = reservations;
        this.cache = cache;
        this.events = events;
        this.txManager = txManager;
        this.tx = new TransactionTemplate(txManager);
        this.clock = clock;
    }

    /**
     * Bir siparisin tum kalemlerini TEK transaction'da rezerve eder (ya hepsi ya hicbiri).
     * Idempotency anahtari (orderId, warehouseId): ayni icerikle tekrar gelen istek yeni rezervasyon uretmez,
     * mevcut sonucu doner; farkli icerikle gelirse 409.
     */
    public ReservationResult reserve(ReserveStockCommand cmd) {
        Map<UUID, BigDecimal> requested = normalize(cmd);

        Optional<ReservationResult> replay = replay(cmd, requested);
        if (replay.isPresent()) {
            return replay.get();
        }
        try {
            return tx.execute(status -> doReserve(cmd, requested));
        } catch (DuplicateKeyException e) {
            // Ayni siparis icin eszamanli bir istek kazandi; bizim transaction geri alindi, onun sonucunu dondur.
            return replay(cmd, requested).orElseThrow(() -> e);
        }
    }

    /**
     * Saga yolu (OrderCreated): MEVCUT transaction icinde (inbox transaction'i) calisir ve is kurali hatasini
     * istisna olarak degil SONUC olarak dondurur. Rezervasyon bir SAVEPOINT icinde denenir: stok yetersizse
     * yalnizca rezervasyon geri alinir, dis transaction (inbox kaydi + sonradan yazilacak InventoryReservationFailed
     * event'i) saglam kalir. Boylece business failure DLT'ye degil, saga sonucuna donusur.
     */
    public ReserveOutcome tryReserve(ReserveStockCommand cmd) {
        Map<UUID, BigDecimal> requested;
        try {
            requested = normalize(cmd);
        } catch (IllegalArgumentException e) {
            return ReserveOutcome.invalid(e.getMessage());
        }
        try {
            Optional<ReservationResult> replay = replay(cmd, requested);
            if (replay.isPresent()) {
                return ReserveOutcome.alreadyReserved(replay.get().reservations());
            }
        } catch (ReservationConflictException e) {
            return ReserveOutcome.invalid(e.getMessage());
        }
        TransactionTemplate nested = new TransactionTemplate(txManager);
        nested.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
        try {
            ReservationResult result = nested.execute(status -> doReserve(cmd, requested));
            return ReserveOutcome.reserved(result.reservations());
        } catch (InsufficientStockException e) {
            return ReserveOutcome.shortage(e);
        } catch (DuplicateKeyException e) {
            // Savepoint geri alindi; dis transaction hala gecerli. Ayni siparis icin baska bir islem kazanmis olabilir.
            return replay(cmd, requested).map(r -> ReserveOutcome.alreadyReserved(r.reservations()))
                    .orElseThrow(() -> e);
        }
    }

    private ReservationResult doReserve(ReserveStockCommand cmd, Map<UUID, BigDecimal> requested) {
        Instant now = Instant.now(clock);
        List<StockReservation> created = new ArrayList<>();
        // Her zaman ayni sirada kilitle -> iki siparis ters sirada kalem kilitleyip deadlock'a girmez.
        List<UUID> productIds = requested.keySet().stream().sorted().toList();
        for (UUID productId : productIds) {
            BigDecimal quantity = requested.get(productId);
            StockReservation reservation = new StockReservation(UUID.randomUUID(), cmd.orderId(), cmd.warehouseId(),
                    productId, quantity, ReservationStatus.ACTIVE, now, now);
            reservations.insert(reservation);
            stock.reserve(cmd.warehouseId(), productId, quantity, now).orElseThrow(() ->
                    new InsufficientStockException(cmd.warehouseId(), productId, quantity,
                            stock.find(cmd.warehouseId(), productId).map(StockItem::availableQuantity)
                                    .orElse(BigDecimal.ZERO)));
            movements.insert(StockMovement.reservation(cmd.warehouseId(), productId, quantity, cmd.orderId(), now));
            created.add(reservation);
            TransactionHooks.afterCommit(() -> cache.evict(cmd.warehouseId(), productId));
        }
        events.inventoryReserved(cmd.orderId(), cmd.warehouseId(), created);
        log.info("Stock reserved order={} warehouse={} lines={}", cmd.orderId(), cmd.warehouseId(), created.size());
        return new ReservationResult(created, false);
    }

    private Optional<ReservationResult> replay(ReserveStockCommand cmd, Map<UUID, BigDecimal> requested) {
        List<StockReservation> existing = reservations.findByOrderIdAndWarehouseId(cmd.orderId(), cmd.warehouseId());
        if (existing.isEmpty()) {
            return Optional.empty();
        }
        Map<UUID, BigDecimal> existingByProduct = new HashMap<>();
        existing.forEach(r -> existingByProduct.put(r.productId(), r.quantity()));
        boolean same = existingByProduct.keySet().equals(requested.keySet())
                && requested.entrySet().stream()
                .allMatch(e -> e.getValue().compareTo(existingByProduct.get(e.getKey())) == 0);
        if (!same) {
            throw new ReservationConflictException("Order " + cmd.orderId()
                    + " already has reservations in this warehouse with different items or quantities");
        }
        return Optional.of(new ReservationResult(existing, true));
    }

    /** Tek rezervasyon satirini serbest birakir (idempotent: zaten RELEASED ise degisiklik yapmaz). */
    public StockReservation release(UUID reservationId) {
        return tx.execute(status -> {
            StockReservation reservation = reservations.findById(reservationId)
                    .orElseThrow(() -> new ReservationNotFoundException(reservationId));
            List<StockReservation> released = new ArrayList<>();
            StockReservation result = releaseLine(reservation, Instant.now(clock), released);
            events.inventoryReleased(released);
            return result;
        });
    }

    /** Saga compensation icin: bir siparisin tum ACTIVE rezervasyonlarini serbest birakir. Rezervasyon yoksa bos doner. */
    public List<StockReservation> releaseByOrder(UUID orderId) {
        return tx.execute(status -> {
            Instant now = Instant.now(clock);
            List<StockReservation> lines = new ArrayList<>(reservations.findByOrderId(orderId));
            lines.sort(Comparator.comparing(StockReservation::warehouseId)
                    .thenComparing(StockReservation::productId));
            List<StockReservation> result = new ArrayList<>();
            List<StockReservation> released = new ArrayList<>();
            for (StockReservation line : lines) {
                result.add(releaseLine(line, now, released));
            }
            events.inventoryReleased(released);
            return result;
        });
    }

    /**
     * Saga compensation (OrderCancellationRequested): siparisin tum ACTIVE rezervasyonlarini serbest birakir ve
     * sonucu HER ZAMAN onaylar. Serbest birakilacak bir sey yoksa bile InventoryReleased (bos) yayinlanir; boylece
     * Order servisi iptali tamamlayabilir. Idempotenttir.
     */
    public List<StockReservation> releaseForCancellation(UUID orderId) {
        return tx.execute(status -> {
            Instant now = Instant.now(clock);
            List<StockReservation> lines = new ArrayList<>(reservations.findByOrderId(orderId));
            lines.sort(Comparator.comparing(StockReservation::warehouseId)
                    .thenComparing(StockReservation::productId));
            List<StockReservation> released = new ArrayList<>();
            for (StockReservation line : lines) {
                releaseLine(line, now, released);
            }
            if (released.isEmpty()) {
                events.inventoryReleaseAcknowledged(orderId);
            } else {
                events.inventoryReleased(released);
            }
            return released;
        });
    }

    public List<StockReservation> findByOrder(UUID orderId) {
        return reservations.findByOrderId(orderId);
    }

    public StockReservation get(UUID reservationId) {
        return reservations.findById(reservationId).orElseThrow(() -> new ReservationNotFoundException(reservationId));
    }

    /** @param released bu cagrida gercekten serbest birakilan satirlar eklenir (idempotent no-op'lar eklenmez). */
    private StockReservation releaseLine(StockReservation reservation, Instant now, List<StockReservation> released) {
        if (reservation.status() == ReservationStatus.CONSUMED) {
            throw new ReservationConflictException("Reservation " + reservation.id()
                    + " is already consumed and cannot be released");
        }
        if (reservation.status() == ReservationStatus.RELEASED) {
            return reservation;
        }
        // Gecisi atomik yap: eszamanli iki release'ten yalnizca biri true alir -> rezerve miktar bir kez azalir.
        if (reservations.markReleased(reservation.id(), now)) {
            stock.releaseReserved(reservation.warehouseId(), reservation.productId(), reservation.quantity(), now)
                    .orElseThrow(() -> new IllegalStateException("Reserved quantity is lower than reservation "
                            + reservation.id() + "; stock data is inconsistent"));
            movements.insert(StockMovement.release(reservation.warehouseId(), reservation.productId(),
                    reservation.quantity(), reservation.orderId(), now));
            TransactionHooks.afterCommit(() -> cache.evict(reservation.warehouseId(), reservation.productId()));
            log.info("Reservation released id={} order={}", reservation.id(), reservation.orderId());
            StockReservation updated = reservations.findById(reservation.id()).orElseThrow();
            released.add(updated);
            return updated;
        }
        return reservations.findById(reservation.id()).orElseThrow();
    }

    private static Map<UUID, BigDecimal> normalize(ReserveStockCommand cmd) {
        if (cmd.orderId() == null || cmd.warehouseId() == null) {
            throw new IllegalArgumentException("orderId and warehouseId are required");
        }
        if (cmd.lines() == null || cmd.lines().isEmpty()) {
            throw new IllegalArgumentException("At least one item is required");
        }
        Map<UUID, BigDecimal> byProduct = new HashMap<>();
        Set<UUID> seen = new HashSet<>();
        for (ReserveStockCommand.Line line : cmd.lines()) {
            if (line.productId() == null || line.quantity() == null) {
                throw new IllegalArgumentException("Each item requires productId and quantity");
            }
            if (!seen.add(line.productId())) {
                throw new IllegalArgumentException("Duplicate product in request: " + line.productId());
            }
            if (line.quantity().signum() <= 0) {
                throw new IllegalArgumentException("Reservation quantity must be positive");
            }
            if (line.quantity().stripTrailingZeros().scale() > 3) {
                throw new IllegalArgumentException("Quantity supports at most 3 decimal places");
            }
            byProduct.put(line.productId(), line.quantity().setScale(3));
        }
        return byProduct;
    }
}
