package com.smartlogistics.notification.domain.repository;

import com.smartlogistics.notification.domain.model.Subscription;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SubscriptionRepository {

    /** Ayni (kanal, hedef, event, magaza) icin ikinci kayit DuplicateKeyException firlatir. */
    void insert(Subscription subscription);

    List<Subscription> findAll();

    Optional<Subscription> findById(UUID id);

    boolean delete(UUID id);

    /** Magaza bos abonelikler tum magazalari, dolu olanlar yalnizca kendi magazasini kapsar. */
    List<Subscription> findMatching(String eventType, UUID storeId);
}
