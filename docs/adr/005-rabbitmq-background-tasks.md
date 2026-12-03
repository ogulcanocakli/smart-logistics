# ADR-005: RabbitMQ background task altyapısıdır

**Status:** Accepted — uygulandı (Milestone 6); ayrıntılı tasarım: [ADR-014](014-notification-delivery-pipeline.md)

## Context
Bildirim gönderimi gibi işler, "bir worker bu işi bir kez yapsın, başarısızsa yeniden denensin ve DLQ'ya düşsün"
semantiği ister; olay geçmişi veya replay gerekmez.

## Decision
Bildirim ve arka plan görevleri RabbitMQ kuyruklarıyla dağıtılır: `notifications.email` (durable, kalıcı mesaj, yayın onayı),
`notifications.dlx` → `notifications.email.dlq`; sınırlı retry sonrası reddedilen mesaj DLQ'ya düşer. (Uygulama içi bildirim kuyruğa
girmez: satır kendisi bildirimdir. Önceki taslaktaki `notification.in-app` kuyruğu bu yüzden oluşturulmadı.)
Domain event omurgası Kafka'da kalır; iki teknoloji aynı amaç için kullanılmaz.

## Alternatives considered
- **Kafka ile görev kuyruğu:** Kuyruk-başına retry/DLQ ve rekabetçi tüketim semantiği daha elverişsiz.

## Consequences
- (+) Görev dağıtımı için doğal semantik.
- (−) Bir altyapı bileşeni daha; sorumluluk ayrımı dokümante edilmelidir.
