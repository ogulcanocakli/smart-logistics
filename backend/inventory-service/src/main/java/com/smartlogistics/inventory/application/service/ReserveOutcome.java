package com.smartlogistics.inventory.application.service;

import com.smartlogistics.inventory.domain.exception.InsufficientStockException;
import com.smartlogistics.inventory.domain.model.StockReservation;

import java.util.List;

/** Saga rezervasyon denemesinin sonucu (is kurali sonuclari istisna degil, deger olarak doner). */
public record ReserveOutcome(Type type, List<StockReservation> reservations, InsufficientStockException shortage,
                             String detail) {

    public enum Type {
        /** Yeni rezervasyon olustu (InventoryReserved event'i ayni transaction'da yazildi). */
        RESERVED,
        /** Ayni siparis icin rezervasyon zaten vardi (idempotent tekrar). */
        ALREADY_RESERVED,
        INSUFFICIENT_STOCK,
        /** Istek gecersiz (ornegin tekrarlanan urun, farkli icerikle cakisan onceki rezervasyon). */
        INVALID
    }

    static ReserveOutcome reserved(List<StockReservation> reservations) {
        return new ReserveOutcome(Type.RESERVED, reservations, null, null);
    }

    static ReserveOutcome alreadyReserved(List<StockReservation> reservations) {
        return new ReserveOutcome(Type.ALREADY_RESERVED, reservations, null, null);
    }

    static ReserveOutcome shortage(InsufficientStockException e) {
        return new ReserveOutcome(Type.INSUFFICIENT_STOCK, List.of(), e, e.getMessage());
    }

    static ReserveOutcome invalid(String detail) {
        return new ReserveOutcome(Type.INVALID, List.of(), null, detail);
    }
}
