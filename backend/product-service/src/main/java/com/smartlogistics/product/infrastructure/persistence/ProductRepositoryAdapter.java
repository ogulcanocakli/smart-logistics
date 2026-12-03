package com.smartlogistics.product.infrastructure.persistence;

import com.smartlogistics.product.domain.model.Product;
import com.smartlogistics.product.domain.repository.PageQuery;
import com.smartlogistics.product.domain.repository.PageResult;
import com.smartlogistics.product.domain.repository.ProductRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Repository;

import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Repository
class ProductRepositoryAdapter implements ProductRepository {

    private static final Set<String> SORTABLE = Set.of("sku", "name", "createdAt", "updatedAt");

    private final SpringDataProductRepository jpa;

    ProductRepositoryAdapter(SpringDataProductRepository jpa) {
        this.jpa = jpa;
    }

    @Override
    public Product save(Product product) {
        ProductEntity entity = jpa.findById(product.getId()).orElseGet(() -> new ProductEntity(product.getId()));
        entity.setSku(product.getSku());
        entity.setBarcode(product.getBarcode());
        entity.setName(product.getName());
        entity.setDescription(product.getDescription());
        entity.setCategoryId(product.getCategoryId());
        entity.setUnit(product.getUnit());
        entity.setActive(product.isActive());
        entity.setCreatedAt(product.getCreatedAt());
        entity.setUpdatedAt(product.getUpdatedAt());
        return toDomain(jpa.saveAndFlush(entity));
    }

    @Override
    public Optional<Product> findById(UUID id) {
        return jpa.findById(id).map(ProductRepositoryAdapter::toDomain);
    }

    @Override
    public boolean existsBySku(String sku) {
        return jpa.existsBySku(sku);
    }

    @Override
    public boolean existsBySkuAndIdNot(String sku, UUID id) {
        return jpa.existsBySkuAndIdNot(sku, id);
    }

    @Override
    public boolean existsByBarcode(String barcode) {
        return jpa.existsByBarcode(barcode);
    }

    @Override
    public boolean existsByBarcodeAndIdNot(String barcode, UUID id) {
        return jpa.existsByBarcodeAndIdNot(barcode, id);
    }

    @Override
    public PageResult<Product> search(String query, UUID categoryId, Boolean active, PageQuery pq) {
        String q = query == null || query.isBlank() ? null : query.trim();
        String pattern = q == null ? "%" : "%" + q.toLowerCase(Locale.ROOT) + "%";
        String sortBy = SORTABLE.contains(pq.sortBy()) ? pq.sortBy() : "createdAt";
        Sort sort = Sort.by(pq.descending() ? Sort.Direction.DESC : Sort.Direction.ASC, sortBy);
        Page<ProductEntity> page = jpa.search(pattern, q, categoryId, active, PageRequest.of(pq.page(), pq.size(), sort));
        return new PageResult<>(page.getContent().stream().map(ProductRepositoryAdapter::toDomain).toList(),
                page.getNumber(), page.getSize(), page.getTotalElements(), page.getTotalPages());
    }

    private static Product toDomain(ProductEntity e) {
        return Product.restore(e.getId(), e.getSku(), e.getBarcode(), e.getName(), e.getDescription(),
                e.getCategoryId(), e.getUnit(), e.isActive(), e.getCreatedAt(), e.getUpdatedAt(), e.getVersion());
    }
}
