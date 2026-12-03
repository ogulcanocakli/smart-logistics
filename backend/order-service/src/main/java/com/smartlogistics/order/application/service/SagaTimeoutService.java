package com.smartlogistics.order.application.service;

import com.smartlogistics.order.application.port.OrderEventPublisher;
import com.smartlogistics.order.domain.model.Order;
import com.smartlogistics.order.domain.model.OrderStatus;
import com.smartlogistics.order.domain.model.SagaInstance;
import com.smartlogistics.order.domain.model.SagaStatus;
import com.smartlogistics.order.domain.model.SagaStep;
import com.smartlogistics.order.domain.repository.OrderRepository;
import com.smartlogistics.order.domain.repository.SagaRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Takilan saga'lari kurtarir (cevap hic gelmeyen servis, kaybolan mesaj vb.):
 * <ul>
 *   <li>Rezervasyon cevabi suresinde gelmezse siparis iptal/compensation akisina alinir: gec gelen bir rezervasyon
 *       sizmasin diye OrderCancellationRequested yayinlanir.</li>
 *   <li>Compensation onayi suresinde gelmezse siparis FAILED olur ve manuel mudahale gerektirir.</li>
 * </ul>
 * Her siparis kendi transaction'inda ve surum kontrollu islenir; birden fazla instance cakisirsa biri
 * OptimisticLockingFailureException alir ve atlar.
 */
@Service
public class SagaTimeoutService {

    private static final Logger log = LoggerFactory.getLogger(SagaTimeoutService.class);
    static final String ACTOR_TIMEOUT = "system:saga-timeout";
    public static final String REASON_RESERVATION_TIMEOUT = "RESERVATION_TIMEOUT";
    public static final String REASON_SHIPMENT_TIMEOUT = "SHIPMENT_TIMEOUT";
    public static final String REASON_COMPENSATION_TIMEOUT = "COMPENSATION_TIMEOUT";
    private static final int BATCH = 50;

    private final OrderRepository orders;
    private final SagaRepository sagas;
    private final OrderEventPublisher events;
    private final SagaProperties properties;
    private final OrderSagaService sagaService;
    private final TransactionTemplate tx;
    private final Clock clock;

    public SagaTimeoutService(OrderRepository orders, SagaRepository sagas, OrderEventPublisher events,
                              SagaProperties properties, OrderSagaService sagaService,
                              PlatformTransactionManager txManager, Clock clock) {
        this.orders = orders;
        this.sagas = sagas;
        this.events = events;
        this.properties = properties;
        this.sagaService = sagaService;
        this.tx = new TransactionTemplate(txManager);
        this.clock = clock;
    }

    /** @return bu turda islenen siparis sayisi */
    public int processOverdue() {
        Instant now = Instant.now(clock);
        int handled = 0;
        for (UUID orderId : sagas.findOverdueOrderIds(SagaStatus.RUNNING, now, BATCH)) {
            handled += safely(orderId, () -> timeoutRunningStep(orderId));
        }
        for (UUID orderId : sagas.findOverdueOrderIds(SagaStatus.COMPENSATING, now, BATCH)) {
            handled += safely(orderId, () -> timeoutCompensation(orderId));
        }
        return handled;
    }

    private int safely(UUID orderId, java.util.function.BooleanSupplier action) {
        try {
            return action.getAsBoolean() ? 1 : 0;
        } catch (OptimisticLockingFailureException e) {
            log.info("Saga timeout for order {} skipped: modified concurrently", orderId);
            return 0;
        } catch (RuntimeException e) {
            log.error("Saga timeout handling failed for order {}", orderId, e);
            return 0;
        }
    }

    /** RUNNING saga'nin suresi doldu: hangi adimda takildigina gore telafi baslatilir. */
    private boolean timeoutRunningStep(UUID orderId) {
        return Boolean.TRUE.equals(tx.execute(status -> {
            Instant now = Instant.now(clock);
            SagaInstance saga = sagas.findByOrderId(orderId).orElse(null);
            Order order = orders.findById(orderId).orElse(null);
            if (saga == null || order == null || !saga.isOverdue(now) || saga.getStatus() != SagaStatus.RUNNING) {
                return false; // bu arada cevap geldi
            }
            if (saga.getStep() == SagaStep.STOCK_RESERVATION && order.getStatus() == OrderStatus.RESERVING_STOCK) {
                // Cevap kaybolmus veya rezervasyon gec tamamlanabilir: ne olursa olsun serbest birakilsin.
                order.requestCancellation(REASON_RESERVATION_TIMEOUT, ACTOR_TIMEOUT, now);
                saga.compensating(now.plus(properties.cancellationTimeout()), now);
                orders.update(order);
                sagas.update(saga);
                events.cancellationRequested(order, REASON_RESERVATION_TIMEOUT, ACTOR_TIMEOUT);
                log.warn("Reservation timed out for order {}; compensation started", orderId);
                return true;
            }
            if (saga.getStep() == SagaStep.SHIPMENT_CREATION && order.getStatus() == OrderStatus.CONFIRMED) {
                // Sevkiyat planlanamadi: stok serbest birakilir (gec olusan sevkiyat OrderCancellationRequested ile iptal edilir).
                sagaService.startShipmentCompensation(order, saga, REASON_SHIPMENT_TIMEOUT, ACTOR_TIMEOUT);
                log.warn("Shipment planning timed out for order {}; compensation started", orderId);
                return true;
            }
            return false;
        }));
    }

    private boolean timeoutCompensation(UUID orderId) {
        return Boolean.TRUE.equals(tx.execute(status -> {
            Instant now = Instant.now(clock);
            SagaInstance saga = sagas.findByOrderId(orderId).orElse(null);
            Order order = orders.findById(orderId).orElse(null);
            if (saga == null || order == null || !saga.isOverdue(now) || saga.getStatus() != SagaStatus.COMPENSATING
                    || order.getStatus() != OrderStatus.CANCELLATION_PENDING) {
                return false;
            }
            order.failCompensation(REASON_COMPENSATION_TIMEOUT, ACTOR_TIMEOUT, now);
            saga.failed(now);
            orders.update(order);
            sagas.update(saga);
            events.orderFailed(order, REASON_COMPENSATION_TIMEOUT,
                    "Stock release was not acknowledged in time; manual intervention required");
            log.error("Compensation timed out for order {}; manual intervention required", orderId);
            return true;
        }));
    }

    /** Test/izleme icin: bekleyen (suresi dolmamis) saga sayisi degil, suresi dolanlarin kimlikleri. */
    List<UUID> overdueReservations() {
        return sagas.findOverdueOrderIds(SagaStatus.RUNNING, Instant.now(clock), BATCH);
    }
}
