package com.smartlogistics.search.presentation.response;

public record ProductHit(String productId, String sku, String barcode, String name, String categoryId, String unit,
                         Boolean active) {
}
