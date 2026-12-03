package com.smartlogistics.order.domain.model;

import java.time.Instant;
import java.util.UUID;

/**
 * Siparis saga'sinin surec durumu (orchestration). Siparisin kendisinden ayri tutulur: step/status/deadline,
 * takilan saga'lari bulmak ve surecin neresinde oldugunu gostermek icindir.
 */
public class SagaInstance {

    public static final String TYPE = "ORDER_FULFILLMENT";

    private final UUID id;
    private final UUID orderId;
    private SagaStep step;
    private SagaStatus status;
    private final Instant startedAt;
    private Instant updatedAt;
    private Instant deadlineAt;
    private long version;

    private SagaInstance(UUID id, UUID orderId, SagaStep step, SagaStatus status, Instant startedAt,
                         Instant updatedAt, Instant deadlineAt, long version) {
        this.id = id;
        this.orderId = orderId;
        this.step = step;
        this.status = status;
        this.startedAt = startedAt;
        this.updatedAt = updatedAt;
        this.deadlineAt = deadlineAt;
        this.version = version;
    }

    public static SagaInstance start(UUID orderId, Instant deadline, Instant now) {
        return new SagaInstance(UUID.randomUUID(), orderId, SagaStep.STOCK_RESERVATION, SagaStatus.RUNNING, now, now,
                deadline, 0);
    }

    public static SagaInstance restore(UUID id, UUID orderId, SagaStep step, SagaStatus status, Instant startedAt,
                                       Instant updatedAt, Instant deadlineAt, long version) {
        return new SagaInstance(id, orderId, step, status, startedAt, updatedAt, deadlineAt, version);
    }

    /** Stok rezerve edildi: siparis onaylandi; sevkiyatin planlanmasi {@code shipmentDeadline}'a kadar beklenir. */
    public void reservationConfirmed(Instant shipmentDeadline, Instant now) {
        this.step = SagaStep.SHIPMENT_CREATION;
        this.status = SagaStatus.RUNNING;
        this.deadlineAt = shipmentDeadline;
        this.updatedAt = now;
    }

    /** Sevkiyat planlandi: saga yerine getirme adimina gecer (hazirlik/sevk/teslim; zaman asimi yok). */
    public void shipmentCreated(Instant now) {
        this.step = SagaStep.FULFILLMENT;
        this.status = SagaStatus.RUNNING;
        this.deadlineAt = null;
        this.updatedAt = now;
    }

    /** Siparis teslim edildi: saga basariyla tamamlandi. */
    public void completed(Instant now) {
        this.step = SagaStep.FULFILLMENT;
        this.status = SagaStatus.COMPLETED;
        this.deadlineAt = null;
        this.updatedAt = now;
    }

    /** Rezervasyon basarisiz: serbest birakilacak bir sey yok, saga basarisiz biter. */
    public void reservationFailed(Instant now) {
        this.status = SagaStatus.FAILED;
        this.deadlineAt = null;
        this.updatedAt = now;
    }

    /** Compensation basladi: stok serbest birakma onayi {@code deadline}'a kadar beklenir. */
    public void compensating(Instant deadline, Instant now) {
        this.step = SagaStep.COMPENSATION;
        this.status = SagaStatus.COMPENSATING;
        this.deadlineAt = deadline;
        this.updatedAt = now;
    }

    public void cancelled(Instant now) {
        this.step = SagaStep.COMPENSATION;
        this.status = SagaStatus.CANCELLED;
        this.deadlineAt = null;
        this.updatedAt = now;
    }

    public void failed(Instant now) {
        this.status = SagaStatus.FAILED;
        this.deadlineAt = null;
        this.updatedAt = now;
    }

    public boolean isOverdue(Instant now) {
        return deadlineAt != null && deadlineAt.isBefore(now) && !status.isFinished();
    }

    public void markPersisted(long newVersion) {
        this.version = newVersion;
    }

    public UUID getId() { return id; }
    public UUID getOrderId() { return orderId; }
    public SagaStep getStep() { return step; }
    public SagaStatus getStatus() { return status; }
    public Instant getStartedAt() { return startedAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Instant getDeadlineAt() { return deadlineAt; }
    public long getVersion() { return version; }
}
