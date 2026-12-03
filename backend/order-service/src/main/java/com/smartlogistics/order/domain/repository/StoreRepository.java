package com.smartlogistics.order.domain.repository;

import com.smartlogistics.order.domain.model.Store;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface StoreRepository {

    void insert(Store store);

    Optional<Store> findById(UUID id);

    boolean existsByCode(String code);

    List<Store> findAll();
}
