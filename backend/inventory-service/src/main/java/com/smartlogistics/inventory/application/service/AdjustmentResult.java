package com.smartlogistics.inventory.application.service;

import com.smartlogistics.inventory.domain.model.StockItem;
import com.smartlogistics.inventory.domain.model.StockMovement;

public record AdjustmentResult(StockMovement movement, StockItem stock, boolean replayed) {
}
