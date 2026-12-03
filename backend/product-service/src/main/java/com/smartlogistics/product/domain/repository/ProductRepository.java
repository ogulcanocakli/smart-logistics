package com.smartlogistics.product.domain.repository;

import com.smartlogistics.product.domain.model.Product;

import java.util.Optional;
import java.util.UUID;

/** Domain portu; implementasyonu infrastructure/persistence altindadir. */
public interface ProductRepository {

    Product save(Product product);

    Optional<Product> findById(UUID id);

    boolean existsBySku(String sku);

    boolean existsBySkuAndIdNot(String sku, UUID id);

    boolean existsByBarcode(String barcode);

    boolean existsByBarcodeAndIdNot(String barcode, UUID id);

    PageResult<Product> search(String query, UUID categoryId, Boolean active, PageQuery pageQuery);
}
