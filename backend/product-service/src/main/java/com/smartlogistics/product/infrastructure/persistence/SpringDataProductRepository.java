package com.smartlogistics.product.infrastructure.persistence;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.UUID;

interface SpringDataProductRepository extends JpaRepository<ProductEntity, UUID> {

    boolean existsBySku(String sku);

    boolean existsBySkuAndIdNot(String sku, UUID id);

    boolean existsByBarcode(String barcode);

    boolean existsByBarcodeAndIdNot(String barcode, UUID id);

    @Query("""
            select p from ProductEntity p
            where (:categoryId is null or p.categoryId = :categoryId)
              and (:active is null or p.active = :active)
              and (lower(p.name) like :pattern
                   or lower(p.sku) like :pattern
                   or p.barcode = :barcode)
            """)
    /** pattern her zaman dolu (arama yoksa "%"); null parametre PostgreSQL'de tip cikarimini bozar. */
    Page<ProductEntity> search(@Param("pattern") String pattern, @Param("barcode") String barcode,
                               @Param("categoryId") UUID categoryId, @Param("active") Boolean active,
                               Pageable pageable);
}
