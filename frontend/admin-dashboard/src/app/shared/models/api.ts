/**
 * Backend API sozlesmeleri (REST DTO'lari). UUID'ler ve zamanlar JSON'da string'dir.
 * Kaynak: backend servislerindeki presentation/request ve presentation/response paketleri.
 */

export interface Page<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

// ---------------------------------------------------------------- identity
export interface Profile {
  id: string;
  email: string;
  displayName: string;
  roles: string[];
  permissions: string[];
  storeId?: string;
}

export interface TokenResponse {
  tokenType: string;
  accessToken: string;
  expiresIn: number;
  refreshToken: string;
  refreshTokenExpiresAt: string;
  user: Profile;
}

export interface UserAccount {
  id: string;
  email: string;
  displayName: string;
  active: boolean;
  roles: string[];
  storeId?: string;
  locked: boolean;
  lastLoginAt?: string;
  createdAt: string;
}

export interface Role {
  name: string;
  description: string;
  permissions: string[];
}

export interface CreateUserRequest {
  email: string;
  displayName: string;
  password: string;
  roles: string[];
  storeId?: string | null;
}

// ---------------------------------------------------------------- product
export type Unit = 'PIECE' | 'KG' | 'GRAM' | 'LITER' | 'BOX' | 'PALLET';
export const UNITS: Unit[] = ['PIECE', 'KG', 'GRAM', 'LITER', 'BOX', 'PALLET'];

export interface Product {
  id: string;
  sku: string;
  barcode?: string;
  name: string;
  description?: string;
  categoryId?: string;
  unit: Unit;
  active: boolean;
  createdAt: string;
  updatedAt: string;
  version: number;
}

export interface ProductRequest {
  sku: string;
  barcode?: string | null;
  name: string;
  description?: string | null;
  categoryId?: string | null;
  unit: Unit;
  active: boolean;
}

export interface Category {
  id: string;
  name: string;
  description?: string;
}

// ---------------------------------------------------------------- warehouse
export type WarehouseStatus = 'ACTIVE' | 'INACTIVE' | 'MAINTENANCE';
export const WAREHOUSE_STATUSES: WarehouseStatus[] = ['ACTIVE', 'INACTIVE', 'MAINTENANCE'];
export type LocationType = 'ZONE' | 'AISLE' | 'SHELF' | 'BIN' | 'DOCK';
export const LOCATION_TYPES: LocationType[] = ['ZONE', 'AISLE', 'SHELF', 'BIN', 'DOCK'];

export interface Warehouse {
  id: string;
  code: string;
  name: string;
  addressLine?: string;
  city: string;
  country: string;
  status: WarehouseStatus;
  capacityM3?: number;
  createdAt: string;
  updatedAt: string;
  version: number;
}

export interface WarehouseRequest {
  code: string;
  name: string;
  addressLine?: string | null;
  city: string;
  country: string;
  status: WarehouseStatus;
  capacityM3?: number | null;
}

export interface WarehouseLocation {
  id: string;
  warehouseId: string;
  code: string;
  zone?: string;
  type: LocationType;
  active: boolean;
  createdAt: string;
}

// ---------------------------------------------------------------- inventory
export type MovementType = 'IN' | 'OUT' | 'ADJUSTMENT' | 'RESERVATION' | 'RELEASE';

export interface StockItem {
  id: string;
  warehouseId: string;
  productId: string;
  onHandQuantity: number;
  reservedQuantity: number;
  availableQuantity: number;
  version: number;
  updatedAt: string;
}

export interface Movement {
  id: string;
  warehouseId: string;
  productId: string;
  type: MovementType;
  quantity: number;
  onHandDelta: number;
  reservedDelta: number;
  referenceId?: string;
  reason?: string;
  createdAt: string;
}

export interface AdjustmentRequest {
  warehouseId: string;
  productId: string;
  type: 'IN' | 'OUT' | 'ADJUSTMENT';
  quantity: number;
  reason?: string | null;
}

export interface Reservation {
  id: string;
  orderId: string;
  warehouseId: string;
  productId: string;
  quantity: number;
  status: 'ACTIVE' | 'RELEASED' | 'CONSUMED';
  createdAt: string;
  updatedAt: string;
}

// ---------------------------------------------------------------- order
export type OrderStatus =
  | 'PENDING' | 'RESERVING_STOCK' | 'CONFIRMED' | 'PREPARING' | 'READY_FOR_SHIPMENT' | 'SHIPPED'
  | 'DELIVERED' | 'CANCELLATION_PENDING' | 'CANCELLED' | 'FAILED';
