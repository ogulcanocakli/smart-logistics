package com.smartlogistics.inventory.presentation.response;

import com.smartlogistics.inventory.application.service.AdjustmentResult;

public record AdjustmentResponse(MovementResponse movement, StockItemResponse stock, boolean replayed) {

    public static AdjustmentResponse from(AdjustmentResult r) {
        return new AdjustmentResponse(MovementResponse.from(r.movement()), StockItemResponse.from(r.stock()),
                r.replayed());
    }
}
