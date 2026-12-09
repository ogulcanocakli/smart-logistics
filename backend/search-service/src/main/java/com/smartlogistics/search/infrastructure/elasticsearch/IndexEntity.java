package com.smartlogistics.search.infrastructure.elasticsearch;

/** Arama indeksi turleri. Okuma/yazma alias adiyla yapilir; fiziksel indeks adi surumludur: {@code products-v1-<zaman>}. */
public enum IndexEntity {
    PRODUCTS("products"),
    ORDERS("orders"),
    SHIPMENTS("shipments");

    /** Mapping surumu: mapping/analyzer degistiginde artirilir ve indeks yeniden olusturulur. */
    public static final String MAPPING_VERSION = "v1";

    private final String alias;

    IndexEntity(String alias) {
        this.alias = alias;
    }

    public String alias() {
        return alias;
    }

    /** Yeni bir fiziksel indeks adi: {@code <alias>-v1-<epoch ms>}. */
    public String newPhysicalName() {
        return alias + "-" + MAPPING_VERSION + "-" + System.currentTimeMillis();
    }
}