export const ORDER_STATUSES: OrderStatus[] = [
  'PENDING', 'RESERVING_STOCK', 'CONFIRMED', 'PREPARING', 'READY_FOR_SHIPMENT', 'SHIPPED', 'DELIVERED',
  'CANCELLATION_PENDING', 'CANCELLED', 'FAILED',
];

export interface OrderItem {
  productId: string;
  quantity: number;
  unit: string;
}

export interface Order {
  id: string;
  orderNumber: string;
  storeId: string;
  warehouseId: string;
  status: OrderStatus;
  shipmentId?: string;
  failureReason?: string;
  cancellationReason?: string;
  items: OrderItem[];
  createdAt: string;
  updatedAt: string;
  version: number;
}

export interface CreateOrderRequest {
  storeId: string;
  warehouseId: string;
  items: OrderItem[];
}

export interface SagaInfo {
  step: 'STOCK_RESERVATION' | 'SHIPMENT_CREATION' | 'FULFILLMENT' | 'COMPENSATION';
  status: 'RUNNING' | 'COMPENSATING' | 'COMPLETED' | 'CANCELLED' | 'FAILED';
  startedAt: string;
  updatedAt: string;
  deadlineAt?: string;
}

export interface StatusChange {
  from?: OrderStatus;
  to: OrderStatus;
  actor: string;
  reason?: string;
  at: string;
}

export interface OrderProcess {
  orderId: string;
  orderNumber: string;
  status: OrderStatus;
  terminal: boolean;
  allowedNext: OrderStatus[];
  failureReason?: string;
  cancellationReason?: string;
  saga?: SagaInfo;
  history: StatusChange[];
}

export interface Store {
  id: string;
  code: string;
  name: string;
  city: string;
  active: boolean;
  createdAt: string;
}

// ---------------------------------------------------------------- shipment
export type ShipmentStatus = 'CREATED' | 'READY' | 'DISPATCHED' | 'DELIVERED' | 'CANCELLED';
export const SHIPMENT_STATUSES: ShipmentStatus[] = ['CREATED', 'READY', 'DISPATCHED', 'DELIVERED', 'CANCELLED'];

export interface Shipment {
  id: string;
  shipmentNumber: string;
  orderId: string;
  orderNumber: string;
  warehouseId: string;
  storeId?: string;
  destinationName?: string;
  destinationCity?: string;
  status: ShipmentStatus;
  allowedNext: ShipmentStatus[];
  carrier?: string;
  vehiclePlate?: string;
  driverName?: string;
  packageCount?: number;
  dispatchedAt?: string;
  deliveredAt?: string;
  receivedBy?: string;
  cancellationReason?: string;
  items: OrderItem[];
  createdAt: string;
  updatedAt: string;
  version: number;
}

export interface DispatchRequest {
  carrier: string;
  vehiclePlate: string;
  driverName?: string | null;
  packageCount?: number | null;
}

export interface DeliverRequest {
  receivedBy: string;
  notes?: string | null;
}

export interface TrackingEntry {
  source: 'LIFECYCLE' | 'TRACKING';
  type: string;
  occurredAt: string;
  location?: string;
  description?: string;
  actor?: string;
  attributes?: Record<string, unknown>;
}

export interface Tracking {
  shipmentId: string;
  status: ShipmentStatus;
  degraded: boolean;
  timeline: TrackingEntry[];
  delivery?: { receivedBy: string; notes?: string; deliveredAt: string };
}

export interface TrackingEventRequest {
  type: string;
  location?: string | null;
  description?: string | null;
}

// ---------------------------------------------------------------- reports / notifications
export interface Dashboard {
  generatedAt: string;
  dataAsOf?: string;
  rebuilding: boolean;
  orders: {
    total: number;
    byStatus: Record<string, number>;
    last24Hours: { created: number; delivered: number; failed: number; cancelled: number };
  };
  shipments: {
    total: number;
    byStatus: Record<string, number>;
    avgHoursToDispatch?: number;
    avgHoursInTransit?: number;
  };
  stock: { warehouses: number; onHand: number; reserved: number; available: number };
}

export interface DailyOrders {
  day: string;
  created: number;
  delivered: number;
  failed: number;
  cancelled: number;
}

export interface WarehouseStock {
  warehouseId: string;
  code?: string;
  name?: string;
  city?: string;
  skuCount: number;
  onHand: number;
  reserved: number;
  available: number;
}

export interface InboxNotification {
  id: string;
  eventType: string;
  subject: string;
  body: string;
  createdAt: string;
  readAt?: string;
}

/** RFC 9457 Problem Details (+ servislerin dogrulama alanlari). */
export interface ProblemDetails {
  type?: string;
  title?: string;
  status?: number;
  detail?: string;
  errors?: { field: string; message: string }[];
  violations?: string[] | { field: string; message: string }[];
}
