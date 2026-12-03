# ADR-008: Inventory concurrency kontrolü

**Status:** Accepted

## Context
Inventory, projenin tutarlılık açısından en kritik servisidir. Gereksinimler: stok negatife düşmemeli,
aynı stok iki siparişe tahsis edilmemeli, tekrarlanan istekler stoğu ikinci kez değiştirmemeli.
"Oku → kontrol et → yaz" (check-then-act) deseni, eşzamanlı isteklerde yarış koşulu üretir.

## Decision
1. **Koşullu atomik SQL UPDATE.** Bakiye değişiklikleri, koşulu `WHERE` içinde taşıyan tek bir `UPDATE ... RETURNING` ile yapılır:
   - rezervasyon: `reserved += q WHERE on_hand - reserved >= q`
   - serbest bırakma: `reserved -= q WHERE reserved >= q`
   - giriş/çıkış: `on_hand += d WHERE on_hand + d >= reserved`

   Koşul sağlanmazsa 0 satır güncellenir ve servis `InsufficientStockException` (HTTP 409) üretir. PostgreSQL satır kilidi,
   aynı satıra gelen eşzamanlı güncellemeleri sıraya koyar; koşul kilit alındıktan sonra yeniden değerlendirilir.
2. **DB kısıtları son savunma hattıdır:** `on_hand >= 0`, `reserved >= 0`, `reserved <= on_hand`, `UNIQUE(warehouse_id, product_id)`.
   Uygulama hatası olsa bile veritabanı geçersiz bakiyeyi reddeder.
3. **Idempotency:**
   - Rezervasyon: `UNIQUE(order_id, warehouse_id, product_id)`. Aynı içerikle tekrar → `200 replayed=true`; farklı içerikle → `409`.
   - Stok düzeltme: opsiyonel `Idempotency-Key` header'ı → `stock_movements.idempotency_key` UNIQUE.
   - Eşzamanlı yinelenen istek benzersizlik kısıtına takılır, transaction geri alınır, servis mevcut sonucu döndürür.
4. **Serbest bırakma idempotent ve atomiktir:** `UPDATE ... SET status='RELEASED' WHERE status='ACTIVE'` yalnızca bir çağrıya `true` döndürür;
   rezerve miktar yalnızca o çağrıda azaltılır.
5. **Deadlock önleme:** çok kalemli rezervasyonlarda kalemler her zaman `productId` sırasıyla işlenir (tutarlı kilit sırası).
6. **Ledger:** her bakiye değişikliği aynı transaction'da `stock_movements` satırı üretir. `SUM(on_hand_delta)` ve `SUM(reserved_delta)`
   bakiyeye eşit olmalıdır; testlerde her senaryo sonunda doğrulanır (reconciliation'ın temeli).
7. **Redis yalnızca okuma cache'idir** (cache-aside, TTL 30 sn, yazma sonrası commit'ten sonra evict). Karar veren hiçbir kod cache'i okumaz.
   Redis erişilemezse servis cache'siz çalışmaya devam eder, readiness etkilenmez.
8. **Persistence JPA yerine JDBC (`JdbcClient`)** ile yapılır: stok yazmaları SQL-merkezlidir ve koşullu update'in kendisi mekanizmadır.

## Alternatives considered
- **Optimistic locking (`@Version`) + retry:** Doğru ama çekişmeli stok kalemlerinde çok sayıda başarısız deneme ve retry döngüsü üretir.
  Koşullu UPDATE aynı garantiyi retry olmadan verir. (`version` kolonu yine de her güncellemede artırılır.)
- **Pessimistic lock (`SELECT ... FOR UPDATE`):** Doğru ancak okuma ile yazma arasında uygulama kodu kilit tutar; daha uzun kilit süresi.
- **Redis dağıtık lock:** Tek başına doğruluk garantisi vermez (lock kaybı, saat sapması); DB garantisinin yerine geçmez.
- **Serializable isolation:** Serileştirme hataları ve retry gerektirir; gereksiz maliyet.

## Consequences
- (+) Aşırı satış mümkün değildir; bu, 25 eşzamanlı sipariş / 10 birim stok gibi testlerle ve mutation check ile doğrulanmıştır.
- (+) Retry mantığı gerektirmez; hot-row çekişmesinde yalnızca satır kilidi sırası vardır.
- (−) Tek bir stok satırı için yazmalar serileşir (kabul edilebilir; doğruluk önceliklidir).
- (−) Cache TTL süresince eski değer gösterebilir (yalnızca görüntüleme).
- (−) JDBC kullanımı nedeniyle entity mapping kolaylığı yok; SQL elle yazılır.
