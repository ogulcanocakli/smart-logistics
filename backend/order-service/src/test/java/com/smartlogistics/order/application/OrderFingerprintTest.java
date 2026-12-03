package com.smartlogistics.order.application;

import com.smartlogistics.order.application.service.OrderServiceTestAccess;
import com.smartlogistics.order.domain.model.OrderItem;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class OrderFingerprintTest {

    private final UUID store = UUID.randomUUID();
    private final UUID warehouse = UUID.randomUUID();
    private final UUID a = UUID.randomUUID();
    private final UUID b = UUID.randomUUID();

    @Test
    void independentOfItemOrderAndTrailingZeros() {
        String first = OrderServiceTestAccess.fingerprint(store, warehouse, List.of(
                new OrderItem(a, new BigDecimal("2"), "PIECE"), new OrderItem(b, new BigDecimal("1.5"), "KG")));
        String second = OrderServiceTestAccess.fingerprint(store, warehouse, List.of(
                new OrderItem(b, new BigDecimal("1.500"), "KG"), new OrderItem(a, new BigDecimal("2.000"), "PIECE")));

        assertThat(first).isEqualTo(second).hasSize(64);
    }

    @Test
    void changesWhenAnyPartOfTheRequestChanges() {
        List<OrderItem> items = List.of(new OrderItem(a, new BigDecimal("2"), "PIECE"));
        String base = OrderServiceTestAccess.fingerprint(store, warehouse, items);

        assertThat(OrderServiceTestAccess.fingerprint(UUID.randomUUID(), warehouse, items)).isNotEqualTo(base);
        assertThat(OrderServiceTestAccess.fingerprint(store, UUID.randomUUID(), items)).isNotEqualTo(base);
        assertThat(OrderServiceTestAccess.fingerprint(store, warehouse,
                List.of(new OrderItem(a, new BigDecimal("3"), "PIECE")))).isNotEqualTo(base);
        assertThat(OrderServiceTestAccess.fingerprint(store, warehouse,
                List.of(new OrderItem(a, new BigDecimal("2"), "KG")))).isNotEqualTo(base);
    }
}
