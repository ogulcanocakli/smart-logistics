package com.smartlogistics.search.application.projection;

import com.smartlogistics.search.infrastructure.elasticsearch.IndexEntity;

import java.util.Map;

/**
 * Bir olayin bir indeks dokumani uzerindeki etkisi. Uygulama SIRAYA DUYARSIZ ve TEKRARA DAYANIKLIDIR:
 * <ul>
 *   <li>{@code latestWins}: alanlar yalnizca olayin {@code at} zamani dokumandaki {@code eventAt}'ten kucuk degilse
 *       yazilir (urun: tam goruntu, en yeni olay kazanir);</li>
 *   <li>aksi halde alanlar degismez olgulardir (her zaman yazilir) ve {@code status} yalnizca {@code rank} mevcut
 *       dereceden buyukse ilerler (siparis/sevkiyat durumu geriye gitmez, gec gelen eski olay etkisizdir).</li>
 * </ul>
 */
public record ProjectionUpdate(IndexEntity entity, String id, Map<String, Object> fields, String status, int rank,
                               long at, boolean latestWins) {

    public static ProjectionUpdate latest(IndexEntity entity, String id, Map<String, Object> fields, long at) {
        return new ProjectionUpdate(entity, id, fields, null, 0, at, true);
    }

    public static ProjectionUpdate ranked(IndexEntity entity, String id, Map<String, Object> fields, String status,
                                          int rank, long at) {
        return new ProjectionUpdate(entity, id, fields, status, rank, at, false);
    }
}
