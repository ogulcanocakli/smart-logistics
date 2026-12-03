# ADR-002: Microservices ve database-per-service

**Status:** Accepted

## Context
Proje, stok tutarlılığı, event-driven entegrasyon ve dağıtık iş akışlarını (Saga) göstermeyi amaçlıyor.

## Decision
- İş alanı servis sınırlarına bölünür (Product, Warehouse, Inventory, Order, Shipment, …).
- Her servis kendi verisinin tek sahibidir. Başka servisin tablosuna erişim yasaktır; entegrasyon REST ve event ile yapılır.
- Yerelde tek PostgreSQL sunucusu kullanılır, ancak **servis başına ayrı database ve ayrı kullanıcı** vardır
  (`infrastructure/postgres/init/01-create-databases.sh`). Servis kullanıcısı yalnızca kendi database'inin sahibidir.
- Servisler arası referanslar UUID olarak tutulur; cross-database foreign key yoktur.

## Alternatives considered
- **Modüler monolit:** Daha basit, fakat hedeflenen dağıtık desenleri (outbox, saga, idempotent consumer) anlamlı kılmaz.
- **Paylaşılan database / ayrı schema:** İzolasyon zayıf; kullanıcı bazlı yetki ayrımı daha az net.

## Consequences
- (+) Gerçek servis bağımsızlığı ve yetki izolasyonu.
- (−) Anlık tutarlılık yoktur; eventual consistency, Saga ve compensation gerekir.
- (−) Yerelde daha fazla container ve yapılandırma.
