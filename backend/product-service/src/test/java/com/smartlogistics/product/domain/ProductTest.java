package com.smartlogistics.product.domain;

import com.smartlogistics.product.domain.model.Product;
import com.smartlogistics.product.domain.model.Unit;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProductTest {

    private static final Instant NOW = Instant.parse("2026-12-03T12:00:00Z");

    @Test
    void createNormalizesSkuAndBlankBarcode() {
        Product p = Product.create(" mig-10001 ", "  ", "Sut 1L", null, null, Unit.PIECE, true, NOW);

        assertThat(p.getSku()).isEqualTo("MIG-10001");
        assertThat(p.getBarcode()).isNull();
        assertThat(p.getId()).isNotNull();
        assertThat(p.getVersion()).isNull();
        assertThat(p.getCreatedAt()).isEqualTo(NOW);
    }

    @Test
    void createRejectsBlankName() {
        assertThatThrownBy(() -> Product.create("SKU-1", null, " ", null, null, Unit.PIECE, true, NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void createRejectsNullUnit() {
        assertThatThrownBy(() -> Product.create("SKU-1", null, "Name", null, null, null, true, NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void deactivateIsIdempotent() {
        Product p = Product.create("SKU-1", null, "Name", null, null, Unit.KG, true, NOW);
        Instant later = NOW.plusSeconds(60);

        assertThat(p.deactivate(later)).isTrue();
        assertThat(p.isActive()).isFalse();
        assertThat(p.getUpdatedAt()).isEqualTo(later);

        assertThat(p.deactivate(later.plusSeconds(60))).isFalse();
        assertThat(p.getUpdatedAt()).isEqualTo(later);
    }
}
