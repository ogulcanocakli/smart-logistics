package com.smartlogistics.order.application.service;

import com.smartlogistics.order.domain.exception.DuplicateStoreCodeException;
import com.smartlogistics.order.domain.exception.StoreNotFoundException;
import com.smartlogistics.order.domain.model.Store;
import com.smartlogistics.order.domain.repository.StoreRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class StoreService {

    private final StoreRepository stores;
    private final Clock clock;

    public StoreService(StoreRepository stores, Clock clock) {
        this.stores = stores;
        this.clock = clock;
    }

    @Transactional
    public Store create(String code, String name, String city) {
        Store store = Store.create(code, name, city, Instant.now(clock));
        if (stores.existsByCode(store.code())) {
            throw new DuplicateStoreCodeException(store.code());
        }
        stores.insert(store);
        return store;
    }

    @Transactional(readOnly = true)
    public Store get(UUID id) {
        return stores.findById(id).orElseThrow(() -> new StoreNotFoundException(id));
    }

    @Transactional(readOnly = true)
    public List<Store> list() {
        return stores.findAll();
    }
}
