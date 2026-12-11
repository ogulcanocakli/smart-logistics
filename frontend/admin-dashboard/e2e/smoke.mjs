// Uctan uca duman testi: GERCEK tarayici (yuklu Google Chrome) + calisan compose yigini.
//   cd frontend/admin-dashboard && npm run e2e        (onkosul: docker compose up -d --build)
// Ortam: BASE_URL (varsayilan http://localhost:4200), E2E_ADMIN_EMAIL / E2E_ADMIN_PASSWORD (yoksa ../../.env),
//        E2E_SCREENSHOTS=dizin (ekran goruntuleri), E2E_HEADED=1
import { chromium } from 'playwright-core';
import { readFileSync, mkdirSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const root = join(dirname(fileURLToPath(import.meta.url)), '..', '..', '..');
const env = (() => {
  try {
    return Object.fromEntries(readFileSync(join(root, '.env'), 'utf8').split('\n').filter((l) => /^[A-Z_]+=/.test(l)).map((l) => [l.split('=')[0], l.substring(l.indexOf('=') + 1)]));
  } catch { return {}; }
})();
const BASE = process.env.BASE_URL ?? 'http://localhost:4200';
const ADMIN = process.env.E2E_ADMIN_EMAIL ?? env.IDENTITY_BOOTSTRAP_ADMIN_EMAIL;
const PASS = process.env.E2E_ADMIN_PASSWORD ?? env.IDENTITY_BOOTSTRAP_ADMIN_PASSWORD;
const SHOTS = process.env.E2E_SCREENSHOTS;
if (SHOTS) mkdirSync(SHOTS, { recursive: true });
if (!ADMIN || !PASS) { console.error('Admin credentials missing (E2E_ADMIN_EMAIL / E2E_ADMIN_PASSWORD or .env)'); process.exit(2); }

const id = Date.now().toString(36).toUpperCase();
const browser = await chromium.launch({ channel: 'chrome', headless: !process.env.E2E_HEADED });
const context = await browser.newContext({ viewport: { width: 1360, height: 900 }, locale: 'en-US' });
const page = await context.newPage();
page.setDefaultTimeout(20000);

const problems = [];
page.on('console', (m) => { if (['error', 'warning'].includes(m.type())) problems.push(`console.${m.type()}: ${m.text()}`); });
page.on('pageerror', (e) => problems.push(`pageerror: ${e.message}`));
page.on('response', (r) => { if (r.url().startsWith(BASE) && r.status() >= 500) problems.push(`HTTP ${r.status()} ${r.url()}`); });

let step = 0;
const ok = (msg) => console.log(`  \x1b[32mOK\x1b[0m   ${msg}`);
async function check(name, fn) {
  step++;
  try { await fn(); ok(name); } catch (e) {
    console.error(`  \x1b[31mFAIL\x1b[0m ${name}\n       ${String(e.message).split('\n').slice(0, process.env.E2E_VERBOSE ? 12 : 1).join('\n       ')}`);
    if (SHOTS) await page.screenshot({ path: join(SHOTS, `fail-${step}.png`) }).catch(() => {});
    await browser.close(); process.exit(1);
  }
}
const shot = async (name) => { if (SHOTS) await page.screenshot({ path: join(SHOTS, `${name}.png`) }); };
const expectText = async (locator, text) => { await locator.filter({ hasText: text }).first().waitFor(); };
async function pick(label, option) {   // mat-select: ac, secenegi sec (acik bir diyalog varsa onun icinde ara)
  const scope = (await page.getByRole('dialog').count()) ? page.getByRole('dialog') : page;
  const box = scope.getByRole('combobox', { name: label });
  const opt = page.getByRole('option', { name: option }).first();
  for (let attempt = 1; attempt <= 3; attempt++) {
    if ((await box.getAttribute('aria-expanded')) !== 'true') await box.click();
    try { await opt.waitFor({ timeout: 4000 }); await opt.click(); return; }
    catch { await page.keyboard.press('Escape').catch(() => undefined); }   // liste henuz dolmadi/kapandi: yeniden dene
  }
  throw new Error(`option ${option} not found in "${label}"`);
}
/** Acik bir diyalog varsa alan etiketini onun icinde ara (sayfadaki ayni adli alanlarla karismasin). */
const field = (label, opts = {}) => page.getByRole('dialog').getByLabel(label, opts);
async function dialogSubmit(name) { await page.getByRole('dialog').getByRole('button', { name }).click(); }
const nav = (name) => page.getByRole('navigation').getByRole('link', { name });
/** Gezin ve hedef sayfanin basligi gorunene kadar bekle (onceki sayfadaki ayni adli alanlarla yarismayi onler). */
async function go(name) { await nav(name).click(); await page.getByRole('heading', { name, exact: true }).waitFor(); }
async function signIn(email, password) {
  await page.getByLabel('Email').fill(email);
  await page.getByLabel('Password').fill(password);
  await page.getByRole('button', { name: 'Sign in' }).click();
}
async function signOut() {
  await page.getByRole('button', { name: 'Account menu' }).click();
  await page.getByRole('menuitem', { name: 'Sign out' }).click();
  await page.waitForURL('**/login');
}

console.log(`E2E -> ${BASE} (run ${id})`);

await check('anonymous users are redirected to the sign-in page and keep their destination', async () => {
  await page.goto(`${BASE}/orders`);
  await page.waitForURL(/\/login\?returnUrl=%2Forders/);
  await shot('01-login');
});

await check('wrong credentials show one generic message', async () => {
  await signIn(ADMIN, 'Wrong-Password-123');
  await expectText(page.getByRole('alert'), 'Invalid email or password.');
});

await check('signing in returns to the requested page', async () => {
  await signIn(ADMIN, PASS);
  await page.waitForURL('**/orders');
  await page.getByRole('heading', { name: 'Orders' }).waitFor();
});

await check('the dashboard shows KPIs and data freshness', async () => {
  await nav('Dashboard').click();
  await page.getByText('Orders (all time)').waitFor();
  await page.getByText(/Data as of/).waitFor();
  await shot('02-dashboard');
});

await check('navigation exposes the main landmark, skip link and all admin sections', async () => {
  await page.locator('main#main').waitFor();
  await page.getByRole('link', { name: 'Skip to main content' }).waitFor({ state: 'attached' });
  for (const n of ['Products', 'Warehouses', 'Inventory', 'Orders', 'Shipments', 'Stores', 'Users']) await nav(n).waitFor();
});

// ---------------------------------------------------------------- urunler
const sku = `E2E-${id}`;
await check('products: add a category, create a product, find it by SKU and edit it', async () => {
  await go('Products');
  await page.getByRole('button', { name: 'Categories' }).click();
  await page.getByRole('dialog').getByLabel('New category').fill(`E2E Cat ${id}`);
  await page.getByRole('dialog').getByRole('button', { name: 'Add' }).click();
  await page.getByRole('dialog').getByText(`E2E Cat ${id}`).waitFor();
  await page.getByRole('dialog').getByRole('button', { name: 'Close' }).click();

  await page.getByRole('button', { name: 'New product' }).click();
  await field('SKU').fill(sku);
  await field('Name', { exact: true }).fill(`E2E Widget ${id}`);
  await pick('Category', `E2E Cat ${id}`);
  await pick('Unit', 'PIECE');
  await dialogSubmit('Create product');
  await page.getByRole('searchbox', { name: /Search name/ }).fill(sku);
  await expectText(page.getByRole('row'), sku);

  await page.getByRole('button', { name: `Edit E2E Widget ${id}` }).click();
  await field('Name', { exact: true }).fill(`E2E Widget ${id} v2`);
  await dialogSubmit('Save changes');
  await expectText(page.getByRole('row'), `E2E Widget ${id} v2`);
});

await check('products: a duplicate SKU is reported without losing the form', async () => {
  await page.getByRole('button', { name: 'New product' }).click();
  await field('SKU').fill(sku);
  await field('Name', { exact: true }).fill('Duplicate');
  await dialogSubmit('Create product');
  await page.getByText(/already|exists|conflict/i).first().waitFor();
  await page.getByRole('dialog').getByRole('button', { name: 'Cancel' }).click();
});

// ---------------------------------------------------------------- depolar / magazalar
const whCode = `E2E-WH-${id}`;
await check('warehouses: create one and add a location', async () => {
  await go('Warehouses');
  await page.getByRole('button', { name: 'New warehouse' }).click();
  await field('Code', { exact: true }).fill(whCode);
  await field('Name', { exact: true }).fill(`E2E DC ${id}`);
  await field('City', { exact: true }).fill('Istanbul');
  await field('Country').fill('TR');
  await dialogSubmit('Create warehouse');
  await page.getByRole('searchbox', { name: /Search name/ }).fill(whCode);
  await page.getByRole('link', { name: `E2E DC ${id}`, exact: true }).click();
  await page.getByRole('heading', { name: `E2E DC ${id}` }).waitFor();
  await page.getByLabel('Code', { exact: true }).fill('A-01');
  await page.getByRole('button', { name: 'Add location' }).click();
  await expectText(page.getByRole('row'), 'A-01');
});

const storeCode = `E2E-ST-${id}`;
await check('stores: add a delivery store', async () => {
  await go('Stores');
  await page.getByLabel('Code', { exact: true }).fill(storeCode);
  await page.getByLabel('Name', { exact: true }).fill(`E2E Store ${id}`);
  await page.getByLabel('City', { exact: true }).fill('Ankara');
  await page.getByRole('button', { name: 'Add store' }).click();
  await expectText(page.getByRole('row'), storeCode);
});

// ---------------------------------------------------------------- stok
await check('inventory: receive stock, see it in the stock list and in the ledger', async () => {
  await go('Inventory');
  await page.getByRole('button', { name: 'Adjust stock', exact: true }).click();
  await page.getByRole('dialog').waitFor();
  await pick('Warehouse', new RegExp(whCode));
  await pick('Product', new RegExp(sku));
  await field('Quantity').fill('50');
  await dialogSubmit('Apply');
  await page.getByRole('dialog').waitFor({ state: 'detached' });
  const row = page.getByRole('row').filter({ hasText: `E2E Widget ${id} v2` });
  await row.getByText('50').first().waitFor();
  await page.getByRole('tab', { name: 'Movements' }).click();
  await expectText(page.getByRole('row'), 'In');
});

await check('inventory: invalid adjustments are blocked in the form', async () => {
  await page.getByRole('tab', { name: 'Stock' }).click();
  await page.getByRole('button', { name: 'Adjust stock', exact: true }).click();
  await page.getByRole('dialog').waitFor();
  await pick('Warehouse', new RegExp(whCode));
  await pick('Product', new RegExp(sku));
  await pick('Type', 'Correction (ADJUSTMENT)');
  await field('Quantity').fill('5');
  await dialogSubmit('Apply');
  await page.getByText('A reason is required for adjustments').waitFor();
  await page.getByRole('dialog').getByRole('button', { name: 'Cancel' }).click();
});

// ---------------------------------------------------------------- siparis -> sevkiyat -> teslim
async function placeOrder(qty) {
  await go('Orders');
  await page.getByRole('link', { name: 'New order' }).click();
  await pick('Store', new RegExp(storeCode));
  await pick('Fulfilling warehouse', new RegExp(whCode));
  await page.getByRole('combobox', { name: 'Product' }).click();
  await page.getByRole('option', { name: new RegExp(sku) }).click();
  await page.getByLabel('Quantity').fill(String(qty));
  await page.getByRole('button', { name: 'Place order' }).click();
  await page.waitForURL(/\/orders\/[0-9a-f-]{36}$/);
}
const step_ = (name) => page.getByRole('list', { name: 'Order progress' }).getByRole('listitem').filter({ hasText: name });

await check('orders: place an order and watch the saga confirm it', async () => {
  await placeOrder(5);
  await page.getByRole('heading', { name: /^Order ORD-/ }).waitFor();
  await step_('Confirmed').locator('mat-icon', { hasText: /radio_button_checked|check_circle/ }).waitFor({ timeout: 45000 });
  await shot('03-order-confirmed');
});

let orderUrl;
await check('orders: prepare and mark ready for shipment (with confirmation)', async () => {
  orderUrl = page.url();
  await page.getByRole('button', { name: 'Start preparation' }).click();
  await page.getByRole('button', { name: 'Mark ready for shipment' }).click();
  await page.getByRole('dialog').getByRole('button', { name: 'Mark ready' }).click();
  await page.getByRole('link', { name: 'Open shipment' }).waitFor({ timeout: 45000 });
});

await check('shipments: dispatch, add a tracking point and confirm delivery', async () => {
  await page.getByRole('link', { name: 'Open shipment' }).click();
  await page.getByRole('heading', { name: /^Shipment SHP-/ }).waitFor();
  await page.getByRole('button', { name: 'Dispatch', exact: true }).waitFor({ timeout: 45000 });   // READY (OrderReadyForShipment tuketildi)
  await page.getByRole('button', { name: 'Dispatch', exact: true }).click();
  await page.getByLabel('Carrier').fill('E2E Cargo');
  await page.getByLabel('Vehicle plate').fill('34 E2E 001');
  await dialogSubmit('Dispatch shipment');
  await page.getByRole('button', { name: 'Add tracking point' }).click();
  await page.getByLabel('Location (optional)').fill('Gebze Hub');
  await dialogSubmit('Add tracking point');
  await expectText(page.getByRole('listitem'), 'Gebze Hub');
  await page.getByRole('button', { name: 'Confirm delivery' }).click();
  await page.getByLabel('Received by').fill('Store Manager');
  await dialogSubmit('Confirm delivery');
  await expectText(page.locator('app-status-chip'), 'Delivered');
  await shot('04-shipment-delivered');
});

await check('orders: the order follows the shipment to Delivered', async () => {
  await page.goto(orderUrl);
  await step_('Delivered').locator('mat-icon', { hasText: /radio_button_checked|check_circle/ }).waitFor({ timeout: 45000 });
  await page.getByText('History').waitFor();
});

await check('orders: cancelling needs confirmation and ends in Cancelled', async () => {
  await placeOrder(3);
  await page.getByRole('button', { name: 'Cancel order' }).click();
  await page.getByRole('dialog').getByLabel('Reason (optional)').fill('e2e cancel');
  await page.getByRole('dialog').getByRole('button', { name: 'Cancel order' }).click();
  await page.getByText(/Cancelled\./).waitFor({ timeout: 45000 });
});

// ---------------------------------------------------------------- kullanicilar + yetki kisitlari
const opMail = `e2e-op-${id.toLowerCase()}@example.com`;
const opPass = `Op3rator-${id}-Pass`;
await check('users: create a store operator bound to the new store', async () => {
  await go('Users');
  await page.getByRole('button', { name: 'New user' }).click();
  await page.getByRole('dialog').waitFor();
  await field('Email').fill(opMail);
  await field('Display name').fill(`E2E Operator ${id}`);
  await field('Initial password').fill(opPass);
  await pick('Roles', /Store operator/);
  await page.keyboard.press('Escape');
  // "Store" alani yalniz STORE_OPERATOR secilince gorunur. Yavas ortamda (CI) secim tutmayabilir: gorunmediyse bir kez daha sec.
  const storeBox = page.getByRole('dialog').getByRole('combobox', { name: 'Store' });
  try { await storeBox.waitFor({ timeout: 8000 }); }
  catch { await pick('Roles', /Store operator/); await page.keyboard.press('Escape'); await storeBox.waitFor(); }
  await pick('Store', new RegExp(storeCode));
  await dialogSubmit('Create user');
  await expectText(page.getByRole('row'), opMail);
});

await check('users: weak passwords are rejected by the server and explained', async () => {
  await page.getByRole('button', { name: 'New user' }).click();
  await page.getByRole('dialog').waitFor();
  await field('Email').fill(`weak-${id.toLowerCase()}@example.com`);
  await field('Display name').fill('Weak');
  await field('Initial password').fill('password1234');
  await pick('Roles', /Report viewer/);
  await page.keyboard.press('Escape');
  await dialogSubmit('Create user');
  await page.getByRole('alert').first().waitFor();
  await page.getByRole('dialog').getByRole('button', { name: 'Cancel' }).click();
});

await check('a store operator sees a reduced UI and cannot open admin pages', async () => {
  await signOut();
  await signIn(opMail, opPass);
  await page.waitForURL('**/dashboard');
  await page.getByText(/not available for your role/).waitFor();
  await nav('Orders').waitFor();
  if (await nav('Users').count()) throw new Error('Users navigation is visible to a store operator');
  await page.goto(`${BASE}/users`);
  await page.getByRole('heading', { name: 'Access denied' }).waitFor();
  await shot('05-access-denied');
});

await check('a store operator only sees the orders of their own store and cannot pick another store', async () => {
  await go('Orders');
  await expectText(page.getByRole('row'), /ORD-/);
  await page.getByRole('link', { name: 'New order' }).click();
  await page.getByRole('combobox', { name: 'Store' }).waitFor();
  if (!(await page.getByRole('combobox', { name: 'Store' }).isDisabled?.().catch(() => false)) &&
      (await page.getByRole('combobox', { name: 'Store' }).getAttribute('aria-disabled')) !== 'true') {
    throw new Error('Store selector must be locked for store operators');
  }
});

await check('signing out clears the session: protected pages redirect to sign-in again', async () => {
  await signOut();
  await page.goto(`${BASE}/orders`);
  await page.waitForURL(/\/login/);
  // access token bellekte, refresh token sessionStorage'da: cikista ikisi de silinmis olmali
  const stored = await page.evaluate(() => JSON.stringify({ ...sessionStorage }) + JSON.stringify({ ...localStorage }));
  if (/sl\.refresh/.test(stored)) throw new Error('refresh token left in storage after sign-out');
});

await check('the app produced no console errors, CSP violations or server errors', async () => {
  const real = problems.filter((p) => !/favicon|Failed to load resource.*(401|403|404|409|400)/.test(p));
  if (real.length) throw new Error(real.slice(0, 3).join(' | '));
});

await browser.close();
console.log(`\nAll ${step} E2E checks passed.`);
