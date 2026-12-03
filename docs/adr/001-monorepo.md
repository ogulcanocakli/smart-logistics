# ADR-001: Monorepo

**Status:** Accepted

## Context
Tek geliştiricili bir portföy projesi; 10'a yakın servis, ortak event contract'ları, tek docker-compose ve
tek CI hattı var. Servisler bağımsız deploy edilebilir olmalı ama geliştirme deneyimi sürtünmesiz olmalı.

## Decision
Tüm backend, frontend, altyapı ve dokümantasyon tek repository'de (`smart-logistics`) tutulur.
Her servis ayrı Maven modülü, ayrı Docker image ve ayrı deployment birimidir.

## Alternatives considered
- **Polyrepo (servis başına repo):** Sürüm/PR koordinasyonu ve tek komutla ayağa kaldırma zorlaşır; tek kişilik proje için aşırı yük.

## Consequences
- (+) Atomik değişiklikler, tek `docker compose up`, tek CI.
- (+) Event contract değişiklikleri tüketicilerle aynı PR'da görülür.
- (−) Servisler arası kod bağımlılığı sızabilir; bunu `shared` modül kuralları (yalnızca contract ve teknik yardımcılar) ile sınırlıyoruz.
