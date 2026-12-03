package com.smartlogistics.inventory.infrastructure;

import com.smartlogistics.inventory.application.command.AdjustStockCommand;
import com.smartlogistics.inventory.application.command.ReserveStockCommand;
import com.smartlogistics.inventory.application.service.AdjustmentResult;
import com.smartlogistics.inventory.application.service.ReservationResult;
import com.smartlogistics.inventory.application.service.ReservationService;
import com.smartlogistics.inventory.application.service.StockService;
import com.smartlogistics.inventory.domain.exception.InsufficientStockException;
import com.smartlogistics.inventory.domain.model.MovementType;
import com.smartlogistics.inventory.domain.model.ReservationStatus;
import com.smartlogistics.inventory.domain.model.StockItem;
import com.smartlogistics.inventory.domain.repository.StockMovementRepository;
import com.smartlogistics.inventory.domain.repository.StockMovementRepository.LedgerTotals;
import com.smartlogistics.inventory.domain.repository.StockRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Milestone 2 kabul kriteri: eszamanli siparislerde stok negatif olmaz ve duplicate rezervasyon olusmaz. */
class InventoryConcurrencyIntegrationTest extends AbstractIntegrationTest {

    @Autowired StockService stockService;
    @Autowired ReservationService reservationService;
    @Autowired StockRepository stockRepository;
    @Autowired StockMovementRepository movementRepository;
    @Autowired JdbcClient jdbc;

    private void stockIn(UUID warehouseId, UUID productId, String quantity) {
        stockService.adjust(new AdjustStockCommand(warehouseId, productId, MovementType.IN,
                new BigDecimal(quantity), null, null, null));
    }

    private ReserveStockCommand reserveCmd(UUID orderId, UUID warehouseId, UUID productId, String quantity) {
        return new ReserveStockCommand(orderId, warehouseId,
                List.of(new ReserveStockCommand.Line(productId, new BigDecimal(quantity))));
    }

