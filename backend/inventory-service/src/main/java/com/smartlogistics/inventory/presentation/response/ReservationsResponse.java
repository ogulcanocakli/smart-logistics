package com.smartlogistics.inventory.presentation.response;

import com.smartlogistics.inventory.application.service.ReservationResult;

import java.util.List;

/** replayed=true: ayni siparis icin onceden olusmus rezervasyonlar donuldu, yeni stok ayrilmadi. */
public record ReservationsResponse(List<ReservationResponse> reservations, boolean replayed) {

    public static ReservationsResponse from(ReservationResult r) {
        return new ReservationsResponse(r.reservations().stream().map(ReservationResponse::from).toList(),
                r.replayed());
    }
}
