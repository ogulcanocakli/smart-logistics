package com.smartlogistics.shipment.presentation.request;

import com.smartlogistics.shipment.application.command.DeliverCommand;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record DeliverRequest(
        @NotBlank @Size(max = 200) String receivedBy,
        @Size(max = 500) String notes) {

    public DeliverCommand toCommand() {
        return new DeliverCommand(receivedBy, notes);
    }
}
