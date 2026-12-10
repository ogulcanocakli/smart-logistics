import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AuthService } from '../core/auth/auth.service';
import { tokenResponse } from '../core/auth/testing';
import { DashboardComponent } from './dashboard/dashboard.component';
import { OrderCreateComponent } from './orders/order-create.component';
import { ProductsComponent } from './products/products.component';

function setup(permissions: string[]): HttpTestingController {
  sessionStorage.clear();
  TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
  const http = TestBed.inject(HttpTestingController);
  TestBed.inject(AuthService).login('a', 'b').subscribe();
  http.expectOne('/api/v1/auth/login').flush(tokenResponse({}, permissions));
  return http;
}

describe('DashboardComponent', () => {
  it('does not call report endpoints for users without report access and offers shortcuts instead', async () => {
    const http = setup(['product:read', 'order:read']);
    const fixture = TestBed.createComponent(DashboardComponent);
    fixture.detectChanges();

    http.expectNone('/api/v1/reports/dashboard');
    const text = (fixture.nativeElement as HTMLElement).textContent!;
    expect(text).toContain('not available for your role');
    expect(text).toContain('Products');
    expect(text).toContain('Orders');
    expect(text).not.toContain('Shipments');
    http.verify();
  });

  it('shows the figures, the data freshness and a rebuild warning', () => {
    const http = setup(['report:read']);
    const fixture = TestBed.createComponent(DashboardComponent);
    fixture.detectChanges();

    http.expectOne('/api/v1/reports/dashboard').flush({
      generatedAt: '2026-12-09T10:00:00Z', dataAsOf: '2026-12-09T09:59:00Z', rebuilding: true,
      orders: { total: 12, byStatus: { DELIVERED: 7, FAILED: 1 }, last24Hours: { created: 3, delivered: 2, failed: 1, cancelled: 0 } },
      shipments: { total: 5, byStatus: { DISPATCHED: 2 }, avgHoursToDispatch: 1.5 },
      stock: { warehouses: 1, onHand: 100, reserved: 20, available: 80 },
    });
    http.expectOne((r) => r.url === '/api/v1/reports/orders/daily').flush([{ day: '2026-12-09', created: 3, delivered: 2, failed: 1, cancelled: 0 }]);
    http.expectOne('/api/v1/reports/stock/warehouses').flush([]);
    fixture.detectChanges();

    const text = (fixture.nativeElement as HTMLElement).textContent!;
    expect(text).toContain('12');
    expect(text).toContain('Data as of');
    expect(text).toContain('being rebuilt');
    expect(text).toContain('Delivered');
    http.verify();
  });
});

describe('ProductsComponent', () => {
  it('lists products and hides write actions without the write permission', () => {
    const http = setup(['product:read']);
    const fixture = TestBed.createComponent(ProductsComponent);
    fixture.detectChanges();

    http.expectOne('/api/v1/categories').flush([]);
    http.expectOne((r) => r.url === '/api/v1/products').flush({
      content: [{ id: 'p1', sku: 'SKU-1', name: 'Widget', unit: 'PIECE', active: true, createdAt: '2026-12-01T00:00:00Z', updatedAt: '2026-12-01T00:00:00Z', version: 0 }],
      page: 0, size: 20, totalElements: 1, totalPages: 1,
    });
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('SKU-1');
    expect(el.textContent).toContain('Widget');
    expect(el.textContent).not.toContain('New product');
    expect(el.querySelector('[aria-label="Edit Widget"]')).toBeNull();
    http.verify();
  });

  it('shows a friendly error with retry when the server fails', () => {
    const http = setup(['product:read', 'product:write']);
    const fixture = TestBed.createComponent(ProductsComponent);
    fixture.detectChanges();
    http.expectOne('/api/v1/categories').flush([]);
    http.expectOne((r) => r.url === '/api/v1/products').flush({ detail: 'NPE at internal' }, { status: 500, statusText: 'Server Error' });
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('[role=alert]')?.textContent).toContain('Something went wrong');
    expect(el.textContent).not.toContain('NPE');
    http.verify();
  });

  it('shows the empty state when nothing matches', () => {
    const http = setup(['product:read']);
    const fixture = TestBed.createComponent(ProductsComponent);
    fixture.detectChanges();
    http.expectOne('/api/v1/categories').flush([]);
    http.expectOne((r) => r.url === '/api/v1/products').flush({ content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 });
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('No products match your filters');
    http.verify();
  });
});

describe('OrderCreateComponent', () => {
  const flushLookups = (http: HttpTestingController) => {
    http.expectOne((r) => r.url === '/api/v1/products').flush({
      content: [{ id: 'prod-1', sku: 'S1', name: 'Widget', unit: 'KG', active: true }], totalElements: 1,
    });
    http.expectOne((r) => r.url === '/api/v1/warehouses').flush({ content: [{ id: 'wh-1', code: 'WH', name: 'DC' }], totalElements: 1 });
    http.expectOne('/api/v1/stores').flush([{ id: 'st-1', code: 'ST', name: 'Store', city: 'X', active: true }]);
  };

  function fill(fixture: { componentInstance: unknown }, productIds: string[]): void {
    const c = fixture.componentInstance as unknown as {
      form: import('@angular/forms').FormGroup; addItem(): void; items: import('@angular/forms').FormArray;
    };
    while (c.items.length < productIds.length) {
      c.addItem();
    }
    c.form.patchValue({ storeId: 'st-1', warehouseId: 'wh-1' });
    productIds.forEach((id, i) => c.items.at(i).patchValue({ productId: id, quantity: 2 }));
  }

  it('sends the order with an Idempotency-Key and the chosen lines', () => {
    const http = setup(['order:create', 'product:read', 'warehouse:read', 'store:read']);
    const fixture = TestBed.createComponent(OrderCreateComponent);
    fixture.detectChanges();
    flushLookups(http);
    fill(fixture, ['prod-1']);

    (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>('button[type=submit]')!.click();
    const req = http.expectOne('/api/v1/orders');
    expect(req.request.headers.get('Idempotency-Key')).toMatch(/^[0-9a-f-]{36}$/);
    expect(req.request.body).toEqual({ storeId: 'st-1', warehouseId: 'wh-1', items: [{ productId: 'prod-1', quantity: 2, unit: 'PIECE' }] });
    http.verify();
  });

  it('refuses the same product twice before calling the server', () => {
    const http = setup(['order:create', 'product:read', 'warehouse:read', 'store:read']);
    const fixture = TestBed.createComponent(OrderCreateComponent);
    fixture.detectChanges();
    flushLookups(http);
    fill(fixture, ['prod-1', 'prod-1']);

    (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>('button[type=submit]')!.click();
    fixture.detectChanges();

    http.expectNone('/api/v1/orders');
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('appears more than once');
  });

  it('does not submit an incomplete form', () => {
    const http = setup(['order:create', 'product:read', 'warehouse:read', 'store:read']);
    const fixture = TestBed.createComponent(OrderCreateComponent);
    fixture.detectChanges();
    flushLookups(http);

    (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>('button[type=submit]')!.click();
    http.expectNone('/api/v1/orders');
  });
});
