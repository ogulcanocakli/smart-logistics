import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import {
  CreateOrderRequest, CreateUserRequest, DailyOrders, Dashboard, DeliverRequest, DispatchRequest, InboxNotification, Order,
  OrderProcess, Page, Role, Shipment, Store, Tracking, TrackingEventRequest, UserAccount, WarehouseStock,
} from '../models/api';
import { PageQuery, params } from './http-utils';

@Injectable({ providedIn: 'root' })
export class OrdersApi {
  private readonly http = inject(HttpClient);

  list(query: PageQuery & { status?: string; storeId?: string }): Observable<Page<Order>> {
    return this.http.get<Page<Order>>('/api/v1/orders', { params: params({ ...query }) });
  }
  get(id: string): Observable<Order> {
    return this.http.get<Order>(`/api/v1/orders/${id}`);
  }
  process(id: string): Observable<OrderProcess> {
    return this.http.get<OrderProcess>(`/api/v1/orders/${id}/status`);
  }
  /** Idempotency-Key: ayni istegi guvenle tekrar denemek (cift tiklama, ag hatasi) ikinci siparis uretmez. */
  create(request: CreateOrderRequest, idempotencyKey: string): Observable<Order> {
    return this.http.post<Order>('/api/v1/orders', request, { headers: { 'Idempotency-Key': idempotencyKey } });
  }
  cancel(id: string, reason: string): Observable<Order> {
    return this.http.post<Order>(`/api/v1/orders/${id}/cancel`, { reason: reason || null });
  }
  prepare(id: string): Observable<Order> {
    return this.http.post<Order>(`/api/v1/orders/${id}/prepare`, {});
  }
  ready(id: string): Observable<Order> {
    return this.http.post<Order>(`/api/v1/orders/${id}/ready`, {});
  }
  stores(): Observable<Store[]> {
    return this.http.get<Store[]>('/api/v1/stores');
  }
  createStore(request: { code: string; name: string; city: string }): Observable<Store> {
    return this.http.post<Store>('/api/v1/stores', request);
  }
}

@Injectable({ providedIn: 'root' })
export class ShipmentsApi {
  private readonly http = inject(HttpClient);

  list(query: PageQuery & { status?: string; orderId?: string }): Observable<Page<Shipment>> {
    return this.http.get<Page<Shipment>>('/api/v1/shipments', { params: params({ ...query }) });
  }
  get(id: string): Observable<Shipment> {
    return this.http.get<Shipment>(`/api/v1/shipments/${id}`);
  }
  tracking(id: string): Observable<Tracking> {
    return this.http.get<Tracking>(`/api/v1/shipments/${id}/tracking`);
  }
  dispatch(id: string, request: DispatchRequest): Observable<Shipment> {
    return this.http.post<Shipment>(`/api/v1/shipments/${id}/dispatch`, request);
  }
  deliver(id: string, request: DeliverRequest): Observable<Shipment> {
    return this.http.post<Shipment>(`/api/v1/shipments/${id}/deliver`, request);
  }
  addTracking(id: string, request: TrackingEventRequest): Observable<unknown> {
    return this.http.post(`/api/v1/shipments/${id}/tracking`, request);
  }
}

@Injectable({ providedIn: 'root' })
export class UsersApi {
  private readonly http = inject(HttpClient);

  list(query: PageQuery & { role?: string; active?: boolean | null }): Observable<Page<UserAccount>> {
    return this.http.get<Page<UserAccount>>('/api/v1/users', { params: params({ ...query }) });
  }
  roles(): Observable<Role[]> {
    return this.http.get<Role[]>('/api/v1/roles');
  }
  create(request: CreateUserRequest): Observable<UserAccount> {
    return this.http.post<UserAccount>('/api/v1/users', request);
  }
  updateRoles(id: string, roles: string[], storeId: string | null): Observable<UserAccount> {
    return this.http.put<UserAccount>(`/api/v1/users/${id}/roles`, { roles, storeId });
  }
  setActive(id: string, active: boolean): Observable<UserAccount> {
    return this.http.post<UserAccount>(`/api/v1/users/${id}/${active ? 'activate' : 'deactivate'}`, {});
  }
  resetPassword(id: string, newPassword: string): Observable<void> {
    return this.http.post<void>(`/api/v1/users/${id}/password`, { newPassword });
  }
  changeOwnPassword(currentPassword: string, newPassword: string): Observable<void> {
    return this.http.post<void>('/api/v1/auth/password', { currentPassword, newPassword });
  }
}

@Injectable({ providedIn: 'root' })
export class ReportsApi {
  private readonly http = inject(HttpClient);

  dashboard(): Observable<Dashboard> {
    return this.http.get<Dashboard>('/api/v1/reports/dashboard');
  }
  dailyOrders(from?: string, to?: string): Observable<DailyOrders[]> {
    return this.http.get<DailyOrders[]>('/api/v1/reports/orders/daily', { params: params({ from, to }) });
  }
  warehouseStock(): Observable<WarehouseStock[]> {
    return this.http.get<WarehouseStock[]>('/api/v1/reports/stock/warehouses');
  }
}

@Injectable({ providedIn: 'root' })
export class NotificationsApi {
  private readonly http = inject(HttpClient);

  inbox(unreadOnly = false): Observable<Page<InboxNotification>> {
    return this.http.get<Page<InboxNotification>>('/api/v1/notifications/inbox', { params: params({ unreadOnly, size: 10 }) });
  }
  markRead(id: string): Observable<void> {
    return this.http.post<void>(`/api/v1/notifications/inbox/${id}/read`, {});
  }
}
