package com.smartlogistics.inventory.domain.model;

/** Stok defteri hareket turleri. IN/OUT/ADJUSTMENT fiziksel stogu, RESERVATION/RELEASE rezerve miktari etkiler. */
public enum MovementType {
    IN, OUT, ADJUSTMENT, RESERVATION, RELEASE
}
