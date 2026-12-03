package com.smartlogistics.order.domain.repository;

import com.smartlogistics.order.domain.model.SagaInstance;
import com.smartlogistics.order.domain.model.SagaStatus;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SagaRepository {

    void insert(SagaInstance saga);

    /** Surum kontrollu; cakismada OptimisticLockingFailureException. */
    void update(SagaInstance saga);

    Optional<SagaInstance> findByOrderId(UUID orderId);

    /** Verilen durumda ve deadline'i gecmis saga'larin siparis kimlikleri (en eskiden baslayarak). */
    List<UUID> findOverdueOrderIds(SagaStatus status, Instant now, int limit);
}
