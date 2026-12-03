package com.smartlogistics.inventory.presentation.request;

import com.smartlogistics.inventory.domain.model.MovementType;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.UUID;

/** IN/OUT: pozitif miktar. ADJUSTMENT: isaretli (0 olmayan) miktar + reason zorunlu. */
public record AdjustmentRequest(
        @NotNull UUID warehouseId,
        @NotNull UUID productId,
        @NotNull MovementType type,
        @NotNull @Digits(integer = 11, fraction = 3) BigDecimal quantity,
        @Size(max = 255) String reason,
        UUID referenceId) {
}
