package com.smartlogistics.inventory.domain.model;

import java.math.BigDecimal;

/**
 * Stok giris/cikis/duzeltme kurali.
 * IN ve OUT pozitif miktar ister; ADJUSTMENT isaretli (0 olmayan) miktar ve gerekce ister.
 */
public record StockAdjustment(MovementType type, BigDecimal quantity, BigDecimal onHandDelta) {

    public static final int SCALE = 3;

    public static StockAdjustment of(MovementType type, BigDecimal rawQuantity, String reason) {
        if (type == null) {
            throw new IllegalArgumentException("Movement type is required");
        }
        if (rawQuantity == null) {
            throw new IllegalArgumentException("Quantity is required");
        }
        if (rawQuantity.stripTrailingZeros().scale() > SCALE) {
            throw new IllegalArgumentException("Quantity supports at most " + SCALE + " decimal places");
        }
        BigDecimal quantity = rawQuantity.setScale(SCALE);
        return switch (type) {
            case IN -> {
                requirePositive(quantity);
                yield new StockAdjustment(type, quantity, quantity);
            }
            case OUT -> {
                requirePositive(quantity);
                yield new StockAdjustment(type, quantity, quantity.negate());
            }
            case ADJUSTMENT -> {
                if (quantity.signum() == 0) {
                    throw new IllegalArgumentException("Adjustment quantity must not be zero");
                }
                if (reason == null || reason.isBlank()) {
                    throw new IllegalArgumentException("Adjustment requires a reason");
                }
                yield new StockAdjustment(type, quantity.abs(), quantity);
            }
            default -> throw new IllegalArgumentException(
                    "Type " + type + " cannot be used for stock adjustments; allowed: IN, OUT, ADJUSTMENT");
        };
    }

    private static void requirePositive(BigDecimal quantity) {
        if (quantity.signum() <= 0) {
            throw new IllegalArgumentException("Quantity must be positive");
        }
    }
}
