package com.smartlogistics.product.application.command;

import com.smartlogistics.product.domain.model.Unit;

import java.util.UUID;

/** Urun olusturma ve guncelleme icin ortak komut. */
public record ProductCommand(String sku, String barcode, String name, String description,
                             UUID categoryId, Unit unit, boolean active) {
}
