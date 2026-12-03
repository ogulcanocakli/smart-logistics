# ADR-005: RabbitMQ background task altyapısıdır

**Status:** Accepted (uygulama Milestone 6'da)

## Context
Bildirim gönderimi gibi işler, "bir worker bu işi bir kez yapsın, başarısızsa yeniden denensin ve DLQ'ya düşsün"
semantiği ister; olay geçmişi veya replay gerekmez.

## Decision
Bildirim ve arka plan görevleri RabbitMQ kuyruklarıyla dağıtılır (`notification.email`, `notification.in-app`,
`notification.dead-letter`): durable queue, persistent message, manual ack, sınırlı retry, DLX/DLQ.
Domain event omurgası Kafka'da kalır; iki teknoloji aynı amaç için kullanılmaz.

## Alternatives considered
- **Kafka ile görev kuyruğu:** Kuyruk-başına retry/DLQ ve rekabetçi tüketim semantiği daha elverişsiz.

## Consequences
- (+) Görev dağıtımı için doğal semantik.
- (−) Bir altyapı bileşeni daha; sorumluluk ayrımı dokümante edilmelidir.
