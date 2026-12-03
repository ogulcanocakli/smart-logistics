package com.smartlogistics.security;

import java.util.List;

/** Sistem rolleri (blueprint 2.1). Rol -> izin eslemesi Identity Service'te (veritabani tohumu) tutulur. */
public final class Roles {

    public static final String ADMIN = "ADMIN";
    public static final String LOGISTICS_MANAGER = "LOGISTICS_MANAGER";
    public static final String WAREHOUSE_OPERATOR = "WAREHOUSE_OPERATOR";
    public static final String STORE_OPERATOR = "STORE_OPERATOR";
    public static final String REPORT_VIEWER = "REPORT_VIEWER";

    private Roles() {
    }

    public static List<String> all() {
        return List.of(ADMIN, LOGISTICS_MANAGER, WAREHOUSE_OPERATOR, STORE_OPERATOR, REPORT_VIEWER);
    }
}
