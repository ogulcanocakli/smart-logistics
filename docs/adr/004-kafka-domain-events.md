# ADR-004: Kafka domain event altyapısıdır

**Status:** Accepted (uygulama Milestone 3'te)

## Context
Order → Inventory → Shipment akışı ve Search/Reporting projeksiyonları, servislerin birbirini senkron çağırmadan
haberleşmesini gerektirir. Aynı event'i birden çok tüketici okuyacaktır.

## Decision
Domain event'leri Apache Kafka üzerinden yayımlanır. Domain bazlı topic'ler kullanılır
(`product.events`, `warehouse.events`, `order.events`, `inventory.events`, `shipment.events`);
event türü envelope içindeki `eventType` alanıyla ayrılır. Partition key aggregate ID'dir.
Yerelde tek node KRaft (ZooKeeper yok); topic'ler `kafka-init` servisiyle oluşturulur, otomatik topic oluşturma kapalıdır.

## Alternatives considered
- **RabbitMQ ile domain event:** Replay ve çoklu bağımsız tüketici (consumer group) için Kafka daha uygun.
- **Servisler arası senkron REST:** Sıkı bağlılık ve zincirleme hata.

## Consequences
- (+) Replay, sıralama (aggregate bazında), bağımsız tüketiciler.
- (−) At-least-once teslimat → idempotent consumer (inbox) ve Transactional Outbox zorunlu (ADR-006).
