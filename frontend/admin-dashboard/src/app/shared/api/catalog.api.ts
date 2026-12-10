import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import {
  AdjustmentRequest, Category, Movement, Page, Product, ProductRequest, Reservation, StockItem, Warehouse,
  WarehouseLocation, WarehouseRequest,
} from '../models/api';
import { PageQuery, params } from './http-utils';

@Injectable({ providedIn: 'root' })
export class ProductsApi {
  private readonly http = inject(HttpClient);

  list(query: PageQuery & { q?: string; categoryId?: string; active?: boolean | null }): Observable<Page<Product>> {
    return this.http.get<Page<Product>>('/api/v1/products', { params: params({ ...query }) });
  }
  create(request: ProductRequest): Observable<Product> {
    return this.http.post<Product>('/api/v1/products', request);
  }
  update(id: string, request: ProductRequest): Observable<Product> {
    return this.http.put<Product>(`/api/v1/products/${id}`, request);
  }
  deactivate(id: string): Observable<void> {
    return this.http.delete<void>(`/api/v1/products/${id}`);
  }
  /** Kategori listesi sayfalanmaz: duz dizi doner. */
  categories(): Observable<Category[]> {
    return this.http.get<Category[]>('/api/v1/categories');
  }
  createCategory(name: string, description?: string): Observable<Category> {
    return this.http.post<Category>('/api/v1/categories', { name, description: description || null });
  }
}

@Injectable({ providedIn: 'root' })
export class WarehousesApi {
  private readonly http = inject(HttpClient);

  list(query: PageQuery & { q?: string; status?: string }): Observable<Page<Warehouse>> {
    return this.http.get<Page<Warehouse>>('/api/v1/warehouses', { params: params({ ...query }) });
  }
  get(id: string): Observable<Warehouse> {
    return this.http.get<Warehouse>(`/api/v1/warehouses/${id}`);
  }
  create(request: WarehouseRequest): Observable<Warehouse> {
    return this.http.post<Warehouse>('/api/v1/warehouses', request);
  }
  update(id: string, request: WarehouseRequest): Observable<Warehouse> {
    return this.http.put<Warehouse>(`/api/v1/warehouses/${id}`, request);
  }
  locations(id: string): Observable<WarehouseLocation[]> {
    return this.http.get<WarehouseLocation[]>(`/api/v1/warehouses/${id}/locations`);
  }
  addLocation(id: string, request: { code: string; zone?: string | null; type: string }): Observable<WarehouseLocation> {
    return this.http.post<WarehouseLocation>(`/api/v1/warehouses/${id}/locations`, request);
  }
}

@Injectable({ providedIn: 'root' })
export class InventoryApi {
  private readonly http = inject(HttpClient);

  stock(query: PageQuery & { warehouseId?: string; productId?: string }): Observable<Page<StockItem>> {
    return this.http.get<Page<StockItem>>('/api/v1/inventory', { params: params({ ...query }) });
  }
  movements(query: PageQuery & { warehouseId?: string; productId?: string; referenceId?: string }): Observable<Page<Movement>> {
    return this.http.get<Page<Movement>>('/api/v1/inventory/movements', { params: params({ ...query }) });
  }
  adjust(request: AdjustmentRequest, idempotencyKey: string): Observable<unknown> {
    return this.http.post('/api/v1/inventory/adjustments', request, { headers: { 'Idempotency-Key': idempotencyKey } });
  }
  reservationsByOrder(orderId: string): Observable<Reservation[]> {
    return this.http.get<Reservation[]>('/api/v1/inventory/reservations', { params: params({ orderId }) });
  }
  releaseReservation(id: string): Observable<Reservation> {
    return this.http.post<Reservation>(`/api/v1/inventory/reservations/${id}/release`, {});
  }
}
