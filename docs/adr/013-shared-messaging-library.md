# ADR-013: Paylaşılan mesajlaşma kütüphanesi (`backend/shared`)

**Status:** Accepted

## Context
Outbox relay, inbox, hata politikası ve correlation altyapısı her servis için aynıdır. Her serviste kopyalamak,
düzeltmelerin 5+ yere uygulanması ve birbirinden sapan davranış demektir. Öte yandan blueprint (§19.2), paylaşılan modülün
iş kuralı taşımamasını ister.

## Decision
`backend/shared` altında üç modül, **yalnızca teknik/contract** içerir:

| Modül | İçerik | Bağımlılık |
|---|---|---|
| `event-contracts` | `EventEnvelope`, `Topics`, `EventTypes`, payload record'ları | Yok (framework'süz) |
| `observability` | `CorrelationContext` (MDC), servlet filtresi | Spring Web (provided servlet) |
| `messaging` | Outbox publisher/relay, inbox, dispatcher, Kafka retry/DLT; Spring Boot auto-configuration | Spring JDBC + Kafka, Jackson |

Kurallar:
- Paylaşılmaz: JPA entity, repository, domain servisi, iş kuralı, başka servisin DTO'su.
- Tablolar (`outbox_events`, `processed_events`) **her servisin kendi Flyway migration'ında** bulunur; kütüphane şema sahibi değildir.
- Payload'lar enum yerine `String` taşır; yeni değer eklemek tüketicileri kırmaz.
- Servisler domain'e özgü portlar (`ProductEventPublisher` vb.) tanımlar; contract sınıfları yalnızca `infrastructure` katmanında kullanılır.

## Alternatives considered
- **Her serviste kopya:** sapma ve bakım yükü.
- **Her event için ayrı contract kütüphanesi / schema registry (Avro/Protobuf):** Daha güçlü şema denetimi sağlar ama bu ölçekte aşırı yük; ileride değerlendirilebilir.

## Consequences
- (+) Tek yerde düzeltilen, tek yerde test edilen güvenilirlik mantığı.
- (−) Paylaşılan modül değişikliği tüm servisleri etkiler; `./mvnw verify` hepsini birlikte derler/test eder.
- (−) Servisler aynı Spring Boot / Jackson ana sürümünde kalmak zorundadır (zaten monorepo kuralı).
