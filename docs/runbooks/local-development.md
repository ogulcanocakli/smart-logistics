# Yerel geliştirme runbook'u

## Gereksinimler
Java 21, Docker Desktop (Compose v2). Maven kurmaya gerek yok (`./mvnw`).

macOS'ta Java 21 (sudo gerektirmez):
```bash
brew install openjdk@21
export JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home
```

## Tüm sistemi çalıştırma
```bash
cp .env.example .env            # değerleri değiştir
docker compose up -d --build
docker compose ps               # hepsi healthy olmalı
./scripts/smoke-test.sh         # gateway üzerinden uçtan uca doğrulama
```

| Servis | Adres |
|---|---|
| Gateway | http://localhost:8080 |
| Product Swagger UI | http://localhost:8081/swagger-ui.html |
| Warehouse Swagger UI | http://localhost:8082/swagger-ui.html |
| Inventory Swagger UI | http://localhost:8083/swagger-ui.html |
| Order Swagger UI | http://localhost:8084/swagger-ui.html |
| RabbitMQ yönetim | http://localhost:15672 |
| PostgreSQL | localhost:5432 (yönetici: `.env` → `POSTGRES_USER`) |
| Kafka (host) | localhost:29092 |

## Yalnızca altyapı + servisleri IDE'den
```bash
docker compose up -d postgres redis kafka rabbitmq
```
Servisler varsayılan olarak `localhost:5432` ve `*_db` adlarını kullanır; şifreyi `PRODUCT_DB_PASSWORD` /
`WAREHOUSE_DB_PASSWORD` / `INVENTORY_DB_PASSWORD` / `ORDER_DB_PASSWORD` ortam değişkeniyle ver (değer `.env` ile aynı olmalı).
Inventory ayrıca `REDIS_PASSWORD` kullanır (Redis `localhost:6379`); Redis kapalıysa servis cache'siz çalışır.

## Build ve test
```bash
cd backend
./mvnw verify                   # Testcontainers için Docker çalışıyor olmalı
./mvnw -pl inventory-service -am test   # eşzamanlılık + mesajlaşma testleri dahil (-am: shared modüller)
```

## Mesajlaşma
```bash
scripts/dlt.sh list                                       # DLT'lerdeki mesajlar
docker compose exec kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server kafka:9092 \
  --topic product.events --from-beginning --timeout-ms 4000     # topic'i izle
```
Ayrıntı: [`dead-letter-queue.md`](dead-letter-queue.md), event kataloğu: [`../events`](../events/README.md).
Servisleri IDE'den çalıştırırken Kafka `localhost:29092`'dir (varsayılan); correlation id log desenindedir: `[servis,correlationId]`.

## Sıfırlama
```bash
docker compose down -v          # TÜM verileri (volume) siler
```
> `infrastructure/postgres/init` yalnızca **boş volume'da** çalışır. Şifre veya yeni database eklediysen `down -v` gerekir.

## Sorun giderme
- **`variable is not set`:** `.env` eksik → `cp .env.example .env`.
- **Servis `unhealthy`:** `docker compose logs <servis>`; çoğunlukla Postgres şifresinin `.env` ile volume'daki şifreyle uyuşmaması.
- **Testcontainers bağlanamıyor:** Docker Desktop çalışıyor mu? `docker info`.
