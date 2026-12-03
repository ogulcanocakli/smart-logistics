package com.smartlogistics.inventory.application.service;

import com.smartlogistics.inventory.domain.model.StockReservation;

import java.util.List;

public record ReservationResult(List<StockReservation> reservations, boolean replayed) {
}
