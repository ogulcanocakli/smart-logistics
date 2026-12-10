import { Routes } from '@angular/router';
import { P } from './core/auth/permissions';
import { authGuard, permissionGuard } from './core/guards/auth.guards';

/**
 * Rotalar lazy yuklenir. permissionGuard yalnizca UX icindir (yetkisiz sayfayi gostermemek); sunucu her istegi yeniden yetkilendirir.
 */
export const routes: Routes = [
  { path: 'login', loadComponent: () => import('./core/layout/login.component').then((m) => m.LoginComponent), title: 'Sign in' },
  {
    path: '',
    canActivate: [authGuard],
    loadComponent: () => import('./core/layout/shell.component').then((m) => m.ShellComponent),
    children: [
      { path: '', pathMatch: 'full', redirectTo: 'dashboard' },
      { path: 'dashboard', title: 'Dashboard', loadComponent: () => import('./features/dashboard/dashboard.component').then((m) => m.DashboardComponent) },
      {
        path: 'products', title: 'Products', canActivate: [permissionGuard(P.PRODUCT_READ)],
        loadComponent: () => import('./features/products/products.component').then((m) => m.ProductsComponent),
      },
      {
        path: 'warehouses', title: 'Warehouses', canActivate: [permissionGuard(P.WAREHOUSE_READ)],
        loadComponent: () => import('./features/warehouses/warehouses.component').then((m) => m.WarehousesComponent),
      },
      {
        path: 'warehouses/:id', title: 'Warehouse', canActivate: [permissionGuard(P.WAREHOUSE_READ)],
        loadComponent: () => import('./features/warehouses/warehouse-detail.component').then((m) => m.WarehouseDetailComponent),
      },
      {
        path: 'inventory', title: 'Inventory', canActivate: [permissionGuard(P.INVENTORY_READ)],
        loadComponent: () => import('./features/inventory/inventory.component').then((m) => m.InventoryComponent),
      },
      {
        path: 'orders', title: 'Orders', canActivate: [permissionGuard(P.ORDER_READ)],
        loadComponent: () => import('./features/orders/orders.component').then((m) => m.OrdersComponent),
      },
      {
        path: 'orders/new', title: 'New order', canActivate: [permissionGuard(P.ORDER_CREATE)],
        loadComponent: () => import('./features/orders/order-create.component').then((m) => m.OrderCreateComponent),
      },
      {
        path: 'orders/:id', title: 'Order', canActivate: [permissionGuard(P.ORDER_READ)],
        loadComponent: () => import('./features/orders/order-detail.component').then((m) => m.OrderDetailComponent),
      },
      {
        path: 'shipments', title: 'Shipments', canActivate: [permissionGuard(P.SHIPMENT_READ)],
        loadComponent: () => import('./features/shipments/shipments.component').then((m) => m.ShipmentsComponent),
      },
      {
        path: 'shipments/:id', title: 'Shipment', canActivate: [permissionGuard(P.SHIPMENT_READ)],
        loadComponent: () => import('./features/shipments/shipment-detail.component').then((m) => m.ShipmentDetailComponent),
      },
      {
        path: 'stores', title: 'Stores', canActivate: [permissionGuard(P.STORE_READ)],
        loadComponent: () => import('./features/stores/stores.component').then((m) => m.StoresComponent),
      },
      {
        path: 'users', title: 'Users', canActivate: [permissionGuard(P.USER_MANAGE)],
        loadComponent: () => import('./features/users/users.component').then((m) => m.UsersComponent),
      },
      { path: 'forbidden', title: 'Access denied', loadComponent: () => import('./core/layout/error-pages.component').then((m) => m.ForbiddenComponent) },
    ],
  },
  { path: '**', title: 'Not found', loadComponent: () => import('./core/layout/error-pages.component').then((m) => m.NotFoundComponent) },
];
