# SmartLogistics — Project Blueprint

> **Amaç:** Perakende lojistiği için depo, stok, sipariş ve sevkiyat süreçlerini yöneten, event-driven mikroservis mimarisine sahip portföy projesi.
>
> **Hedef rol:** Associate Backend Developer  
> **Repository:** `smart-logistics`  
> **Backend:** Java 21, Spring Boot, Spring Cloud  
> **Frontend:** Minimal Angular yönetim paneli  
> **Mimari:** Microservices, Database per Service, Event-Driven Architecture, Saga  
> **Durum:** Tasarım ve uygulama yol haritası. Tamamlanmamış özellikler tamamlanmış gibi sunulmamalıdır.

---

## İçindekiler

1. [Proje özeti ve hedefler](#1-proje-özeti-ve-hedefler)
2. [İş alanı ve kapsam](#2-iş-alanı-ve-kapsam)
3. [Teknoloji yığını](#3-teknoloji-yığını)
4. [Sistem mimarisi](#4-sistem-mimarisi)
5. [Mikroservis kataloğu](#5-mikroservis-kataloğu)
6. [Servisler arası iletişim](#6-servisler-arası-iletişim)
7. [Veri sahipliği ve veritabanları](#7-veri-sahipliği-ve-veritabanları)
8. [Domain ve veri modeli](#8-domain-ve-veri-modeli)
9. [Sipariş iş akışı ve Saga](#9-sipariş-iş-akışı-ve-saga)
10. [Kafka event tasarımı](#10-kafka-event-tasarımı)
11. [Transactional Outbox ve Inbox](#11-transactional-outbox-ve-inbox)
12. [RabbitMQ ve arka plan işleri](#12-rabbitmq-ve-arka-plan-işleri)
13. [Redis stratejisi](#13-redis-stratejisi)
14. [MongoDB ve Elasticsearch](#14-mongodb-ve-elasticsearch)
15. [REST API tasarımı](#15-rest-api-tasarımı)
16. [Güvenlik](#16-güvenlik)
17. [Hata yönetimi ve dayanıklılık](#17-hata-yönetimi-ve-dayanıklılık)
18. [Frontend tasarımı](#18-frontend-tasarımı)
19. [Repository ve klasör yapısı](#19-repository-ve-klasör-yapısı)
20. [Logging ve gözlemlenebilirlik](#20-logging-ve-gözlemlenebilirlik)
21. [Test stratejisi](#21-test-stratejisi)
22. [Docker ve yerel geliştirme](#22-docker-ve-yerel-geliştirme)
23. [Kubernetes ve deployment](#23-kubernetes-ve-deployment)
24. [CI/CD ve Git akışı](#24-cicd-ve-git-akışı)
25. [Dokümantasyon ve ADR](#25-dokümantasyon-ve-adr)
26. [Geliştirme milestone'ları](#26-geliştirme-milestoneları)
27. [İlk sprint: adım adım başlangıç](#27-ilk-sprint-adım-adım-başlangıç)
28. [Definition of Done](#28-definition-of-done)
29. [Riskler ve teknik kararlar](#29-riskler-ve-teknik-kararlar)
30. [CV ve GitHub sunumu](#30-cv-ve-github-sunumu)
31. [Proje takip listesi](#31-proje-takip-listesi)
32. [Resmi kaynaklar](#32-resmi-kaynaklar)

---

# 1. Proje özeti ve hedefler

SmartLogistics, birden fazla depo ve mağazası bulunan kurgusal bir perakende şirketinin lojistik operasyonlarını yönetir.

Sistem şu ana süreci kapsar:

1. Ürünler ve depolar tanımlanır.
2. Depolara stok girişi yapılır.
3. Mağaza ürün talebiyle sipariş oluşturur.
4. Sistem uygun stokları kontrol eder ve rezerve eder.
5. Sipariş onaylanır ve hazırlık sürecine geçer.
6. Sevkiyat kaydı oluşturulur.
7. Sevkiyat depodan çıkar ve mağazaya teslim edilir.
8. Operasyonel veriler raporlama ekranlarına yansır.

## 1.1 Teknik hedefler

- Java ve Spring Boot ile üretim yaklaşımına yakın backend servisleri geliştirmek.
- Mikroservis sınırlarını ve servis veri sahipliğini doğru uygulamak.
- Kafka ile event-driven iletişim kurmak.
- RabbitMQ ile arka plan görevlerini yönetmek.
- Transactional Outbox ve idempotent consumer desenlerini uygulamak.
- Saga ile dağıtık iş akışlarını ve compensation adımlarını yönetmek.
- PostgreSQL, Redis, MongoDB ve Elasticsearch kullanım alanlarını göstermek.
- Docker ile yerel geliştirme ortamını tekrarlanabilir kılmak.
- Otomatik test, CI/CD ve gözlemlenebilirlik altyapısı kurmak.
- Operasyonları basit bir Angular panelinden yönetmek.

## 1.2 Projenin başarı ölçütleri

- Aynı stok iki siparişe tahsis edilerek stok miktarı negatife düşmemeli.
- Tekrarlanan event iş etkisini ikinci kez oluşturmamalı.
- DB transaction başarılı olup event kaybolmamalı.
- Siparişin hangi aşamada olduğu takip edilebilmeli.
- Başarısız iş akışları telafi edilebilmeli.
- Servisler kendi verilerinin sahibi olmalı.
- Kritik akışlar otomatik testlerle doğrulanmalı.
- Proje yeni bir ortamda dokümante edilmiş adımlarla çalıştırılabilmeli.

---

# 2. İş alanı ve kapsam

## 2.1 Kullanıcı rolleri

| Rol | Yetkiler |
|---|---|
| `ADMIN` | Kullanıcı, rol ve sistem yönetimi |
| `LOGISTICS_MANAGER` | Depo, sipariş, stok ve sevkiyat takibi |
| `WAREHOUSE_OPERATOR` | Stok girişi, toplama ve sevkiyat hazırlığı |
| `STORE_OPERATOR` | Mağaza siparişi oluşturma ve takip |
| `REPORT_VIEWER` | Raporları görüntüleme |

Yetkilendirme backend'de uygulanır. Angular route guard yalnızca arayüz davranışını düzenler; güvenlik kontrolü yerine geçmez.

## 2.2 Temel domain kavramları

- **Product:** Taşınan veya satılan ürün.
- **SKU:** Şirket içi ürün kodu.
- **Warehouse:** Dağıtım merkezi veya depo.
- **Warehouse Location:** Depo içindeki raf, bölge veya lokasyon.
- **Store:** Sipariş veren mağaza.
- **Stock Item:** Depo ve ürün bazındaki stok bakiyesi.
- **Stock Movement:** Stok giriş, çıkış, düzeltme ve transfer hareketi.
- **Reservation:** Bir sipariş için ayrılmış stok.
- **Order:** Mağazanın ürün talebi.
- **Shipment:** Sipariş ürünlerinin depodan mağazaya taşınma süreci.

## 2.3 İlk sürüm kapsamı

- Ürün ve kategori yönetimi.
- Depo ve depo lokasyonu yönetimi.
- Stok girişi, düzeltme ve hareket geçmişi.
- Stok rezervasyonu ve serbest bırakılması.
- Mağaza siparişi oluşturma ve iptal.
- Sipariş durum makinesi.
- Saga tabanlı sipariş-sevkiyat süreci.
- Sevkiyat oluşturma, dispatch ve teslimat.
- Kullanıcı, rol ve permission yönetimi.
- Bildirim kuyruğu.
- Ürün, sipariş ve sevkiyat araması.
- Operasyon dashboard'u.

## 2.4 İlk sürüm dışında

- Gerçek Migros sistemleri veya ERP/WMS entegrasyonu.
- Gerçek ödeme sistemi.
- Canlı araç GPS sağlayıcısı.
- Gerçek SMS/e-posta sağlayıcısına zorunlu bağımlılık.
- Çok bölgeli production Kubernetes cluster.
- Her serviste Event Sourcing.
- Gerçek müşteri veya ticari veri.

Tüm örnek şirket, mağaza, depo, kullanıcı ve ürün verileri kurgusal olacaktır.

---

# 3. Teknoloji yığını

Sürüm numaraları proje başlangıcında resmi uyumluluk matrislerine göre sabitlenmelidir. Spring Boot ve Spring Cloud sürümleri rastgele birleştirilmemelidir.

## 3.1 Backend

| Teknoloji | Kullanım |
|---|---|
| Java 21 LTS | Programlama dili |
| Spring Boot | Mikroservis uygulamaları |
| Spring Cloud Gateway | API Gateway |
| Spring Security | Authentication / Authorization |
| Spring Data JPA | PostgreSQL veri erişimi |
| Hibernate | ORM |
| Spring Kafka | Kafka producer / consumer |
| Spring AMQP | RabbitMQ entegrasyonu |
| Spring Data Redis | Cache ve Redis işlemleri |
| Spring Data MongoDB | MongoDB erişimi |
| Spring Boot Actuator | Health ve metrics |
| Maven Wrapper | Tekrarlanabilir build |
| Flyway | Veritabanı migration |

## 3.2 Veri ve mesajlaşma

| Teknoloji | Kullanım |
|---|---|
| PostgreSQL | Transactional ilişkisel veri |
| Redis | Cache, rate limit ve kısa ömürlü veriler |
| MongoDB | Esnek operasyon / takip dokümanları |
| Elasticsearch | Metin tabanlı arama ve filtreleme |
| Apache Kafka | Domain event dağıtımı |
| RabbitMQ | Arka plan görev kuyrukları |

## 3.3 Frontend

| Teknoloji | Kullanım |
|---|---|
| Angular | Yönetim paneli |
| TypeScript | Tip güvenli istemci |
| Angular Material | UI bileşenleri |
| RxJS | Asenkron veri akışları |
| OpenAPI Generator (opsiyonel) | API istemcisi üretimi |

## 3.4 DevOps ve gözlemlenebilirlik

| Teknoloji | Kullanım |
|---|---|
| Docker | Container |
| Docker Compose | Yerel altyapı |
| Kubernetes | İleri aşama orchestration |
| GitHub Actions | CI pipeline |
| Prometheus | Metrik toplama |
| Grafana | Dashboard |
| OpenTelemetry | Trace / metric / log instrumentation |
| Jaeger | Distributed tracing arayüzü |
| Testcontainers | Gerçek bağımlılıklarla entegrasyon testi |

---

# 4. Sistem mimarisi

## 4.1 Üst seviye mimari

```mermaid
flowchart TB
    UI[Angular Admin Dashboard] --> GW[API Gateway]

    GW --> ID[Identity Service]
    GW --> PR[Product Service]
    GW --> WH[Warehouse Service]
    GW --> IV[Inventory Service]
    GW --> OR[Order Service]
    GW --> SH[Shipment Service]
    GW --> SE[Search Service]
    GW --> RP[Reporting Service]

    OR --> K[(Apache Kafka)]
    IV --> K
    PR --> K
    SH --> K

    K --> IV
    K --> OR
    K --> SH
    K --> SE
    K --> RP

    OR --> R[(RabbitMQ)]
    SH --> R
    R --> NO[Notification Service]

    ID --> DB1[(Identity PostgreSQL)]
    PR --> DB2[(Product PostgreSQL)]
    WH --> DB3[(Warehouse PostgreSQL)]
    IV --> DB4[(Inventory PostgreSQL)]
    OR --> DB5[(Order PostgreSQL)]
    SH --> DB6[(Shipment PostgreSQL)]

    IV --> RD[(Redis)]
    PR --> RD
    SH --> MO[(MongoDB)]
    SE --> ES[(Elasticsearch)]
```

## 4.2 Mimari ilkeler

1. **Database per service:** Her servis kendi veritabanının sahibidir.
2. **Loose coupling:** Servisler başka servislerin tablolarına veya iç sınıflarına erişmez.
3. **Contract first:** REST API ve event sözleşmeleri açıkça tanımlanır.
4. **Eventual consistency:** Asenkron süreçlerde anlık tutarlılık varsayılmaz.
5. **Resilience:** Timeout, retry, circuit breaker ve DLQ ihtiyaç olan noktalarda uygulanır.
6. **Observability:** HTTP ve messaging akışlarında correlation / trace bilgisi taşınır.
7. **Security by design:** Authentication ve authorization backend'de yapılır.
8. **Automation:** Build, test, migration ve image üretimi otomatikleştirilir.

## 4.3 İletişim tercihleri

| İletişim | Kullanım |
|---|---|
| REST | Anlık sorgular ve kullanıcı komutları |
| Kafka | Domain event ve servisler arası asenkron entegrasyon |
| RabbitMQ | Bildirim ve arka plan görevleri |
| Doğrudan DB erişimi | Servisler arasında yasak |

Bir kullanıcı isteğini çok sayıda senkron servis çağrısına bağlamaktan kaçınılır. Uzun süren iş akışları event ve durum sorgulama ile yürütülür.

---

# 5. Mikroservis kataloğu

## 5.1 API Gateway

**Görevleri**
- İstemciler için tek giriş noktası.
- İstekleri ilgili servise yönlendirme.
- JWT doğrulama veya güvenli token doğrulama entegrasyonu.
- Rate limiting.
- CORS.
- Correlation ID üretme / taşıma.
- Gateway health ve metrics.

**Yapmayacakları**
- Domain kuralı çalıştırmak.
- Veritabanına erişmek.
- İş event'i üretmek.

## 5.2 Identity Service

**Görevleri**
- Kullanıcı oluşturma ve yönetme.
- Login ve token üretimi.
- Rol ve permission yönetimi.
- Refresh token rotasyonu ve iptali.
- Kullanıcı aktif/pasif durumu.

**Temel tablolar**
- `users`
- `roles`
- `permissions`
- `user_roles`
- `role_permissions`
- `refresh_tokens`

Parolalar güçlü bir password hashing algoritmasıyla saklanır. JWT private key, secret veya gerçek credential repository'ye eklenmez.

## 5.3 Product Service

**Görevleri**
- Ürün CRUD.
- SKU ve barkod benzersizliği.
- Kategori yönetimi.
- Ölçü birimi.
- Ürün aktif/pasif durumu.
- Ürün değişiklik event'leri.

**Tablolar**
- `products`
- `categories`

**Event'ler**
- `ProductCreated`
- `ProductUpdated`
- `ProductDeactivated`

Örnek ürün alanları: `id`, `sku`, `barcode`, `name`, `description`, `category_id`, `unit`, `active`, `created_at`, `updated_at`, `version`.

## 5.4 Warehouse Service

**Görevleri**
- Depo oluşturma ve yönetme.
- Depo adresi ve operasyon durumu.
- Bölge, raf ve lokasyon tanımları.
- Depo kapasitesi gibi temel özellikler.

**Tablolar**
- `warehouses`
- `warehouse_locations`

İlk sürümde mağaza kayıtları Order Service içinde sınırlı bir teslimat noktası modeli olarak tutulabilir. İş alanı büyürse Store Service ayrı bir ADR ile çıkarılır.

## 5.5 Inventory Service

Projenin tutarlılık açısından en kritik servisidir.

**Görevleri**
- Depo ve ürün bazında stok bakiyesi.
- Stok girişi / çıkışı / düzeltmesi.
- Rezervasyon ve rezervasyon serbest bırakma.
- Kullanılabilir stok hesaplama.
- Minimum stok uyarısı.
- Stok hareket defteri.
- Eşzamanlı güncelleme kontrolü.

**Tablolar**
- `stock_items`
- `stock_movements`
- `stock_reservations`
- `outbox_events`
- `processed_events`

Önerilen stok alanları:
- `warehouse_id`
- `product_id`
- `on_hand_quantity`
- `reserved_quantity`
- `version`

Hesap:

`available_quantity = on_hand_quantity - reserved_quantity`

**Kurallar**
- Stok negatif olamaz.
- Rezervasyon miktarı pozitif olmalıdır.
- Aynı sipariş için duplicate rezervasyon engellenmelidir.
- Her stok değişikliği hareket kaydı üretmelidir.
- Optimistic locking (`@Version`) veya koşullu atomik SQL update kullanılmalıdır.
- Redis lock tek başına stok doğruluğunun garantisi değildir.

## 5.6 Order Service

**Görevleri**
- Mağaza siparişi oluşturma.
- Sipariş kalemleri ve miktar kontrolü.
- Sipariş durum makinesi.
- Depo eşleştirme sürecini yönetme.
- Stok rezervasyonu sürecini başlatma.
- Saga orchestration ve process state.
- Sipariş iptali.

**Tablolar**
- `orders`
- `order_items`
- `saga_instances`
- `outbox_events`
- `processed_events`

Önerilen durumlar:
- `PENDING`
- `RESERVING_STOCK`
- `CONFIRMED`
- `PREPARING`
- `READY_FOR_SHIPMENT`
- `SHIPPED`
- `DELIVERED`
- `CANCELLATION_PENDING`
- `CANCELLED`
- `FAILED`

Durum geçişleri açık bir state machine ile kontrol edilir.

## 5.7 Shipment Service

**Görevleri**
- Sevkiyat kaydı oluşturma.
- Sipariş ve sevkiyat ilişkisi.
- Paket / koli / kalem bilgileri.
- Araç ve taşıyıcı bilgileri (simülasyon).
- Dispatch ve teslimat durumu.
- Operasyon geçmişi.

**PostgreSQL tabloları**
- `shipments`
- `shipment_items`
- `shipment_status_history`

**MongoDB koleksiyonları**
- `shipment_tracking_events`
- `delivery_documents`

Kritik stok bakiyesi veya siparişin ana kaydı MongoDB'ye taşınmaz.

## 5.8 Notification Service

**Görevleri**
- E-posta ve uygulama içi bildirim görevleri.
- Sipariş onayı ve sevkiyat bildirimleri.
- Şablon yönetimi.
- Retry ve başarısız mesaj takibi.

RabbitMQ kuyrukları:
- `notification.email`
- `notification.in-app`
- `notification.dead-letter`

İlk aşamada gerçek sağlayıcı yerine log veya mock adapter kullanılabilir.

## 5.9 Search Service

**Görevleri**
- Ürün arama.
- SKU ve barkod arama.
- Sipariş numarası ve durum arama.
- Depo ve sevkiyat filtreleri.
- Elasticsearch index yönetimi.
- Kafka event'lerinden indeks güncelleme.

Elasticsearch ana veri kaynağı değildir; silinip ana servis verilerinden yeniden oluşturulabilir.

## 5.10 Reporting Service

**Görevleri**
- Sipariş sayısı ve durum dağılımı.
- Depo bazlı stok özeti.
- Sevkiyat performansı.
- Günlük operasyon metrikleri.
- Dashboard read model.

Event'lerden beslenen projection / read model tercih edilir. Rapor sorguları operasyonel transaction'ları yavaşlatmamalıdır.

---

# 6. Servisler arası iletişim

## 6.1 REST ne zaman?

- Kullanıcı ürün detayını istediğinde.
- Depo listesi görüntülendiğinde.
- Sipariş oluşturma komutu alındığında.
- Bir kaydın anlık doğrulanması gerektiğinde.

## 6.2 Kafka ne zaman?

- Bir domain olayı başka servisleri ilgilendiriyorsa.
- Birden fazla consumer aynı olayı kullanacaksa.
- İş akışının servisleri senkron bağlamaması gerekiyorsa.
- Arama ve raporlama projection'ları güncellenecekse.

## 6.3 RabbitMQ ne zaman?

- Bildirim gibi görev kuyrukları.
- Retry ve DLQ odaklı iş dağıtımı.
- Bir worker grubunun görev tüketmesi.

Kafka ve RabbitMQ aynı amaçla kullanılmaz. Her kullanımın gerekçesi dokümante edilir.

---

# 7. Veri sahipliği ve veritabanları

| Servis | Ana veri deposu | İkincil teknoloji |
|---|---|---|
| Identity | PostgreSQL | — |
| Product | PostgreSQL | Redis cache |
| Warehouse | PostgreSQL | — |
| Inventory | PostgreSQL | Redis |
| Order | PostgreSQL | — |
| Shipment | PostgreSQL | MongoDB |
| Notification | PostgreSQL (gerekirse) | RabbitMQ |
| Search | Elasticsearch | Kafka |
| Reporting | PostgreSQL read model | Kafka |

Aynı PostgreSQL sunucusu yerel geliştirmede kullanılabilir; ancak servisler ayrı database veya en azından ayrı schema ve kullanıcılarla izole edilir. Tercih edilen yaklaşım ayrı database ve ayrı kullanıcıdır.

## 7.1 Veri tasarım standartları

- Primary key: UUID.
- Tarihler: UTC.
- API tarihleri: ISO-8601.
- Para alanları: `NUMERIC`, floating point değil.
- Miktarlar: birime uygun decimal precision.
- Ana tablolarda `created_at`, gerektiğinde `updated_at`.
- Eşzamanlılık gereken kayıtlarda `version`.
- Foreign key yalnızca servis içi ilişkilerde.
- Servisler arası referanslar UUID / business identifier olarak tutulur.
- Cross-database foreign key kurulmaz.
- Schema değişiklikleri Flyway migration ile yapılır.

---

# 8. Domain ve veri modeli

Aşağıdaki ER diagram kavramsaldır. Tablolar servis sınırlarına göre farklı veritabanlarında bulunur.

```mermaid
erDiagram
    CATEGORY ||--o{ PRODUCT : contains
    WAREHOUSE ||--o{ WAREHOUSE_LOCATION : has
    WAREHOUSE ||--o{ STOCK_ITEM : stores
    PRODUCT ||--o{ STOCK_ITEM : tracked_as
    STOCK_ITEM ||--o{ STOCK_MOVEMENT : records
    STOCK_ITEM ||--o{ STOCK_RESERVATION : reserved_from
    ORDER ||--|{ ORDER_ITEM : contains
    ORDER ||--o{ SAGA_INSTANCE : orchestrates
    ORDER ||--o| SHIPMENT : fulfilled_by
    SHIPMENT ||--|{ SHIPMENT_ITEM : contains
```

## 8.1 Örnek tablolar

### `products`

| Alan | Tip | Açıklama |
|---|---|---|
| `id` | UUID | Primary key |
| `sku` | VARCHAR | Benzersiz ürün kodu |
| `barcode` | VARCHAR | Barkod |
| `name` | VARCHAR | Ürün adı |
| `category_id` | UUID | Kategori referansı |
| `unit` | VARCHAR | PIECE, KG vb. |
| `active` | BOOLEAN | Aktiflik |
| `version` | BIGINT | Optimistic lock |

### `stock_items`

| Alan | Tip | Açıklama |
|---|---|---|
| `id` | UUID | Primary key |
| `warehouse_id` | UUID | Depo referansı |
| `product_id` | UUID | Ürün referansı |
| `on_hand_quantity` | NUMERIC | Fiziksel stok |
| `reserved_quantity` | NUMERIC | Rezerve stok |
| `version` | BIGINT | Optimistic lock |

Unique constraint: `(warehouse_id, product_id)`.

### `stock_reservations`

| Alan | Tip | Açıklama |
|---|---|---|
| `id` | UUID | Primary key |
| `order_id` | UUID | Sipariş referansı |
| `warehouse_id` | UUID | Depo referansı |
| `product_id` | UUID | Ürün referansı |
| `quantity` | NUMERIC | Rezerve miktar |
| `status` | VARCHAR | ACTIVE, RELEASED, CONSUMED |
| `expires_at` | TIMESTAMP | Opsiyonel süre sonu |

Aynı iş emri için duplicate rezervasyon engellenecek unique / idempotency kuralı tanımlanmalıdır.

### `stock_movements`

| Alan | Tip | Açıklama |
|---|---|---|
| `id` | UUID | Hareket kimliği |
| `warehouse_id` | UUID | Depo |
| `product_id` | UUID | Ürün |
| `movement_type` | VARCHAR | IN, OUT, ADJUSTMENT, TRANSFER |
| `quantity` | NUMERIC | Hareket miktarı |
| `reference_id` | UUID | Sipariş / işlem referansı |
| `created_at` | TIMESTAMP | Oluşturulma |

---

# 9. Sipariş iş akışı ve Saga

## 9.1 Normal sipariş akışı

```mermaid
sequenceDiagram
    participant UI as Angular
    participant GW as Gateway
    participant O as Order Service
    participant K as Kafka
    participant I as Inventory Service
    participant S as Shipment Service
    participant N as Notification Service

    UI->>GW: Create Order
    GW->>O: POST /orders
    O->>O: Save Order + Outbox
    O-->>UI: 202 Accepted + Order ID
    O->>K: OrderCreated
    K->>I: OrderCreated
    I->>I: Reserve Stock
    I->>K: InventoryReserved
    K->>O: InventoryReserved
    O->>O: Update Saga State
    O->>K: ShipmentRequested
    K->>S: ShipmentRequested
    S->>S: Create Shipment
    S->>K: ShipmentCreated
    K->>O: ShipmentCreated
    O->>N: Notification Task
```

Asenkron süreç devam ediyorsa `202 Accepted` ve sipariş durum endpoint'i uygundur. İşlem anında tamamlanıyorsa API sözleşmesine göre `201 Created` değerlendirilebilir.

## 9.2 Saga orchestration

Order Service saga sürecini yönetir.

1. Sipariş kaydedilir.
2. Stok rezervasyonu istenir.
3. Rezervasyon başarılıysa sevkiyat oluşturulması istenir.
4. Sevkiyat oluşturulursa sipariş ilerletilir.
5. Bir adım başarısızsa compensation başlatılır.

**Compensation örnekleri**
- Stok rezerve edildi, sevkiyat oluşturulamadı: stok rezervasyonu serbest bırakılır.
- Sipariş iptal edildi ve henüz sevk edilmedi: rezervasyon serbest bırakılır.
- Sevkiyat başladıktan sonra iptal: ayrı iade / geri dönüş süreci gerekir.

Saga dağıtık transaction değildir. Her servis kendi yerel transaction'ını yönetir; başarısızlıklar telafi işlemleriyle ele alınır.

## 9.3 Sipariş durum makinesi

```mermaid
stateDiagram-v2
    [*] --> PENDING
    PENDING --> RESERVING_STOCK
    RESERVING_STOCK --> CONFIRMED
    RESERVING_STOCK --> FAILED
    CONFIRMED --> PREPARING
    PREPARING --> READY_FOR_SHIPMENT
    READY_FOR_SHIPMENT --> SHIPPED
    SHIPPED --> DELIVERED
    PENDING --> CANCELLED
    CONFIRMED --> CANCELLATION_PENDING
    PREPARING --> CANCELLATION_PENDING
    CANCELLATION_PENDING --> CANCELLED
    CANCELLATION_PENDING --> FAILED
```

Her geçişte actor, zaman, önceki durum, yeni durum ve gerekçe tutulur.

---

# 10. Kafka event tasarımı

## 10.1 Event envelope

Event'ler versiyonlanabilir, geriye uyumlu bir envelope kullanır.

```json
{
  "eventId": "a3e3f4f0-5c3a-4c8d-8d2a-111111111111",
  "eventType": "OrderCreated",
  "eventVersion": 1,
  "aggregateType": "Order",
  "aggregateId": "order-123",
  "occurredAt": "2026-12-03T12:00:00Z",
  "correlationId": "correlation-123",
  "causationId": null,
  "producer": "order-service",
  "payload": {
    "orderId": "order-123",
    "storeId": "store-001",
    "items": [
      {
        "productId": "product-001",
        "quantity": 10,
        "unit": "PIECE"
      }
    ]
  }
}
```

## 10.2 Topic planı

| Topic | Producer | Consumer |
|---|---|---|
| `product.events` | Product | Search, Reporting |
| `warehouse.events` | Warehouse | Reporting |
| `order.events` | Order | Inventory, Search, Reporting |
| `inventory.events` | Inventory | Order, Search, Reporting |
| `shipment.events` | Shipment | Order, Search, Reporting |

İlk sürümde domain bazlı topic ve `eventType` alanı kullanılabilir. Partition key olarak aggregate ID seçilerek aynı aggregate'e ait event sırası korunur.

## 10.3 Event isimleri

- `ProductCreated`
- `ProductUpdated`
- `ProductDeactivated`
- `WarehouseCreated`
- `OrderCreated`
- `OrderCancelled`
- `InventoryReservationRequested`
- `InventoryReserved`
- `InventoryReservationFailed`
- `InventoryReleased`
- `StockAdjusted`
- `ShipmentRequested`
- `ShipmentCreated`
- `ShipmentDispatched`
- `ShipmentDelivered`

Event geçmiş zamanda gerçekleşmiş olayı ifade eder. Komutlar event gibi adlandırılmaz.

## 10.4 Event schema kuralları

- Her event'in benzersiz `eventId` değeri olur.
- `eventVersion` bulunur.
- Breaking change yeni versiyon gerektirir.
- Mevcut consumer'ları bozan değişiklik yapılmaz.
- Hassas veri event payload'ına konulmaz.
- Payload yalnızca consumer'ın ihtiyaç duyduğu veriyi taşır.
- Event'ler mümkün olduğunca immutable kabul edilir.

---

# 11. Transactional Outbox ve Inbox

## 11.1 Transactional Outbox problemi

Bir servis DB kaydını commit ederken Kafka publish işlemi başarısız olabilir. Bu durumda veri kaydedilmiş ama event yayınlanmamış olur.

## 11.2 Çözüm

1. Domain kaydı ve outbox kaydı aynı DB transaction'ında yazılır.
2. Outbox publisher gönderilmemiş kayıtları okur.
3. Event Kafka'ya gönderilir.
4. Başarılı gönderim sonrası kayıt publish edilmiş olarak işaretlenir.
5. Başarısız gönderimde kontrollü retry uygulanır.

Örnek outbox alanları:
- `id`
- `aggregate_type`
- `aggregate_id`
- `event_type`
- `payload`
- `created_at`
- `published_at`
- `attempt_count`

Birden fazla publisher instance çalışırsa satırların güvenli paylaşımı, kilitlenmesi ve tekrar işlenmesi tasarlanmalıdır.

## 11.3 Inbox / idempotent consumer

Consumer aynı mesajı birden fazla kez alabilir.

- `event_id` benzersizliği kontrol edilir.
- İşlem ve processed event kaydı mümkünse aynı DB transaction'ında yapılır.
- Daha önce işlenen event tekrar uygulanmaz.
- Retry sayısı ve hata nedeni kaydedilir.

---

# 12. RabbitMQ ve arka plan işleri

RabbitMQ, domain event omurgası yerine görev dağıtımı için kullanılır.

## 12.1 Kuyruklar

- `notification.email`
- `notification.in-app`
- `notification.dead-letter`

İleride gerekirse:
- `report.export`
- `shipment.document.generate`

## 12.2 Mesaj davranışı

- Durable queue.
- Persistent message.
- Manual acknowledgement.
- Sınırlı retry.
- Dead Letter Exchange / Queue.
- Poison message kontrolü.
- Idempotent handler.

Notification Service mesajı aldıktan sonra sağlayıcıya gönderim yapar. İlk aşamada mock adapter kullanılır; gerçek sağlayıcı bağımlılığı zorunlu tutulmaz.

---

# 13. Redis stratejisi

## 13.1 Cache

Örnek cache alanları:
- Ürün detayları.
- Kategori listeleri.
- Depo temel bilgileri.

Örnek key'ler:
- `product:{productId}`
- `product:sku:{sku}`
- `warehouse:{warehouseId}`

Cache invalidation Product / Warehouse event'leriyle veya TTL ile yapılır.

## 13.2 Diğer kullanım alanları

- Gateway rate limit.
- Kısa ömürlü idempotency / koordinasyon verileri (tasarıma göre).
- Gerektiğinde dağıtık lock.

Redis kalıcı ve tek kopya olması gereken iş verisinin kaynağı değildir. Stok doğruluğu DB transaction, constraint ve atomik update ile sağlanır.

---

# 14. MongoDB ve Elasticsearch

## 14.1 MongoDB

İlk kullanım alanı Shipment Service'in esnek takip dokümanlarıdır.

Koleksiyonlar:
- `shipment_tracking_events`
- `delivery_documents`

Örnek:

```json
{
  "shipmentId": "shipment-123",
  "events": [
    {
      "type": "PICKED_UP",
      "occurredAt": "2026-12-03T12:00:00Z",
      "location": "WAREHOUSE-IST-01",
      "description": "Shipment picked up"
    }
  ]
}
```

MongoDB kullanımı gerçek doküman esnekliği ihtiyacına dayanmalıdır. Aynı veriyi gerekçesiz biçimde PostgreSQL ve MongoDB'de çoğaltma.

## 14.2 Elasticsearch

Kullanım:
- Ürün adı, SKU ve barkod arama.
- Sipariş numarası arama.
- Sevkiyat filtreleme.
- Durum, tarih ve depo bazlı arama.

Önerilen index'ler:
- `products-v1`
- `orders-v1`
- `shipments-v1`

Index mapping ve analyzer ayarları versiyonlanır. Elasticsearch eventual consistency ile çalışır; stok rezervasyonu gibi kritik kararlar için kullanılmaz. Index yeniden oluşturulabilir olmalıdır.

---

# 15. REST API tasarımı

## 15.1 Genel standartlar

- Prefix: `/api/v1`
- JSON request / response.
- Resource ID: UUID.
- Pagination: `page`, `size`, `sort`.
- Validation: Jakarta Bean Validation.
- Hata formatı: RFC 9457 Problem Details yaklaşımı.
- Tarihler: ISO-8601 / UTC.
- OpenAPI dokümantasyonu.
- Create / command endpoint'lerinde uygun olduğunda idempotency key.

## 15.2 Product API

| Method | Endpoint | Açıklama |
|---|---|---|
| GET | `/api/v1/products` | Ürün listesi |
| GET | `/api/v1/products/{id}` | Ürün detayı |
| POST | `/api/v1/products` | Ürün oluştur |
| PUT | `/api/v1/products/{id}` | Ürün güncelle |
| DELETE | `/api/v1/products/{id}` | Ürünü pasifleştir |

Örnek request:

```json
{
  "sku": "MIG-10001",
  "barcode": "8690000000001",
  "name": "Tam Yagli Sut 1L",
  "categoryId": "00000000-0000-0000-0000-000000000001",
  "unit": "PIECE",
  "active": true
}
```

## 15.3 Warehouse API

| Method | Endpoint | Açıklama |
|---|---|---|
| GET | `/api/v1/warehouses` | Depoları listele |
| GET | `/api/v1/warehouses/{id}` | Depo detayı |
| POST | `/api/v1/warehouses` | Depo oluştur |
| PUT | `/api/v1/warehouses/{id}` | Depo güncelle |
| GET | `/api/v1/warehouses/{id}/locations` | Lokasyonları listele |
| POST | `/api/v1/warehouses/{id}/locations` | Lokasyon ekle |

## 15.4 Inventory API

| Method | Endpoint | Açıklama |
|---|---|---|
| GET | `/api/v1/inventory` | Stok listesi |
| GET | `/api/v1/inventory/{warehouseId}/{productId}` | Stok detayı |
| POST | `/api/v1/inventory/adjustments` | Stok düzeltme |
| POST | `/api/v1/inventory/reservations` | Rezervasyon |
| POST | `/api/v1/inventory/reservations/{id}/release` | Rezervasyon serbest bırakma |
| GET | `/api/v1/inventory/movements` | Hareket geçmişi |

## 15.5 Order API

| Method | Endpoint | Açıklama |
|---|---|---|
| GET | `/api/v1/orders` | Sipariş listesi |
| GET | `/api/v1/orders/{id}` | Sipariş detayı |
| POST | `/api/v1/orders` | Sipariş oluştur |
| POST | `/api/v1/orders/{id}/cancel` | İptal isteği |
| GET | `/api/v1/orders/{id}/status` | Süreç durumu |

## 15.6 Shipment API

| Method | Endpoint | Açıklama |
|---|---|---|
| GET | `/api/v1/shipments` | Sevkiyat listesi |
| GET | `/api/v1/shipments/{id}` | Sevkiyat detayı |
| POST | `/api/v1/shipments/{id}/dispatch` | Sevkiyatı çıkar |
| POST | `/api/v1/shipments/{id}/deliver` | Teslim edildi işaretle |
| GET | `/api/v1/shipments/{id}/tracking` | Takip geçmişi |

Bu endpoint'ler hedef sözleşmedir. Implementasyon sırasında OpenAPI ile kesinleştirilir.

---

# 16. Güvenlik

- Production ortamında HTTPS zorunludur.
- Parolalar hash'lenir; düz metin saklanmaz.
- JWT imzası, issuer ve audience doğrulanır.
- Access token kısa ömürlü tutulur.
- Refresh token rotasyon ve iptal mekanizmasına sahip olur.
- Rol ve permission kontrolleri backend'de yapılır.
- Servisler arası iletişimde servis kimliği kullanılır.
- Secret'lar environment / secret manager üzerinden sağlanır.
- `.env` Git'e eklenmez.
- CORS açıkça tanımlanır.
- Rate limiting ve input validation uygulanır.
- Loglara token, parola veya hassas veri yazılmaz.
- DB kullanıcıları minimum yetki prensibiyle ayrılır.

---

# 17. Hata yönetimi ve dayanıklılık

## 17.1 HTTP çağrıları

- Connect ve read timeout.
- Sınırlı retry.
- Exponential backoff.
- Circuit breaker (gerektiğinde).
- Bulkhead (gerektiğinde).
- İş anlamı doğru değilse fallback kullanılmaz.

Validation ve business rule hataları retry edilmez.

## 17.2 Messaging

- Kontrollü consumer concurrency.
- Event ID ile idempotency.
- Retry ve DLQ.
- Poison message yönetimi.
- Schema compatibility.
- Consumer lag izleme.

## 17.3 Stok tutarlılığı

- Negatif stok DB constraint / atomik update ile engellenir.
- Rezervasyon transaction içinde yapılır.
- Duplicate rezervasyon unique / idempotency kontrolüyle engellenir.
- Stok hareket ledger'ı tutulur.
- Reconciliation job ile bakiye ve hareketler karşılaştırılabilir.

---

# 18. Frontend tasarımı

## 18.1 Amaç

Backend süreçlerini gözlemlemek ve temel operasyonları yürütmek için minimal bir Angular yönetim paneli.

## 18.2 Sayfalar

| Sayfa | Özellik |
|---|---|
| Login | Kullanıcı girişi |
| Dashboard | Sipariş, stok, depo ve sevkiyat özetleri |
| Products | Liste, arama, ekleme, düzenleme |
| Warehouses | Depo ve lokasyon yönetimi |
| Inventory | Stok, hareket ve rezervasyon |
| Orders | Sipariş oluşturma, detay ve durum |
| Shipments | Sevkiyat ve takip |
| Users | Admin kullanıcı ve rol yönetimi |

## 18.3 Tasarım ilkeleri

- Masaüstü öncelikli ve responsive.
- Sol navigasyon.
- Üst bar: kullanıcı, bildirim ve ortam bilgisi.
- Dashboard KPI kartları.
- Liste ekranlarında pagination, sorting ve filtering.
- Formlarda UX validation ve backend validation.
- Loading, empty, error ve success durumları.
- Durumlar yalnızca renkle anlatılmaz; metin / ikon da kullanılır.
- Kritik operasyonlarda onay diyaloğu.

## 18.4 Angular klasör yapısı

```text
frontend/admin-dashboard/
└── src/
    ├── app/
    │   ├── core/
    │   │   ├── auth/
    │   │   ├── guards/
    │   │   ├── interceptors/
    │   │   └── layout/
    │   ├── shared/
    │   │   ├── components/
    │   │   ├── models/
    │   │   └── utils/
    │   ├── features/
    │   │   ├── dashboard/
    │   │   ├── products/
    │   │   ├── warehouses/
    │   │   ├── inventory/
    │   │   ├── orders/
    │   │   ├── shipments/
    │   │   └── users/
    │   └── app.routes.ts
    ├── environments/
    └── styles/
```

---

# 19. Repository ve klasör yapısı

Monorepo tercih edilir. Her servis bağımsız Maven modülü, Docker image ve deployment birimidir.

```text
smart-logistics/
├── backend/
│   ├── pom.xml
│   ├── gateway-service/
│   ├── identity-service/
│   ├── product-service/
│   ├── warehouse-service/
│   ├── inventory-service/
│   ├── order-service/
│   ├── shipment-service/
│   ├── notification-service/
│   ├── search-service/
│   ├── reporting-service/
│   └── shared/
│       ├── event-contracts/
│       └── observability/
├── frontend/
│   └── admin-dashboard/
├── infrastructure/
│   ├── docker/
│   ├── kafka/
│   ├── rabbitmq/
│   ├── postgres/
│   ├── monitoring/
│   └── kubernetes/
├── docs/
│   ├── architecture/
│   ├── adr/
│   ├── api/
│   ├── events/
│   ├── runbooks/
│   └── diagrams/
├── scripts/
├── .github/
│   └── workflows/
├── docker-compose.yml
├── .env.example
├── .gitignore
├── LICENSE
└── README.md
```

## 19.1 Servis içi paket yapısı

Örnek `inventory-service`:

```text
com.smartlogistics.inventory/
├── domain/
│   ├── model/
│   ├── valueobject/
│   ├── event/
│   ├── exception/
│   └── repository/
├── application/
│   ├── command/
│   ├── query/
│   ├── usecase/
│   ├── service/
│   └── port/
├── infrastructure/
│   ├── persistence/
│   ├── messaging/
│   ├── cache/
│   ├── configuration/
│   └── adapter/
└── presentation/
    ├── rest/
    ├── request/
    ├── response/
    └── exception/
```

Bu yapı domain/application/infrastructure/presentation ayrımını görünür kılar. İhtiyaç oluşmadan boş sınıf veya gereksiz soyutlama oluşturulmaz.

## 19.2 Shared module kuralları

Paylaşılabilecekler:
- Versiyonlanmış event contract'ları.
- Gerçekten ortak teknik observability yardımcıları.
- Ortak serialization desteği.

Paylaşılmaması gerekenler:
- JPA entity'leri.
- Repository interface'leri.
- Domain service'ler.
- Servis iş kuralları.
- Başka servisin DTO / model sınıfları.

---

# 20. Logging ve gözlemlenebilirlik

## 20.1 Structured log alanları

- `timestamp`
- `level`
- `service`
- `environment`
- `traceId`
- `spanId`
- `correlationId`
- `eventId`
- `message`

Loglarda secret ve kişisel veri bulunmamalıdır.

## 20.2 Prometheus metrikleri

- HTTP request count ve latency.
- JVM memory / GC.
- DB connection pool.
- Kafka consumer lag.
- RabbitMQ queue depth.
- Outbox backlog.
- DLQ message count.
- Sipariş tamamlanma süresi.
- Stok rezervasyon başarısızlık oranı.

## 20.3 Grafana dashboard'ları

1. Platform health.
2. JVM ve servis kaynakları.
3. Kafka / RabbitMQ.
4. Sipariş akışı.
5. Stok ve rezervasyon.
6. API latency ve hata oranı.

## 20.4 Distributed tracing

OpenTelemetry trace context HTTP ve messaging üzerinden taşınır. Jaeger üzerinden bir siparişin Gateway'den Inventory ve Shipment servislerine uzanan izi incelenebilir.

---

# 21. Test stratejisi

## 21.1 Unit test

- Domain kuralları.
- Stok hesaplama.
- Rezervasyon.
- Sipariş state machine.
- Saga geçişleri.
- Validation.

Araçlar: JUnit 5, Mockito, AssertJ.

## 21.2 Integration test

- Repository ve migration.
- REST endpoint.
- Kafka producer / consumer.
- RabbitMQ listener.
- Redis adapter.
- MongoDB repository.

Araç: Testcontainers.

## 21.3 Contract test

- REST API sözleşmeleri.
- Event schema uyumluluğu.
- Producer / consumer beklentileri.

## 21.4 Kritik test senaryoları

1. Yeterli stokta sipariş başarılı olur.
2. Yetersiz stokta rezervasyon reddedilir.
3. İki eşzamanlı sipariş aynı son stoğu aşamaz.
4. Aynı event iki kez geldiğinde stok ikinci kez değişmez.
5. Outbox publish geçici olarak başarısızsa event kaybolmaz.
6. Shipment oluşturma başarısızsa saga compensation çalışır.
7. DLQ mesajı incelenebilir ve kontrollü replay edilebilir.
8. Yetkisiz kullanıcı stok düzeltmesi yapamaz.
9. Servis yeniden başladığında yarım kalan outbox işlemleri devam eder.
10. Elasticsearch index'i yeniden oluşturulabilir.

---

# 22. Docker ve yerel geliştirme

## 22.1 Altyapı bileşenleri

İlk aşama:
- PostgreSQL.
- Redis.
- Kafka.
- RabbitMQ.

İlerleyen aşama:
- MongoDB.
- Elasticsearch.
- Prometheus.
- Grafana.
- OpenTelemetry Collector / Jaeger.

## 22.2 Compose ilkeleri

- Sabit ve desteklenen image tag'leri kullan.
- `latest` kullanma.
- Secret'ları `.env` ile sağla; `.env` dosyasını Git'e ekleme.
- `.env.example` yalnızca örnek değerler içersin.
- Her bileşende healthcheck ve kalıcı volume tanımla.
- Gerekmedikçe tüm portları host'a açma.
- Yerel ve production yapılandırmalarını ayır.

## 22.3 Başlangıç komutları

```bash
docker compose up -d
docker compose ps
docker compose logs -f
```

Uygulamalar ilk aşamada IDE veya Maven üzerinden, altyapı Compose üzerinden çalıştırılabilir.

---

# 23. Kubernetes ve deployment

Kubernetes ilk sprintin parçası değildir. Önce Docker Compose üzerinde çalışan, test edilebilir servisler oluşturulur.

## 23.1 Hedef Kubernetes kaynakları

- Deployment.
- Service.
- ConfigMap.
- Secret veya harici secret yönetimi.
- Ingress.
- HorizontalPodAutoscaler.
- Liveness / readiness probes.
- Resource requests / limits.
- Gerekli stateful bileşenler için PersistentVolumeClaim.

## 23.2 Deployment prensipleri

- Her mikroservis ayrı image.
- Immutable image tag.
- Environment bazlı config.
- Rolling deployment.
- Graceful shutdown.
- DB migration stratejisi.
- Health endpoint.
- Resource limit.

Stateful altyapıların Kubernetes üzerinde çalıştırılması şart değildir; yönetilen servis veya ayrı altyapı tercih edilebilir.

---

# 24. CI/CD ve Git akışı

## 24.1 Branch yaklaşımı

- `main`: kararlı kod.
- `feature/<name>`: özellik geliştirme.
- `fix/<name>`: hata düzeltme.

Kişisel projede uzun ömürlü develop branch zorunlu değildir.

## 24.2 Pull request kontrol listesi

- Build başarılı.
- Unit test başarılı.
- İlgili integration test başarılı.
- Lint / format kontrolü.
- Secret scan.
- Docker build.
- API / event contract değişiklikleri dokümante edilmiş.
- README / ADR güncellenmiş.

## 24.3 GitHub Actions pipeline

1. Checkout.
2. JDK kurulumu.
3. Maven cache.
4. `./mvnw verify`.
5. Frontend varsa `npm ci` ve build.
6. Docker image build.
7. İleride registry push.
8. Deployment aşaması.

---

# 25. Dokümantasyon ve ADR

Mimari kararlar `docs/adr/` altında kaydedilir.

Önerilen ADR'ler:

- ADR-001: Monorepo seçimi.
- ADR-002: Microservices ve database-per-service.
- ADR-003: Java / Spring Boot platformu.
- ADR-004: Kafka'nın domain event altyapısı olması.
- ADR-005: RabbitMQ'nun background task altyapısı olması.
- ADR-006: Transactional Outbox.
- ADR-007: Saga orchestration.
- ADR-008: Inventory concurrency kontrolü.
- ADR-009: PostgreSQL ve MongoDB veri sınırları.
- ADR-010: JWT / identity yaklaşımı.
- ADR-011: Observability standardı.
- ADR-012: Kubernetes deployment stratejisi.

Her ADR şu bölümleri içerir:
- Context.
- Decision.
- Alternatives considered.
- Consequences.
- Status.

---

# 26. Geliştirme milestone'ları

Süreler çalışma temposuna bağlıdır; bu plan bir süre taahhüdü değil, geliştirme sırasıdır.

## Milestone 0 — Project Foundation

- [ ] GitHub repository oluştur.
- [x] README taslağı.
- [x] Java 21 kurulumunu doğrula.
- [x] Maven Wrapper oluştur.
- [x] Root Maven yapılandırması.
- [x] Backend modül yapısı.
- [x] `.gitignore`.
- [x] `.env.example`.
- [x] İlk ADR kayıtları.

**Kabul kriteri:** Proje temiz bir ortamda clone edilip Maven build alabilmeli.

## Milestone 1 — Local Infrastructure & First Services

- [x] Docker Compose PostgreSQL.
- [x] Docker Compose Redis.
- [x] Docker Compose Kafka.
- [x] Docker Compose RabbitMQ.
- [x] API Gateway.
- [x] Product Service.
- [x] Warehouse Service.
- [x] Flyway migration.
- [x] OpenAPI.
- [x] Global error response.
- [x] Unit / integration test.

**Kabul kriteri:** Gateway üzerinden ürün ve depo API'leri çağrılabilmeli; kayıtlar kalıcı olmalı.

## Milestone 2 — Inventory Core

- [x] Inventory domain modeli.
- [x] Stock item.
- [x] Stock movement ledger.
- [x] Reservation modeli.
- [x] Atomik stok rezervasyonu.
- [x] Optimistic locking / concurrency.
- [x] Redis cache.
- [x] Idempotency.
- [x] Concurrency integration test.

**Kabul kriteri:** Eşzamanlı siparişlerde stok negatif olmamalı ve duplicate rezervasyon oluşmamalı.

## Milestone 3 — Messaging Foundation

- [x] Event envelope.
- [x] Event contract versioning.
- [x] Kafka producer / consumer.
- [x] Outbox table.
- [x] Outbox publisher.
- [x] Inbox / processed event.
- [x] Retry.
- [x] DLQ.
- [x] Correlation ID.
- [x] Messaging integration tests.

**Kabul kriteri:** DB ve event publish arasındaki hata senaryolarında event kaybolmamalı; duplicate event iş etkisini tekrarlamamalı.

## Milestone 4 — Order & Saga

- [x] Order domain.
- [x] Order state machine.
- [x] Order API.
- [x] Inventory reservation event akışı.
- [x] Saga orchestration.
- [x] Compensation.
- [x] Order cancellation.
- [x] Failure scenario tests.

**Kabul kriteri:** Siparişin başarılı ve başarısız akışları uçtan uca test edilebilmeli.

## Milestone 5 — Shipment

- [x] Shipment domain.
- [x] Shipment API.
- [x] Shipment creation event.
- [x] Dispatch / delivery.
- [x] Tracking history.
- [x] MongoDB dokümanları.
- [x] Order ile event entegrasyonu.

**Kabul kriteri:** Onaylanan sipariş için sevkiyat oluşturulabilmeli ve teslimata kadar takip edilebilmeli.

## Milestone 6 — Identity & Notifications

- [x] Identity Service.
- [x] Login.
- [x] JWT.
- [x] Refresh token.
- [x] Roles / permissions.
- [x] Gateway security.
- [x] RabbitMQ notification queue.
- [x] Retry / DLQ.
- [x] Mock email adapter.

**Kabul kriteri:** Yetkisiz kullanıcı korumalı API'lere erişememeli; bildirim görevi kuyruğa alınabilmeli.

## Milestone 7 — Search & Reporting

- [x] Elasticsearch.
- [x] Product index.
- [x] Order index.
- [x] Shipment index.
- [x] Kafka projection consumer.
- [x] Reporting read model.
- [x] Dashboard summary API.

**Kabul kriteri:** Arama indeksleri event'lerle güncellenebilmeli ve yeniden oluşturulabilmeli.

## Milestone 8 — Angular Dashboard

- [x] Angular uygulaması.
- [x] Login ekranı.
- [x] Layout ve navigation.
- [x] Dashboard.
- [x] Product CRUD.
- [x] Warehouse CRUD.
- [x] Inventory ekranı.
- [x] Order ekranı.
- [x] Shipment ekranı.
- [x] Error / loading / empty states.

**Kabul kriteri:** Temel operasyonlar panelden yürütülebilmeli.

## Milestone 9 — Production Readiness

- [x] Testcontainers (tüm servislerde; 496 backend testi).
- [x] Contract tests (24 olay payload altın dosyası + 9 serviste REST/yetki altın dosyası; mutasyonla doğrulandı).
- [x] OpenTelemetry (OTLP/HTTP; HTTP + Kafka, outbox üzerinden kopmayan iz).
- [x] Prometheus (13 hedef, 8 uyarı kuralı).
- [x] Grafana (6 pano, kod olarak).
- [x] Jaeger.
- [x] Structured logs (JSON; traceId/spanId/correlationId/eventId).
- [x] Docker image optimizasyonu (jlink, katmanlı jar, sayısal root olmayan kullanıcı; 382–479 MB → 223–322 MB).
- [x] Kubernetes manifests (Kustomize; **yalnızca statik doğrulandı**, canlı kümede çalıştırılmadı).
- [x] GitHub Actions (**henüz bir GitHub deposunda çalıştırılmadı**; `actionlint` ile doğrulandı).
- [x] Security review (`docs/security/review-milestone-9.md`: 21 bulgu; 12 düzeltildi, 1 kısmen, kalanlar kabul edildi/açık).
- [x] Load / concurrency tests (k6: 60 eşzamanlı sipariş / 10 stok → fazla satış yok).
- [x] Runbook ve mimari diyagramlar.

**Kabul kriteri:** Temel akışlar otomatik testli, gözlemlenebilir ve tekrarlanabilir şekilde deploy edilebilir olmalı.

---

# 27. İlk sprint: adım adım başlangıç

## Adım 1 — Repository oluştur

GitHub üzerinde `smart-logistics` isimli yeni repository oluştur.

Açıklama önerisi:

> Distributed warehouse and supply chain management platform built with Java, Spring Boot, Apache Kafka, RabbitMQ, PostgreSQL, Redis and Docker.

Başlangıç dosyaları:
- `README.md`
- `.gitignore`
- `LICENSE`
- `.env.example`

## Adım 2 — Geliştirme ortamını doğrula

MacBook Pro Apple Silicon ortamında:

```bash
java -version
mvn -version
docker --version
docker compose version
git --version
node --version
npm --version
```

Java 21 aktif olmalı. Maven Wrapper repository içinde bulunmalı. Docker Desktop çalışır durumda olmalı.

## Adım 3 — Klasörleri oluştur

```bash
mkdir -p smart-logistics
cd smart-logistics

mkdir -p backend frontend
mkdir -p infrastructure/{docker,kafka,rabbitmq,postgres,monitoring,kubernetes}
mkdir -p docs/{architecture,adr,api,events,runbooks,diagrams}
mkdir -p scripts .github/workflows
```

## Adım 4 — İlk Maven modülleri

İlk aşamada yalnızca şu modüller oluşturulur:

```text
backend/
├── pom.xml
├── gateway-service/
├── product-service/
└── warehouse-service/
```

Root POM:
- Java release 21.
- Spring Boot parent / dependency management.
- Maven compiler plugin.
- Test dependency management.
- Ortak plugin sürümleri.

Her servis bağımsız Spring Boot executable JAR üretir. Spring Boot / Spring Cloud uyumluluğu resmi matristen doğrulanır.

## Adım 5 — İlk Docker altyapısı

İlk Compose dosyasında:
- PostgreSQL.
- Redis.
- Kafka (local geliştirme için KRaft single-node olabilir).
- RabbitMQ.

Her bileşende:
- Sabit image tag.
- Healthcheck.
- Volume.
- Gerekli portlar.
- Environment değişkenleri.
- Güvenli varsayılan credential.
- `.env.example` tanımı.

## Adım 6 — Product Service geliştir

Sıra:
1. Domain model.
2. Repository port / adapter.
3. Application use case.
4. REST controller.
5. Request / response DTO.
6. Validation.
7. Flyway migration.
8. Exception handler.
9. Unit test.
10. Integration test.
11. OpenAPI.

## Adım 7 — Warehouse Service geliştir

Aynı mimari prensipleri uygula. Product Service sınıflarını ortak domain modülüne taşımak yerine her servis kendi domain modeline sahip olsun.

## Adım 8 — API Gateway ekle

İlk route'lar:
- `/api/v1/products/**` → Product Service.
- `/api/v1/warehouses/**` → Warehouse Service.

İlk aşamada local route'lar çalıştırılır. Identity tamamlandığında JWT doğrulama ve authorization eklenir.

## Adım 9 — İlk doğrulama

- [x] Product oluştur.
- [x] Product listele.
- [x] Product güncelle.
- [x] Warehouse oluştur.
- [x] Warehouse listele.
- [x] Gateway üzerinden endpoint'leri çağır.
- [x] Servisleri yeniden başlat ve verinin kalıcılığını doğrula.
- [x] Testleri çalıştır.
- [x] README'ye çalıştırma adımlarını ekle.

---

# 28. Definition of Done

Bir özellik aşağıdaki koşullar sağlanmadan tamamlanmış sayılmaz:

- [ ] İş kuralı tanımlandı.
- [ ] API veya event contract dokümante edildi.
- [ ] Validation eklendi.
- [ ] Hata senaryoları ele alındı.
- [ ] Unit test yazıldı.
- [ ] Gerekli integration test yazıldı.
- [ ] Log / trace bilgileri eklendi.
- [ ] DB değişikliği migration ile yapıldı.
- [ ] Secret veya hassas veri loglanmıyor.
- [ ] README / ADR güncellendi.
- [ ] Build ve test pipeline başarılı.

---

# 29. Riskler ve teknik kararlar

| Risk | Önlem |
|---|---|
| Çok fazla teknolojiyle başlangıcın gecikmesi | Önce core servisler, sonra ek altyapılar |
| Servisler arasında aşırı bağımlılık | Database per service ve event contract |
| Duplicate event | Inbox / idempotent consumer |
| DB kaydı olup event yayınlanmaması | Transactional Outbox |
| Negatif stok | DB transaction, atomik update, constraint |
| Redis lock'a aşırı güven | DB seviyesinde tutarlılık garantisi |
| Kafka / RabbitMQ'nun aynı amaçla kullanılması | Sorumlulukları ayır |
| Elasticsearch verisinin eskimesi | Eventual consistency ve reindex |
| Gereksiz shared library | Yalnızca teknik / contract paylaşımı |
| Erken Kubernetes | Compose üzerinde çalışan sistemden sonra geçiş |
| Güvenlik açıkları | JWT doğrulama, minimum yetki, secret yönetimi |
| Kapsamın büyümesi | Milestone ve kabul kriterleri |

## 29.1 Önemli kapsam kontrolü

Bu proje kapsamlı bir portföy çalışmasıdır. Bütün teknolojileri ilk günden eklemek yerine işleyen bir dikey akış oluşturmak önceliklidir:

**Product → Warehouse → Inventory → Order → Shipment**

Önce bu akışın doğru çalışması sağlanır. Search, Reporting, Notification, Kubernetes ve gelişmiş gözlemlenebilirlik daha sonra eklenir.

---

# 30. CV ve GitHub sunumu

Proje gerçekten geliştirildikten ve ilgili özellikler doğrulandıktan sonra CV'de kullanılabilecek örnek:

**SmartLogistics — Distributed Warehouse & Supply Chain Management Platform**  
*Personal Project | Java 21, Spring Boot, Kafka, RabbitMQ, PostgreSQL, Redis, MongoDB, Elasticsearch, Docker, Angular*

- Designed and developed a microservices-based warehouse and supply chain management platform using Java and Spring Boot.
- Implemented event-driven communication between services using Apache Kafka and RabbitMQ.
- Built inventory reservation and stock movement mechanisms with transaction consistency and concurrency controls.
- Applied Transactional Outbox, idempotent consumers and Saga orchestration patterns for distributed workflows.
- Integrated PostgreSQL, Redis, MongoDB and Elasticsearch for service-specific persistence, caching and search.
- Containerized services with Docker and implemented automated tests and observability.

Yalnızca gerçekten geliştirilen, test edilen ve açıklanabilecek maddeler CV'de bırakılmalıdır.

## 30.1 GitHub README içeriği

1. Proje özeti.
2. İş problemi.
3. Teknoloji stack'i.
4. Mimari diyagram.
5. Mikroservis sorumlulukları.
6. Local setup.
7. Environment variables.
8. API dokümantasyonu.
9. Event akışları.
10. Test çalıştırma.
11. Ekran görüntüleri.
12. Bilinen kısıtlar ve roadmap.

---

# 31. Proje takip listesi

## Tasarım

- [x] Proje fikri ve kapsam belirlendi.
- [x] İlk mimari tasarım oluşturuldu.
- [x] Mikroservis sorumlulukları belirlendi.
- [x] Teknoloji stack'i belirlendi.
- [x] Milestone planı hazırlandı.

## Geliştirme

- [ ] GitHub repository oluşturuldu.
- [ ] İlk commit yapıldı.
- [x] Docker Compose altyapısı çalışıyor.
- [x] İlk Spring Boot servisi çalışıyor.
- [x] İlk Gateway route'u çalışıyor.
- [x] Product API tamamlandı.
- [x] Warehouse API tamamlandı.
- [x] Inventory rezervasyon akışı tamamlandı.
- [x] Kafka Outbox / Inbox tamamlandı.
- [x] Order Saga tamamlandı.
- [x] Shipment akışı tamamlandı.
- [x] Identity ve authorization tamamlandı.
- [x] Notification kuyruğu tamamlandı.
- [x] Search ve Reporting tamamlandı.
- [x] Angular panel tamamlandı.
- [x] CI pipeline tamamlandı (workflow'lar yazıldı ve doğrulandı; GitHub deposunda henüz koşmadı).
- [x] Observability tamamlandı.
- [x] Kubernetes deployment hazırlandı (statik doğrulama).

**Mevcut durum:** Milestone 0–9 uygulandı ve doğrulandı (GitHub repository oluşturma ve LICENSE seçimi kullanıcıda bekliyor).  
**Aktif milestone:** yok (tüm milestone'lar tamamlandı).  
**Sonraki iş (milestone dışı):** GitHub deposu + ilk CI koşusu, Kubernetes manifest'lerinin canlı kümede denenmesi, JWT anahtar rotasyonu (JWKS), TLS/mesh, Alertmanager, imaj yayın hattı.

**Uygulama notları (Milestone 0–9):**
- Sürümler: Java 21, Spring Boot 4.2.0, Spring Cloud 2026.0.0, Maven 3.9.11 (bkz. ADR-003).
- Maven kökü `backend/` altındadır: `cd backend && ./mvnw verify`.
- Tüm servisler ve altyapı repo kökündeki tek `docker-compose.yml` içindedir.
- RabbitMQ yalnızca Notification Service tarafından kullanılır (Milestone 6). Redis: Inventory okuma cache'i ve gateway auth hız sınırı.
- Messaging (Milestone 3): `backend/shared/{event-contracts,observability,messaging}` modülleri (ADR-013). Outbox/Inbox/DLT için ADR-006.
  Sapmalar/eklemeler: `outbox_events` blueprint alanlarına ek olarak `seq, topic, event_version, correlation_id, next_attempt_at, last_error`
  içerir; `processed_events` anahtarı `(event_id, consumer)`; `WarehouseUpdated` event'i eklendi; `InventoryReservationFailed` Milestone 4'e bırakıldı.
  Inventory, Product/Warehouse event'lerini `product_refs` / `warehouse_refs` tablolarına yansıtır (henüz doğrulamada kullanılmıyor).
  Çalıştırma: Maven'de shared modüller için `-am` kullanın (`./mvnw -pl inventory-service -am test`).
- Order & Saga (Milestone 4): `order-service` (port 8084, `order_db`), ADR-007, `docs/architecture/order-saga.md`. Blueprint'ten sapmalar/eklemeler:
  - Durum makinesine `RESERVING_STOCK → CANCELLATION_PENDING` eklendi (rezervasyon sürerken iptal / zaman aşımı); `PENDING` kısa ömürlüdür.
  - `InventoryReservationRequested` kullanılmadı (komut adı yasağı): talep `OrderCreated`'ın kendisidir. Eklenen event'ler: `OrderConfirmed`,
    `OrderFailed`, `OrderCancellationRequested`, `OrderCancelled`, `InventoryReservationFailed`.
  - `orders`, `order_items`, `saga_instances`, `order_status_history`, `stores`; persistence JdbcClient (sürüm kontrollü UPDATE). Mağaza
    kayıtları Order Service içinde (§5.4). Depo eşleştirme yok: `warehouseId` istemciden gelir.
  - Ek endpoint'ler: `POST /orders/{id}/prepare`, `/ready` (depo operatörü), `GET/POST /stores`. Saga zaman aşımları yapılandırılabilir
    (`order.saga.*`).
  - Inventory: `OrderCreated`/`OrderCancellationRequested` tüketir; kullanılamaz depo/ürün (referans modeli, yalnızca BİLİNEN kayıtlar)
    `InventoryReservationFailed` olarak sonuçlanır.
- Shipment (Milestone 5): `shipment-service` (port 8085, `shipment_db` PostgreSQL + `shipment_db` MongoDB), ADR-009, ADR-007 uzantısı. Blueprint'ten sapmalar/eklemeler:
  - `ShipmentRequested` kullanılmadı (komut adı yasağı): sevkiyatı `OrderConfirmed` tetikler (teslimat noktası + kalemler eklendi; v1'e geriye uyumlu alan ekleme).
    Eklenen event'ler: `OrderReadyForShipment`, `OrderShipped`, `OrderDelivered`, `ShipmentCreationFailed`, `ShipmentCancelled`.
  - Saga'ya `SHIPMENT_CREATION` adımı (kendi zaman aşımı) ve hata kaynaklı telafi eklendi: sevkiyat oluşturulamazsa stok serbest bırakılır, sipariş `FAILED` olur.
    Sevkiyat durumları: `CREATED → READY → DISPATCHED → DELIVERED` (+ `CANCELLED`); `READY`, `OrderReadyForShipment` ile olur ve sevk yalnızca `READY`'ye yapılır.
  - PostgreSQL: `shipments`, `shipment_items`, `shipment_status_history` (yetkili durum). MongoDB: `shipment_tracking_events` (sevkiyat başına tek doküman,
    serbest `attributes`), `delivery_documents`. Yaşam döngüsü MongoDB'ye yazılmaz; tracking API'si ikisini birleştirir.
  - Paket/koli bilgisi yalnızca `packageCount` olarak tutulur; taşıyıcı/araç sevk anında girilen simülasyon verisidir. Kapasite kuralı basit bir simülasyondur.
  - Ek endpoint: `POST /shipments/{id}/tracking` (serbest alanlı takip noktası).
- Identity & Notifications (Milestone 6): `identity-service` (8086, `identity_db`), `notification-service` (8087, `notification_db`), `shared/security` + `shared/security-test`,
  ADR-010, ADR-014, ADR-005 (somutlaştırıldı). Blueprint'ten sapmalar/eklemeler:
  - JWT RS256; özel anahtar yalnızca Identity'de (Docker secret, `scripts/generate-jwt-keys.sh`, `/secrets/` gitignore'da); servisler ve gateway genel anahtarla doğrular.
    Refresh token opak, özeti saklanır, her kullanımda döner, yeniden kullanım tespitinde oturum ailesi iptal edilir. 5 hatalı girişte 15 dk kilit; yanlış parola/bilinmeyen/pasif/kilitli hesap aynı 401'i döner.
  - Servisler rolü değil **izni** kontrol eder (`@RequiresPermission`, açılışta uç denetimi; izin gövde/yol çözümlemeden önce kontrol edilir). Mağaza operatörü için satır bazlı yetki (`storeId` talebi; başka mağazanın kaynağı 404).
    Denetim izi gerçek kullanıcıyı yazar (`actor`).
  - Gateway kenarda JWT ister; yalnızca `POST /auth/login|refresh|logout` ve health/info açık; auth uçlarında IP başına Redis hız sınırı (429). Gateway reaktif olduğundan `shared/security`'yi kullanmaz, aynı doğrulama kurallarını kendi sınıfında uygular.
  - `OrderFailed/Cancelled/Shipped/Delivered`'a opsiyonel `storeId` eklendi (v1, geriye uyumlu).
  - Notification: Kafka → `notifications` tablosu (RabbitMQ için outbox) → relay (yayın onaylı, **commit'ten sonra** yayın) → idempotent worker → mock e-posta; bloklayıcı retry (3 deneme), `FAILED` + DLQ,
    elle yeniden deneme API'si, abonelikler (kanal/olay/mağaza), uygulama içi gelen kutusu (kuyruğa girmez; blueprint taslağındaki `notification.in-app` kuyruğu oluşturulmadı), elle görev kuyruğa alma.
  - Boot 4.2'de RabbitMQ (0.9.1) için `spring-boot-starter-rabbitmq` gerekir (`spring-boot-starter-amqp` AMQP 1.0 istemcisidir).
- Search & Reporting (Milestone 7): `search-service` (8088, Elasticsearch 9.2), `reporting-service` (8089, `reporting_db`), ADR-015, ADR-016, runbook `search-and-reporting.md`. Sapmalar/eklemeler:
  - İkisi de yalnızca Kafka olaylarından beslenen **türetilmiş veridir** ve olaylardan yeniden oluşturulabilir (blueprint test #10 canlı doğrulandı: indeksler silindi, yeniden kuruldu, sayılar aynı). Olaylar süresiz saklanır (`retention.ms=-1`).
  - Search: `products/orders/shipments` alias'ları + sürümlü fiziksel indeksler (`products-v1-<zaman>`), `dynamic: strict` mapping; sıraya duyarsız scripted upsert (ürün: en yeni olay kazanır; sipariş/sevkiyat: durum yalnızca ilerler). Yeniden oluşturma kesintisizdir (canlı tüketiciler duraklatılıp yetişme sonrası alias atomik taşınır).
    Elasticsearch kimlik doğrulamalı, servis kısıtlı kullanıcıyla bağlanır. Mağaza operatörü yalnızca kendi mağazasını bulur. Elasticsearch yokken arama 503, servis hazır kalır.
  - Reporting: `order_facts`, `shipment_facts`, `stock_levels` (delta, inbox ile tek sefer), `warehouse_refs`; dashboard `dataAsOf`/`rebuilding` bildirir; yeniden oluşturma yerindedir. `report:read` yalnızca yönetim rollerinde.
  - Yeni izinler `search:read`, `search:admin`, `report:admin` (Identity V2 migration). `ShipmentCreated`'a opsiyonel `orderNumber`/`storeId` eklendi. `shared/messaging` JDBC'siz servisler için ikiye bölündü (`MessagingJdbcAutoConfiguration`) ve ortak `KafkaReplay` eklendi.
- Inventory (Milestone 2) blueprint'ten şu bilinçli sapmalarla uygulandı (ayrıntı: ADR-008):
  - Eşzamanlılık `@Version` yerine koşullu atomik SQL UPDATE ile sağlanır; persistence JPA değil `JdbcClient`'tır.
  - `stock_movements`: `quantity` pozitif büyüklüktür, yön `on_hand_delta` / `reserved_delta` ile tutulur; ek hareket türleri `RESERVATION`, `RELEASE`; `TRANSFER` henüz yok.
  - `stock_reservations.expires_at` ve süre aşımı işi henüz yok; `outbox_events`/`processed_events` tabloları Milestone 3'te eklenecek.
  - Ek endpoint'ler: `GET /inventory/reservations?orderId=`, `GET /inventory/reservations/{id}`, `POST /inventory/orders/{orderId}/reservations/release` (saga compensation için).
- Angular panel (Milestone 8): `frontend/admin-dashboard` (Angular 22, Material, Vitest), ADR-017, `docs/runbooks/frontend.md`. Blueprint'ten sapmalar/eklemeler:
  - Access token yalnızca bellekte, refresh token `sessionStorage`'da (dönen, tek uçuşlu yenileme); panel API'ye aynı origin üzerinden nginx ters vekil ile gider (CORS yok), sıkı CSP (betik `unsafe-inline` yok), yazı/simge fontları kendi barındırılır.
  - Üretim görüntüsü `nginx-unprivileged`; compose'ta `frontend` servisi `127.0.0.1:4200`. Gateway host portu `GATEWAY_PORT` ile değiştirilebilir (varsayılan 8080; başka bir uygulama 8080'deyse çakışmayı önler).
  - Ekranlar: giriş, dashboard (raporlama API'si, `dataAsOf`), ürün (+kategori), depo (+lokasyon), mağaza, stok (stok/hareket/rezervasyon, düzeltme), sipariş (saga adımları, geçmiş, iptal/hazırlama), sevkiyat (sevk/takip/teslim), kullanıcı (yönetici). İzne dayalı menü ve rota guard'ları yalnızca UX'tir.
  - Doğrulama: 55 birim/bileşen testi + `npm run e2e` (Playwright + Chrome, 22 kontrol: tam sipariş → sevkiyat → teslim akışı, mağaza operatörü kısıtları, konsol/CSP hatası yok).
  - Bilinen sınırlar: arayüz yalnızca İngilizce, bildirim zili 60 sn'de yoklar, seçim kutuları ilk 200 kaydı yükler, TLS/HSTS yok.

---

# 32. Resmi kaynaklar

- Java: https://docs.oracle.com/en/java/
- Spring Boot: https://docs.spring.io/spring-boot/
- Spring Cloud: https://spring.io/projects/spring-cloud
- Spring Security: https://docs.spring.io/spring-security/reference/
- Spring Kafka: https://docs.spring.io/spring-kafka/reference/
- Apache Kafka: https://kafka.apache.org/documentation/
- RabbitMQ: https://www.rabbitmq.com/docs
- PostgreSQL: https://www.postgresql.org/docs/
- Redis: https://redis.io/docs/
- MongoDB: https://www.mongodb.com/docs/
- Elasticsearch: https://www.elastic.co/guide/
- Docker Compose: https://docs.docker.com/compose/
- Kubernetes: https://kubernetes.io/docs/
- Angular: https://angular.dev/
- OpenTelemetry: https://opentelemetry.io/docs/
- Testcontainers: https://testcontainers.com/guides/

---

**Belge sonu — SmartLogistics Project Blueprint**

Bu belge yaşayan bir proje planıdır. Geliştirme sırasında alınan mimari kararlar, gerçek endpoint'ler, event şemaları, test sonuçları ve tamamlanma durumlarıyla güncellenmelidir.
- Production readiness (Milestone 9, ADR-018/019/020): metrik/sağlık uçları **ayrı yönetim portunda** (9090, hosta yayınlanmaz); `trace_context` sütunu (7 servis) ile outbox üzerinden kopmayan iz;
  özel metrikler `messaging_*`, `orders_completion_duration_seconds`, `inventory_reservations_total`; compose'ta `x-observability-env` ile JSON log + OTLP; Grafana `GRAFANA_ADMIN_PASSWORD` (.env) ister.
  Uygulama konteynerleri `cap_drop ALL` + `read_only`. Kubernetes: `infrastructure/kubernetes` (`scripts/k8s-render.sh dev|production`). Yük testi: `scripts/load/run.sh` (k6).
  Güvenlik incelemesinde bulunan Trivy bulguları düzeltildi (panel tabanı güncellendi, `apk upgrade`, lz4-java/snappy-java sürüm sabitleme).
