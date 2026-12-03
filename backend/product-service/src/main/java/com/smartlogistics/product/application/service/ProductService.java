package com.smartlogistics.product.application.service;

import com.smartlogistics.product.application.command.ProductCommand;
import com.smartlogistics.product.application.port.ProductEventPublisher;
import com.smartlogistics.product.domain.exception.CategoryNotFoundException;
import com.smartlogistics.product.domain.exception.DuplicateBarcodeException;
import com.smartlogistics.product.domain.exception.DuplicateSkuException;
import com.smartlogistics.product.domain.exception.ProductNotFoundException;
import com.smartlogistics.product.domain.model.Product;
import com.smartlogistics.product.domain.repository.CategoryRepository;
import com.smartlogistics.product.domain.repository.PageQuery;
import com.smartlogistics.product.domain.repository.PageResult;
import com.smartlogistics.product.domain.repository.ProductRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

@Service
public class ProductService {

    private static final Logger log = LoggerFactory.getLogger(ProductService.class);

    private final ProductRepository products;
    private final CategoryRepository categories;
    private final ProductEventPublisher events;
    private final Clock clock;

    public ProductService(ProductRepository products, CategoryRepository categories,
                          ProductEventPublisher events, Clock clock) {
        this.products = products;
        this.categories = categories;
        this.events = events;
        this.clock = clock;
    }

    @Transactional
    public Product create(ProductCommand cmd) {
        Product product = Product.create(cmd.sku(), cmd.barcode(), cmd.name(), cmd.description(),
                cmd.categoryId(), cmd.unit(), cmd.active(), Instant.now(clock));
        ensureCategoryExists(product.getCategoryId());
        if (products.existsBySku(product.getSku())) {
            throw new DuplicateSkuException(product.getSku());
        }
        if (product.getBarcode() != null && products.existsByBarcode(product.getBarcode())) {
            throw new DuplicateBarcodeException(product.getBarcode());
        }
        Product saved = products.save(product);
        events.productCreated(saved);
        log.info("Product created id={} sku={}", saved.getId(), saved.getSku());
        return saved;
    }

    @Transactional
    public Product update(UUID id, ProductCommand cmd) {
        Product product = get(id);
        boolean wasActive = product.isActive();
        product.update(cmd.sku(), cmd.barcode(), cmd.name(), cmd.description(),
                cmd.categoryId(), cmd.unit(), cmd.active(), Instant.now(clock));
        ensureCategoryExists(product.getCategoryId());
        if (products.existsBySkuAndIdNot(product.getSku(), id)) {
            throw new DuplicateSkuException(product.getSku());
        }
        if (product.getBarcode() != null && products.existsByBarcodeAndIdNot(product.getBarcode(), id)) {
            throw new DuplicateBarcodeException(product.getBarcode());
        }
        Product saved = products.save(product);
        events.productUpdated(saved);
        if (wasActive && !saved.isActive()) {
            events.productDeactivated(saved);
        }
        log.info("Product updated id={}", id);
        return saved;
    }

    /** Silme yerine pasiflestirme (idempotent). */
    @Transactional
    public void deactivate(UUID id) {
        Product product = get(id);
        if (product.deactivate(Instant.now(clock))) {
            Product saved = products.save(product);
            events.productDeactivated(saved);
            log.info("Product deactivated id={}", id);
        }
    }

    @Transactional(readOnly = true)
    public Product get(UUID id) {
        return products.findById(id).orElseThrow(() -> new ProductNotFoundException(id));
    }

    @Transactional(readOnly = true)
    public PageResult<Product> search(String query, UUID categoryId, Boolean active, PageQuery pageQuery) {
        return products.search(query, categoryId, active, pageQuery);
    }

    private void ensureCategoryExists(UUID categoryId) {
        if (categoryId != null && !categories.existsById(categoryId)) {
            throw new CategoryNotFoundException(categoryId);
        }
    }
}
