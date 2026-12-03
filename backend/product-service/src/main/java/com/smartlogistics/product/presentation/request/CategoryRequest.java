package com.smartlogistics.product.presentation.request;

import com.smartlogistics.product.application.command.CategoryCommand;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CategoryRequest(
        @NotBlank @Size(max = 120) String name,
        @Size(max = 500) String description) {

    public CategoryCommand toCommand() {
        return new CategoryCommand(name, description);
    }
}
