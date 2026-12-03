package com.smartlogistics.product.application.port;

import com.smartlogistics.product.domain.model.Product;

/**
 * Urun domain event'lerini yayinlar. Cagri, urun degisikligini yapan transaction icinde olmalidir
 * (Transactional Outbox): commit olursa event garanti yayinlanir, rollback olursa hic olusmaz.
 */
public interface ProductEventPublisher {

    void productCreated(Product product);

    void productUpdated(Product product);

    void productDeactivated(Product product);
}
