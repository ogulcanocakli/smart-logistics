package com.smartlogistics.product.application;

import com.smartlogistics.product.application.command.ProductCommand;
import com.smartlogistics.product.application.port.ProductEventPublisher;
import com.smartlogistics.product.application.service.ProductService;
import com.smartlogistics.product.domain.exception.CategoryNotFoundException;
import com.smartlogistics.product.domain.exception.DuplicateBarcodeException;
import com.smartlogistics.product.domain.exception.DuplicateSkuException;
import com.smartlogistics.product.domain.exception.ProductNotFoundException;
import com.smartlogistics.product.domain.model.Unit;
import com.smartlogistics.product.domain.repository.CategoryRepository;
import com.smartlogistics.product.domain.repository.ProductRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProductServiceTest {

    @Mock ProductRepository products;
    @Mock CategoryRepository categories;
    @Mock ProductEventPublisher events;

    ProductService service;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-03T12:00:00Z"), ZoneOffset.UTC);
        service = new ProductService(products, categories, events, clock);
    }

    private static ProductCommand command(UUID categoryId) {
        return new ProductCommand("sku-1", "8690000000001", "Sut", null, categoryId, Unit.PIECE, true);
    }

    @Test
    void createSavesProduct() {
        when(products.existsBySku("SKU-1")).thenReturn(false);
        when(products.existsByBarcode("8690000000001")).thenReturn(false);
        when(products.save(any())).thenAnswer(inv -> inv.getArgument(0));

        var created = service.create(command(null));

        assertThat(created.getSku()).isEqualTo("SKU-1");
        verify(products).save(any());
        verify(events).productCreated(created);
    }

    @Test
    void createRejectsDuplicateSku() {
        when(products.existsBySku("SKU-1")).thenReturn(true);

        assertThatThrownBy(() -> service.create(command(null))).isInstanceOf(DuplicateSkuException.class);
        verify(products, never()).save(any());
        verifyNoInteractions(events);
    }

    @Test
    void createRejectsDuplicateBarcode() {
        when(products.existsBySku("SKU-1")).thenReturn(false);
        when(products.existsByBarcode("8690000000001")).thenReturn(true);

        assertThatThrownBy(() -> service.create(command(null))).isInstanceOf(DuplicateBarcodeException.class);
    }

    @Test
    void createRejectsUnknownCategory() {
        UUID categoryId = UUID.randomUUID();
        when(categories.existsById(categoryId)).thenReturn(false);

        assertThatThrownBy(() -> service.create(command(categoryId))).isInstanceOf(CategoryNotFoundException.class);
        verify(products, never()).save(any());
    }

    @Test
    void getThrowsWhenMissing() {
        UUID id = UUID.randomUUID();
        when(products.findById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.get(id)).isInstanceOf(ProductNotFoundException.class);
    }
}
