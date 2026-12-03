package com.smartlogistics.inventory.presentation.request;

import com.smartlogistics.inventory.application.command.ReserveStockCommand;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public record ReservationRequest(
        @NotNull UUID orderId,
        @NotNull UUID warehouseId,
        @NotEmpty @Valid List<Item> items) {

    public record Item(
            @NotNull UUID productId,
            @NotNull @DecimalMin(value = "0", inclusive = false) @Digits(integer = 11, fraction = 3)
            BigDecimal quantity) {
    }

    public ReserveStockCommand toCommand() {
        return new ReserveStockCommand(orderId, warehouseId,
                items.stream().map(i -> new ReserveStockCommand.Line(i.productId(), i.quantity())).toList());
    }
}
