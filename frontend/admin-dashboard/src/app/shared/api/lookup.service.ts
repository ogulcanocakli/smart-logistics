import { Injectable, inject, signal } from '@angular/core';
import { Observable, catchError, forkJoin, map, of, shareReplay, tap } from 'rxjs';
import { Product, Store, Warehouse } from '../models/api';
import { AuthService } from '../../core/auth/auth.service';
import { P } from '../../core/auth/permissions';
import { OrdersApi } from './operations.api';
import { ProductsApi, WarehousesApi } from './catalog.api';

/**
 * Tablolarda kimlik yerine ad gostermek ve formlarda secim listeleri icin onbellekli arama verileri.
 * Yetkisi olmayan listeler bos kalir (kimlik gosterilir); 200 kayit ustu icin arama ekranlari kullanilir.
 */
@Injectable({ providedIn: 'root' })
export class LookupService {
  private readonly auth = inject(AuthService);
  private readonly products$ = inject(ProductsApi);
  private readonly warehouses$ = inject(WarehousesApi);
  private readonly orders$ = inject(OrdersApi);

  readonly products = signal<Product[]>([]);
  readonly warehouses = signal<Warehouse[]>([]);
  readonly stores = signal<Store[]>([]);

  private loaded: Observable<void> | null = null;

  /** Uc listeyi bir kez yukler (yetki varsa) ve onbellekler. */
  load(): Observable<void> {
    if (!this.loaded) {
      const p$ = this.auth.can(P.PRODUCT_READ)
        ? this.products$.list({ page: 0, size: 200, sort: 'name,asc' }).pipe(tap((r) => this.products.set(r.content)), catchError(() => of(null)))
        : of(null);
      const w$ = this.auth.can(P.WAREHOUSE_READ)
        ? this.warehouses$.list({ page: 0, size: 200, sort: 'name,asc' }).pipe(tap((r) => this.warehouses.set(r.content)), catchError(() => of(null)))
        : of(null);
      const s$ = this.auth.can(P.STORE_READ)
        ? this.orders$.stores().pipe(tap((r) => this.stores.set(r)), catchError(() => of(null)))
        : of(null);
      this.loaded = forkJoin([p$, w$, s$]).pipe(map(() => undefined), shareReplay(1));
    }
    return this.loaded;
  }

  /** Yeni kayit eklendikten sonra onbellegi yenilemek icin. */
  invalidate(): void {
    this.loaded = null;
  }

  productName(id: string | undefined): string {
    const p = this.products().find((x) => x.id === id);
    return p ? `${p.name} (${p.sku})` : short(id);
  }
  warehouseName(id: string | undefined): string {
    const w = this.warehouses().find((x) => x.id === id);
    return w ? `${w.name} (${w.code})` : short(id);
  }
  storeName(id: string | undefined): string {
    const s = this.stores().find((x) => x.id === id);
    return s ? `${s.name} (${s.code})` : short(id);
  }
}

function short(id: string | undefined): string {
  return id ? id.substring(0, 8) : '—';
}
