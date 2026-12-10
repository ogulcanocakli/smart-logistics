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
cp .env.example .env            # değerleri değiştir (ilk yönetici parolası dahil)
./scripts/generate-jwt-keys.sh  # JWT anahtarları (secrets/jwt/; repoya girmez) — runbook: security-and-keys.md
docker compose up -d --build
docker compose ps               # hepsi healthy olmalı
./scripts/smoke-test.sh         # gateway üzerinden uçtan uca doğrulama
```

| Servis | Adres |
|---|---|
| Yönetim paneli (Angular) | http://localhost:4200 ([frontend.md](frontend.md)) |
| Grafana / Prometheus / Jaeger | http://localhost:3000 / :9090 / :16686 ([observability.md](observability.md)) |
| Gateway | http://localhost:8080 (`.env` → `GATEWAY_PORT` ile değişir) |
| Product Swagger UI | http://localhost:8081/swagger-ui.html |
| Warehouse Swagger UI | http://localhost:8082/swagger-ui.html |
| Inventory Swagger UI | http://localhost:8083/swagger-ui.html |
| Order Swagger UI | http://localhost:8084/swagger-ui.html |
| Shipment Swagger UI | http://localhost:8085/swagger-ui.html |
| Identity Swagger UI | http://localhost:8086/swagger-ui.html |
| Notification Swagger UI | http://localhost:8087/swagger-ui.html |
| Search Swagger UI | http://localhost:8088/swagger-ui.html |
| Reporting Swagger UI | http://localhost:8089/swagger-ui.html |
| Elasticsearch | http://localhost:9200 (kullanıcı `elastic`, parola `.env` → `ELASTIC_PASSWORD`) |
| MongoDB | localhost:27017 (yönetici: `.env` → `MONGO_ROOT_USER`) |
| RabbitMQ yönetim | http://localhost:15672 |
| PostgreSQL | localhost:5432 (yönetici: `.env` → `POSTGRES_USER`) |
| Kafka (host) | localhost:29092 |

## Yalnızca altyapı + servisleri IDE'den
```bash
docker compose up -d postgres redis kafka rabbitmq
```
Servisler varsayılan olarak `localhost:5432` ve `*_db` adlarını kullanır; şifreyi `PRODUCT_DB_PASSWORD` /
`WAREHOUSE_DB_PASSWORD` / `INVENTORY_DB_PASSWORD` / `ORDER_DB_PASSWORD` / `SHIPMENT_DB_PASSWORD` / `IDENTITY_DB_PASSWORD` / `NOTIFICATION_DB_PASSWORD` ortam değişkeniyle ver (değer `.env` ile aynı olmalı).
İş servisleri JWT'yi doğrulamak için genel anahtarı okur: `SECURITY_JWT_PUBLIC_KEY_LOCATION=file:./secrets/jwt/public.pem` (varsayılan; `generate-jwt-keys.sh` sonrası çalışır). Identity ayrıca `IDENTITY_JWT_PRIVATE_KEY_LOCATION` (varsayılan `file:./secrets/jwt/private.pem`) ve `IDENTITY_BOOTSTRAP_ADMIN_*` ister. Notification `RABBITMQ_USER/PASSWORD` ve `NOTIFICATION_DB_PASSWORD` kullanır. Search `ELASTICSEARCH_URI/USERNAME/PASSWORD` (kullanıcı `search_user`, parola `SEARCH_ES_PASSWORD`), Reporting `REPORTING_DB_PASSWORD` kullanır. Arama/rapor işletimi: [search-and-reporting.md](search-and-reporting.md).
Inventory ayrıca `REDIS_PASSWORD` kullanır (Redis `localhost:6379`); Redis kapalıysa servis cache'siz çalışır.

## Build ve test
```bash
cd backend
./mvnw verify                   # Testcontainers için Docker çalışıyor olmalı
./mvnw -pl inventory-service -am test   # eşzamanlılık + mesajlaşma testleri dahil (-am: shared modüller)
```

## MongoDB (Shipment)
```bash
docker compose exec mongodb mongosh -u "$MONGO_ROOT_USER" -p "$MONGO_ROOT_PASSWORD" --authenticationDatabase admin shipment_db \
  --eval 'db.shipment_tracking_events.find().limit(3); db.delivery_documents.find().limit(3)'
```
Servisi IDE'den çalıştırırken `SHIPMENT_MONGO_URI` (varsayılan `mongodb://localhost:27017/shipment_db`, kimlik doğrulamasız) yerine
`mongodb://shipment_user:<SHIPMENT_MONGO_PASSWORD>@localhost:27017/shipment_db?authSource=shipment_db` ver.
> `infrastructure/mongo/init` ve `infrastructure/postgres/init` yalnızca **boş volume'da** çalışır; `docker compose down -v` gerekir.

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
- **Sağlık/metrik uçları** uygulama portunda değil, **yönetim portundadır** (9090, hosta yayınlanmaz): `docker compose exec <servis> wget -qO- http://127.0.0.1:9090/actuator/health/readiness` ([observability.md](observability.md)).
- **Servis `unhealthy`:** `docker compose logs <servis>`; çoğunlukla Postgres şifresinin `.env` ile volume'daki şifreyle uyuşmaması.
- **Testcontainers bağlanamıyor:** Docker Desktop çalışıyor mu? `docker info`.
