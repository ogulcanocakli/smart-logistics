package com.smartlogistics.inventory.domain;

import com.smartlogistics.inventory.domain.model.MovementType;
import com.smartlogistics.inventory.domain.model.StockAdjustment;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StockAdjustmentTest {

    @Test
    void inIncreasesOnHand() {
        StockAdjustment a = StockAdjustment.of(MovementType.IN, new BigDecimal("5"), null);

        assertThat(a.onHandDelta()).isEqualByComparingTo("5");
        assertThat(a.quantity()).isEqualByComparingTo("5");
    }

    @Test
    void outDecreasesOnHand() {
        StockAdjustment a = StockAdjustment.of(MovementType.OUT, new BigDecimal("2.5"), null);

        assertThat(a.onHandDelta()).isEqualByComparingTo("-2.5");
        assertThat(a.quantity()).isEqualByComparingTo("2.5");
    }

    @Test
    void adjustmentIsSignedAndStoresMagnitude() {
        StockAdjustment a = StockAdjustment.of(MovementType.ADJUSTMENT, new BigDecimal("-3"), "cycle count");

        assertThat(a.onHandDelta()).isEqualByComparingTo("-3");
        assertThat(a.quantity()).isEqualByComparingTo("3");
    }

    @Test
    void inAndOutRejectNonPositiveQuantity() {
        assertThatThrownBy(() -> StockAdjustment.of(MovementType.IN, BigDecimal.ZERO, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> StockAdjustment.of(MovementType.OUT, new BigDecimal("-1"), null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void adjustmentRequiresReasonAndNonZeroQuantity() {
        assertThatThrownBy(() -> StockAdjustment.of(MovementType.ADJUSTMENT, BigDecimal.ONE, " "))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("reason");
        assertThatThrownBy(() -> StockAdjustment.of(MovementType.ADJUSTMENT, BigDecimal.ZERO, "why"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void reservationTypesAreNotAdjustments() {
        assertThatThrownBy(() -> StockAdjustment.of(MovementType.RESERVATION, BigDecimal.ONE, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> StockAdjustment.of(MovementType.RELEASE, BigDecimal.ONE, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsMoreThanThreeDecimals() {
        assertThatThrownBy(() -> StockAdjustment.of(MovementType.IN, new BigDecimal("1.2345"), null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
