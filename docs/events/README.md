# Event kataloğu

Event envelope ve sürümleme kuralları `SmartLogistics.md` §10'da tanımlıdır; şemalar Milestone 3'te
`backend/shared/event-contracts` altında kodlanacak ve burada dokümante edilecektir.

## Topic'ler (Compose'ta `kafka-init` ile oluşturulur: 3 partition, RF 1)
| Topic | Producer | Consumer |
|---|---|---|
| `product.events` | Product | Search, Reporting |
| `warehouse.events` | Warehouse | Reporting |
| `order.events` | Order | Inventory, Search, Reporting |
| `inventory.events` | Inventory | Order, Search, Reporting |
| `shipment.events` | Shipment | Order, Search, Reporting |