    /** Tum gorevleri ayni anda baslatir ve sonuclari (basari ya da istisna) toplar. */
    private <T> List<Object> runConcurrently(List<Callable<T>> tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        CountDownLatch ready = new CountDownLatch(tasks.size());
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Object>> futures = new ArrayList<>();
        for (Callable<T> task : tasks) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                go.await();
                try {
                    return task.call();
                } catch (Exception e) {
                    return e;
                }
            }));
        }
        ready.await();
        go.countDown();
        List<Object> results = new ArrayList<>();
        for (Future<Object> f : futures) {
            results.add(f.get(60, TimeUnit.SECONDS));
        }
        pool.shutdownNow();
        return results;
    }

    /** Defter toplamlari bakiyeye esit olmali ve degismezler korunmali. */
    private void assertConsistent(UUID warehouseId, UUID productId) {
        StockItem item = stockRepository.find(warehouseId, productId).orElseThrow();
        LedgerTotals totals = movementRepository.totals(warehouseId, productId);
        assertThat(item.onHandQuantity()).isGreaterThanOrEqualTo(BigDecimal.ZERO);
        assertThat(item.reservedQuantity()).isGreaterThanOrEqualTo(BigDecimal.ZERO);
        assertThat(item.reservedQuantity()).isLessThanOrEqualTo(item.onHandQuantity());
        assertThat(totals.onHand()).isEqualByComparingTo(item.onHandQuantity());
        assertThat(totals.reserved()).isEqualByComparingTo(item.reservedQuantity());
    }

    @Test
    void manyConcurrentOrdersCannotOversellStock() throws Exception {
        UUID warehouseId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        stockIn(warehouseId, productId, "10");

        List<Callable<ReservationResult>> tasks = new ArrayList<>();
        for (int i = 0; i < 25; i++) {
            UUID orderId = UUID.randomUUID();
            tasks.add(() -> reservationService.reserve(reserveCmd(orderId, warehouseId, productId, "1")));
        }
        List<Object> results = runConcurrently(tasks);

        long successes = results.stream().filter(r -> r instanceof ReservationResult).count();
        long insufficient = results.stream().filter(r -> r instanceof InsufficientStockException).count();
        assertThat(successes).isEqualTo(10);
        assertThat(insufficient).isEqualTo(15);

        StockItem item = stockRepository.find(warehouseId, productId).orElseThrow();
        assertThat(item.reservedQuantity()).isEqualByComparingTo("10");
        assertThat(item.availableQuantity()).isEqualByComparingTo("0");
        assertConsistent(warehouseId, productId);
    }

    @Test
    void twoOrdersRacingForTheLastUnitOnlyOneWins() throws Exception {
        UUID warehouseId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        stockIn(warehouseId, productId, "1");

        List<Object> results = runConcurrently(List.of(
                () -> reservationService.reserve(reserveCmd(UUID.randomUUID(), warehouseId, productId, "1")),
                () -> reservationService.reserve(reserveCmd(UUID.randomUUID(), warehouseId, productId, "1"))));

        assertThat(results).filteredOn(r -> r instanceof ReservationResult).hasSize(1);
        assertThat(results).filteredOn(r -> r instanceof InsufficientStockException).hasSize(1);
        assertConsistent(warehouseId, productId);
    }

    @Test
    void sameOrderSubmittedConcurrentlyReservesOnlyOnce() throws Exception {
        UUID warehouseId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        stockIn(warehouseId, productId, "10");

        List<Callable<ReservationResult>> tasks = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            tasks.add(() -> reservationService.reserve(reserveCmd(orderId, warehouseId, productId, "2")));
        }
        List<Object> results = runConcurrently(tasks);

        assertThat(results).allMatch(r -> r instanceof ReservationResult)
                .as("every duplicate request must succeed (one creates, others replay)");
        assertThat(results.stream().map(r -> (ReservationResult) r).filter(r -> !r.replayed()).count()).isEqualTo(1);
        assertThat(reservationService.findByOrder(orderId)).hasSize(1);
        assertThat(stockRepository.find(warehouseId, productId).orElseThrow().reservedQuantity())
                .isEqualByComparingTo("2");
        assertConsistent(warehouseId, productId);
    }

    @Test
    void concurrentReleasesDecrementReservedOnlyOnce() throws Exception {
        UUID warehouseId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        stockIn(warehouseId, productId, "10");
        UUID reservationId = reservationService.reserve(reserveCmd(orderId, warehouseId, productId, "5"))
                .reservations().get(0).id();

        List<Callable<Object>> tasks = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            tasks.add(() -> reservationService.release(reservationId));
        }
        List<Object> results = runConcurrently(tasks);

        assertThat(results).noneMatch(r -> r instanceof Exception);
        StockItem item = stockRepository.find(warehouseId, productId).orElseThrow();
        assertThat(item.reservedQuantity()).isEqualByComparingTo("0");
        assertThat(item.onHandQuantity()).isEqualByComparingTo("10");
        assertThat(reservationService.get(reservationId).status()).isEqualTo(ReservationStatus.RELEASED);
        assertConsistent(warehouseId, productId);
    }

    @Test
    void stockOutAndReservationsRacingNeverBreakInvariants() throws Exception {
        UUID warehouseId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        stockIn(warehouseId, productId, "10");

        List<Callable<Object>> tasks = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            UUID orderId = UUID.randomUUID();
            tasks.add(() -> reservationService.reserve(reserveCmd(orderId, warehouseId, productId, "1")));
            tasks.add(() -> stockService.adjust(new AdjustStockCommand(warehouseId, productId, MovementType.OUT,
                    BigDecimal.ONE, null, null, null)));
        }
        List<Object> results = runConcurrently(tasks);

        assertThat(results).allMatch(r -> !(r instanceof Exception) || r instanceof InsufficientStockException);
        // Ne olursa olsun: 0 <= reserved <= onHand ve defter bakiyeyle birebir ayni.
        assertConsistent(warehouseId, productId);
    }

    @Test
    void multiItemReservationIsAllOrNothing() {
        UUID warehouseId = UUID.randomUUID();
        UUID plenty = UUID.randomUUID();
        UUID scarce = UUID.randomUUID();
        stockIn(warehouseId, plenty, "10");
        stockIn(warehouseId, scarce, "1");
        UUID orderId = UUID.randomUUID();

        assertThatThrownBy(() -> reservationService.reserve(new ReserveStockCommand(orderId, warehouseId, List.of(
                new ReserveStockCommand.Line(plenty, new BigDecimal("3")),
                new ReserveStockCommand.Line(scarce, new BigDecimal("2"))))))
                .isInstanceOf(InsufficientStockException.class);

        assertThat(reservationService.findByOrder(orderId)).isEmpty();
        assertThat(stockRepository.find(warehouseId, plenty).orElseThrow().reservedQuantity())
                .isEqualByComparingTo("0");
        assertConsistent(warehouseId, plenty);
        assertConsistent(warehouseId, scarce);
    }

    @Test
    void concurrentMultiItemOrdersInOppositeOrderDoNotDeadlock() throws Exception {
        UUID warehouseId = UUID.randomUUID();
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        stockIn(warehouseId, a, "50");
        stockIn(warehouseId, b, "50");

        List<Callable<ReservationResult>> tasks = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            UUID orderId = UUID.randomUUID();
            boolean flip = i % 2 == 0;
            tasks.add(() -> reservationService.reserve(new ReserveStockCommand(orderId, warehouseId, List.of(
                    new ReserveStockCommand.Line(flip ? a : b, BigDecimal.ONE),
                    new ReserveStockCommand.Line(flip ? b : a, BigDecimal.ONE)))));
        }
        List<Object> results = runConcurrently(tasks);

        assertThat(results).allMatch(r -> r instanceof ReservationResult);
        assertThat(stockRepository.find(warehouseId, a).orElseThrow().reservedQuantity()).isEqualByComparingTo("20");
        assertThat(stockRepository.find(warehouseId, b).orElseThrow().reservedQuantity()).isEqualByComparingTo("20");
        assertConsistent(warehouseId, a);
        assertConsistent(warehouseId, b);
    }

    @Test
    void sameIdempotencyKeyAppliedConcurrentlyChangesStockOnce() throws Exception {
        UUID warehouseId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        String key = "key-" + UUID.randomUUID();
        AtomicInteger created = new AtomicInteger();

        List<Callable<AdjustmentResult>> tasks = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            tasks.add(() -> {
                AdjustmentResult r = stockService.adjust(new AdjustStockCommand(warehouseId, productId,
                        MovementType.IN, new BigDecimal("7"), null, null, key));
                if (!r.replayed()) {
                    created.incrementAndGet();
                }
                return r;
            });
        }
        List<Object> results = runConcurrently(tasks);

        assertThat(results).allMatch(r -> r instanceof AdjustmentResult);
        assertThat(created.get()).isEqualTo(1);
        assertThat(stockRepository.find(warehouseId, productId).orElseThrow().onHandQuantity())
                .isEqualByComparingTo("7");
        assertConsistent(warehouseId, productId);
    }

    @Test
    void databaseConstraintsRejectInvalidBalancesEvenWithDirectSql() {
        UUID warehouseId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        stockIn(warehouseId, productId, "5");

        assertThatThrownBy(() -> jdbc.sql("UPDATE stock_items SET on_hand_quantity = -1 "
                + "WHERE warehouse_id = :w AND product_id = :p").param("w", warehouseId).param("p", productId).update())
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.sql("UPDATE stock_items SET reserved_quantity = on_hand_quantity + 1 "
                + "WHERE warehouse_id = :w AND product_id = :p").param("w", warehouseId).param("p", productId).update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
