package com.smartlogistics.order.presentation.request;

import com.smartlogistics.order.application.command.CreateOrderCommand;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public record CreateOrderRequest(
        @NotNull UUID storeId,
        @NotNull UUID warehouseId,
        @NotEmpty @Size(max = 100) @Valid List<Item> items) {

    public record Item(
            @NotNull UUID productId,
            @NotNull @DecimalMin(value = "0", inclusive = false) @Digits(integer = 11, fraction = 3)
            BigDecimal quantity,
            @NotBlank @Size(max = 16) String unit) {
    }

    public CreateOrderCommand toCommand(String idempotencyKey) {
        return new CreateOrderCommand(storeId, warehouseId,
                items.stream().map(i -> new CreateOrderCommand.Line(i.productId(), i.quantity(), i.unit())).toList(),
                idempotencyKey);
    }
}
