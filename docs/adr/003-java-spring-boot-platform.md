# ADR-003: Java / Spring Boot platformu ve sürümler

**Status:** Accepted

## Context
Hedef rol Associate Backend Developer; Java ekosistemi ve Spring odaklı üretim pratiklerini göstermek isteniyor.
Blueprint, Spring Boot ve Spring Cloud sürümlerinin resmi uyumluluk matrisine göre sabitlenmesini şart koşuyor.

## Decision
| Bileşen | Sürüm |
|---|---|
| Java | 21 (LTS) — Temurin/OpenJDK |
| Spring Boot | 4.2.0 |
| Spring Cloud | 2026.0.0 (BOM'u Spring Boot 4.2.0'a göre yayımlanmıştır) |
| Maven | 3.9.11 (Maven Wrapper ile sabit) |
| PostgreSQL | 17 |
| springdoc-openapi | 3.2.1 |

- Sürümler `backend/pom.xml` içinde tek yerde tanımlıdır; modüller sürüm belirtmez.
- Katmanlar: `domain / application / infrastructure / presentation`. JPA entity'leri `infrastructure/persistence`
  altında paket-özel tutulur; domain modeli framework'ten bağımsızdır.
- Hata formatı: RFC 9457 Problem Details.

## Alternatives considered
- **Spring Boot 3.5.x:** Daha olgun ekosistem, ancak uzun vadede desteği daha kısa; yeni projede 4.x tercih edildi.
- **Kotlin / Quarkus:** Hedef rol ve Spring odağıyla uyumsuz.

## Consequences
- (+) Güncel, uzun süre desteklenen bir temel.
- (−) Spring Boot 4 ile starter'lar modülerleşti (`spring-boot-starter-webmvc`, `-flyway` vb.) ve test paketleri taşındı
  (`org.springframework.boot.webmvc.test.autoconfigure`); eski blog/Stack Overflow örnekleri doğrudan çalışmayabilir.
- Sürüm yükseltmeleri BOM üzerinden, uyumluluk matrisi kontrol edilerek yapılır.
