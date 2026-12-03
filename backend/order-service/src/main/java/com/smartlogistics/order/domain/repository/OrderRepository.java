package com.smartlogistics.order.domain.repository;

import com.smartlogistics.order.domain.model.Order;
import com.smartlogistics.order.domain.model.OrderStatus;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface OrderRepository {

    /** Siparisi, kalemlerini ve ilk durum gecmisini kaydeder. idempotency_key cakismasinda DuplicateKeyException. */
    void insert(Order order);

    /**
     * Durum/neden degisikliklerini ve bekleyen gecmis kayitlarini yazar. Surum kontrollu: kayit bu arada baska bir
     * islem tarafindan degistirildiyse OptimisticLockingFailureException firlatir (lost update yok).
     */
    void update(Order order);

    Optional<Order> findById(UUID id);

    Optional<Order> findByIdempotencyKey(String key);

    PageResult<Order> search(OrderStatus status, UUID storeId, PageQuery pageQuery);

    /** ORD-yyyyMMdd-000001 bicimli, veritabani sequence'ine dayali siparis numarasi. */
    String nextOrderNumber(Instant now);
}
