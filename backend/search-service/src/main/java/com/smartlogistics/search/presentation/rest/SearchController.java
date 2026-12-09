package com.smartlogistics.search.presentation.rest;

import com.smartlogistics.search.application.query.SearchPage;
import com.smartlogistics.search.application.query.SearchService;
import com.smartlogistics.search.presentation.response.OrderHit;
import com.smartlogistics.search.presentation.response.ProductHit;
import com.smartlogistics.search.presentation.response.ShipmentHit;
import com.smartlogistics.security.CurrentUser;
import com.smartlogistics.security.Permissions;
import com.smartlogistics.security.RequiresPermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/**
 * Arama uclari. Sonuclar nihayetinde tutarlidir (olay -> indeks gecikmesi saniyeler); kritik kararlar (stok rezervasyonu
 * gibi) icin kullanilmaz. Magazaya bagli kullanicilarin siparis/sevkiyat sonuclari kendi magazasina daraltilir.
 */
@RestController
@RequestMapping("/api/v1/search")
@Tag(name = "Search")
public class SearchController {

    private final SearchService service;

    public SearchController(SearchService service) {
        this.service = service;
    }

    @GetMapping("/products")
    @RequiresPermission(Permissions.SEARCH_READ)
    @Operation(summary = "Urun ara (ad, SKU, barkod)",
            description = "q: ad (tam/oneki/kucuk yazim hatasi toleransli), SKU (tam/oneki) veya barkod (tam). Bos q: filtrelenmis liste.")
    public SearchPage<ProductHit> products(@RequestParam(required = false) String q,
                                           @RequestParam(required = false) UUID categoryId,
                                           @RequestParam(required = false) Boolean active,
                                           @RequestParam(required = false) String unit,
                                           @RequestParam(defaultValue = "0") int page,
                                           @RequestParam(defaultValue = "20") int size) {
        return service.products(new SearchService.ProductQuery(q, categoryId, active, unit, page, size));
    }

    @GetMapping("/orders")
    @RequiresPermission(Permissions.SEARCH_READ)
    @Operation(summary = "Siparis ara (numara, durum, magaza, depo, urun, tarih)",
            description = "status birden cok kez verilebilir. Magazaya bagli kullanici yalnizca kendi magazasinin siparislerini gorur.")
    public SearchPage<OrderHit> orders(@RequestParam(required = false) String q,
                                       @RequestParam(required = false) Set<String> status,
                                       @RequestParam(required = false) UUID storeId,
                                       @RequestParam(required = false) UUID warehouseId,
                                       @RequestParam(required = false) UUID productId,
                                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
                                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
                                       @RequestParam(defaultValue = "0") int page,
                                       @RequestParam(defaultValue = "20") int size) {
        return service.orders(new SearchService.OrderQuery(q, status, scopedStore(storeId), warehouseId, productId, from,
                to, page, size));
    }

    @GetMapping("/shipments")
    @RequiresPermission(Permissions.SEARCH_READ)
    @Operation(summary = "Sevkiyat ara (numara, siparis, plaka, tasiyici, durum, depo, tarih)",
            description = "Magazaya bagli kullanici yalnizca kendi magazasinin sevkiyatlarini gorur.")
    public SearchPage<ShipmentHit> shipments(@RequestParam(required = false) String q,
                                             @RequestParam(required = false) Set<String> status,
                                             @RequestParam(required = false) UUID storeId,
                                             @RequestParam(required = false) UUID warehouseId,
                                             @RequestParam(required = false) UUID orderId,
                                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
                                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
                                             @RequestParam(defaultValue = "0") int page,
                                             @RequestParam(defaultValue = "20") int size) {
        return service.shipments(new SearchService.ShipmentQuery(q, status, scopedStore(storeId), warehouseId, orderId,
                from, to, page, size));
    }

    /**
     * Magazaya bagli kullanici baska magazayi sorgulayamaz (403) ve sonuclar HER ZAMAN kendi magazasina daralir.
     * Magazasiz (ornegin yonetici) kullanicida istenen filtre aynen kullanilir.
     */
    private static UUID scopedStore(UUID requested) {
        UUID scope = CurrentUser.storeScope().orElse(null);
        if (scope == null) {
            return requested;
        }
        if (requested != null && !scope.equals(requested)) {
            throw new AccessDeniedException("User is not allowed to search another store's data");
        }
        return scope;
    }
}
