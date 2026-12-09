package com.smartlogistics.security;

import java.util.List;

/**
 * Sistemdeki tum izinler (permission). Endpoint'ler {@link RequiresPermission} ile bu sabitleri kullanir; Identity
 * Service'in veritabani tohumu (rol -> izin eslemesi) ile ayni kumeyi icerdigi test edilir.
 */
public final class Permissions {

    public static final String PRODUCT_READ = "product:read";
    public static final String PRODUCT_WRITE = "product:write";
    public static final String WAREHOUSE_READ = "warehouse:read";
    public static final String WAREHOUSE_WRITE = "warehouse:write";
    public static final String INVENTORY_READ = "inventory:read";
    public static final String INVENTORY_ADJUST = "inventory:adjust";
    public static final String INVENTORY_RESERVE = "inventory:reserve";
    public static final String STORE_READ = "store:read";
    public static final String STORE_WRITE = "store:write";
    public static final String ORDER_READ = "order:read";
    public static final String ORDER_CREATE = "order:create";
    public static final String ORDER_CANCEL = "order:cancel";
    public static final String ORDER_PREPARE = "order:prepare";
    public static final String SHIPMENT_READ = "shipment:read";
    public static final String SHIPMENT_DISPATCH = "shipment:dispatch";
    public static final String SHIPMENT_DELIVER = "shipment:deliver";
    public static final String SHIPMENT_TRACK = "shipment:track";
    public static final String USER_MANAGE = "user:manage";
    public static final String NOTIFICATION_MANAGE = "notification:manage";
    public static final String NOTIFICATION_INBOX = "notification:inbox";
    public static final String REPORT_READ = "report:read";
    public static final String REPORT_ADMIN = "report:admin";
    public static final String SEARCH_READ = "search:read";
    public static final String SEARCH_ADMIN = "search:admin";

    private Permissions() {
    }

    public static List<String> all() {
        return List.of(PRODUCT_READ, PRODUCT_WRITE, WAREHOUSE_READ, WAREHOUSE_WRITE, INVENTORY_READ, INVENTORY_ADJUST,
                INVENTORY_RESERVE, STORE_READ, STORE_WRITE, ORDER_READ, ORDER_CREATE, ORDER_CANCEL, ORDER_PREPARE,
                SHIPMENT_READ, SHIPMENT_DISPATCH, SHIPMENT_DELIVER, SHIPMENT_TRACK, USER_MANAGE, NOTIFICATION_MANAGE,
                NOTIFICATION_INBOX, REPORT_READ, REPORT_ADMIN, SEARCH_READ, SEARCH_ADMIN);
    }
}
