package com.smartlogistics.product.presentation.request;

import com.smartlogistics.product.application.command.ProductCommand;
import com.smartlogistics.product.domain.model.Unit;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record ProductRequest(
        @NotBlank @Size(max = 64) String sku,
        @Size(max = 64) String barcode,
        @NotBlank @Size(max = 200) String name,
        @Size(max = 2000) String description,
        UUID categoryId,
        @NotNull Unit unit,
        Boolean active) {

    public ProductCommand toCommand() {
        return new ProductCommand(sku, barcode, name, description, categoryId, unit,
                active == null || active);
    }
}
