// Yuk + eszamanlilik testi (k6). Calistirma: scripts/load/run.sh
//
// 1) "race": STOK kadar degil, ONUN KATLARI kadar siparis AYNI ANDA verilir (varsayilan: 10 adet stok, 60 siparis, 20 es zamanli VU).
//    Beklenen (blueprint kritik senaryo #3 "iki eszamanli siparis ayni son stogu asamaz"): tum yigin (Gateway -> Order -> Kafka ->
//    Inventory -> Kafka -> Order) bittiginde stok ASLA eksiye dusmez ve korunum denklemi tutar:
//        onHand = available + reserved,  available >= 0,  reserved == (iptal/basarisiz OLMAYAN siparis sayisi) * miktar
// 2) "reads": ayni anda sabit hizli okuma yuku (urun listesi) altinda gecikme esikleri.
import http from 'k6/http';
import { check, fail, sleep } from 'k6';
import { Counter } from 'k6/metrics';

const BASE = __ENV.BASE_URL || 'http://localhost:8090';
const EMAIL = __ENV.ADMIN_EMAIL;
const PASSWORD = __ENV.ADMIN_PASSWORD;
const STOCK = parseInt(__ENV.STOCK || '10', 10);
const ORDERS = parseInt(__ENV.ORDERS || '60', 10);
const accepted = new Counter('orders_accepted');
const rejected = new Counter('orders_rejected');

export const options = {
  scenarios: {
    race: { executor: 'shared-iterations', vus: 20, iterations: ORDERS, maxDuration: '2m', exec: 'placeOrder' },
    reads: { executor: 'constant-arrival-rate', rate: 20, timeUnit: '1s', duration: '30s', preAllocatedVUs: 10, exec: 'readProducts' },
  },
  thresholds: {
    'http_req_failed{scenario:reads}': ['rate<0.01'],
    'http_req_duration{scenario:reads}': ['p(95)<500'],
    'http_req_duration{scenario:race}': ['p(95)<2000'],
    checks: ['rate==1.0'],
  },
};

const json = { 'Content-Type': 'application/json' };
function auth(token) { return { headers: { ...json, Authorization: `Bearer ${token}` } }; }

export function setup() {
  if (!EMAIL || !PASSWORD) fail('ADMIN_EMAIL / ADMIN_PASSWORD gerekli');
  const login = http.post(`${BASE}/api/v1/auth/login`, JSON.stringify({ email: EMAIL, password: PASSWORD }), { headers: json });
  if (login.status !== 200) fail(`login failed: ${login.status}`);
  const token = login.json('accessToken');
  const h = auth(token);
  const suffix = `${Date.now()}`;
  const wh = http.post(`${BASE}/api/v1/warehouses`, JSON.stringify({ code: `LD-WH-${suffix}`, name: 'Load DC', city: 'Istanbul', country: 'TR' }), h).json('id');
  http.post(`${BASE}/api/v1/warehouses/${wh}/locations`, JSON.stringify({ code: 'A-01', type: 'SHELF' }), h);
  const product = http.post(`${BASE}/api/v1/products`, JSON.stringify({ sku: `LD-${suffix}`, name: 'Load Product', unit: 'PIECE' }), h).json('id');
  const store = http.post(`${BASE}/api/v1/stores`, JSON.stringify({ code: `LD-ST-${suffix}`, name: 'Load Store', city: 'Istanbul' }), h).json('id');
  const stock = http.post(`${BASE}/api/v1/inventory/adjustments`, JSON.stringify({ warehouseId: wh, productId: product, type: 'IN', quantity: STOCK }),
    { headers: { ...json, Authorization: `Bearer ${token}`, 'Idempotency-Key': `load-${suffix}` } });
  if (!wh || !product || !store || stock.status !== 201) fail(`setup failed wh=${wh} product=${product} store=${store} stock=${stock.status}`);
  return { token, wh, product, store, suffix };
}

export function placeOrder(d) {
  const body = JSON.stringify({ storeId: d.store, warehouseId: d.wh, items: [{ productId: d.product, quantity: 1, unit: 'PIECE' }] });
  const res = http.post(`${BASE}/api/v1/orders`, body, { headers: { ...json, Authorization: `Bearer ${d.token}`, 'Idempotency-Key': `load-${d.suffix}-${__VU}-${__ITER}` } });
  // Siparis her zaman KABUL edilir (202); stok yetersizligi asenkron saga'da FAILED olarak sonuclanir.
  const ok = check(res, { 'order accepted (202)': (r) => r.status === 202 });
  (ok ? accepted : rejected).add(1);
}

export function readProducts(d) {
  const res = http.get(`${BASE}/api/v1/products?size=20`, auth(d.token));
  check(res, { 'product list 200': (r) => r.status === 200 });
}

export function teardown(d) {
  // Saga asenkron: tum siparisler sonuclanana (CONFIRMED/FAILED...) kadar bekle
  let orders = [];
  for (let i = 0; i < 60; i++) {
    sleep(1);
    const r = http.get(`${BASE}/api/v1/orders?storeId=${d.store}&size=100`, auth(d.token));
    orders = r.json('content') || [];
    const pending = orders.filter((o) => o.status === 'PENDING' || o.status === 'RESERVING_STOCK').length;
    if (orders.length >= ORDERS && pending === 0) break;
  }
  sleep(3); // son olaylar (rezervasyon serbest birakma vb.) yerlessin
  orders = http.get(`${BASE}/api/v1/orders?storeId=${d.store}&size=100`, auth(d.token)).json('content') || [];
  const byStatus = {};
  orders.forEach((o) => { byStatus[o.status] = (byStatus[o.status] || 0) + 1; });
  const holding = orders.filter((o) => !['FAILED', 'CANCELLED'].includes(o.status)).length;
  const stock = http.get(`${BASE}/api/v1/inventory/${d.wh}/${d.product}`, auth(d.token)).json();
  console.log(`orders=${orders.length} byStatus=${JSON.stringify(byStatus)} holdingStock=${holding}`);
  console.log(`stock=${JSON.stringify(stock)}`);

  const onHand = Number(stock.onHandQuantity), available = Number(stock.availableQuantity), reserved = Number(stock.reservedQuantity);
  check(null, {
    'all orders were created': () => orders.length === ORDERS,
    'no order is stuck in PENDING/RESERVING_STOCK': () => !(byStatus.PENDING || byStatus.RESERVING_STOCK),
    'stock never negative': () => available >= 0 && onHand >= 0,
    'conservation: onHand = available + reserved': () => onHand === available + reserved,
    'never oversold: orders holding stock <= stock': () => holding <= STOCK,
    'reserved quantity equals orders holding stock': () => reserved === holding,
    'exactly the stock was sold when demand exceeded it': () => ORDERS < STOCK || holding === STOCK,
  });
}
