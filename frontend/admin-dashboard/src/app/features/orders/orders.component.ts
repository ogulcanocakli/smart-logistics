import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { MatButton } from '@angular/material/button';
import { MatFormField, MatLabel } from '@angular/material/form-field';
import { MatIcon } from '@angular/material/icon';
import { MatPaginator, PageEvent } from '@angular/material/paginator';
import { MatSelect, MatOption } from '@angular/material/select';
import { MatTableModule } from '@angular/material/table';
import { RouterLink } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { P } from '../../core/auth/permissions';
import { LookupService } from '../../shared/api/lookup.service';
import { OrdersApi } from '../../shared/api/operations.api';
import { PageHeaderComponent } from '../../shared/components/page-header.component';
import { StateComponent } from '../../shared/components/state.component';
import { StatusChipComponent } from '../../shared/components/status-chip.component';
import { ORDER_STATUSES, Order } from '../../shared/models/api';
import { ApiError, toApiError } from '../../shared/utils/api-error';
import { humanize } from '../../shared/utils/labels';

@Component({
  selector: 'app-orders',
  imports: [DatePipe, ReactiveFormsModule, RouterLink, MatButton, MatFormField, MatLabel, MatIcon, MatSelect, MatOption, MatTableModule, MatPaginator, PageHeaderComponent, StateComponent, StatusChipComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-page-header title="Orders" subtitle="Store orders and their fulfilment progress">
      @if (auth.can(P.ORDER_CREATE)) {
        <a mat-flat-button routerLink="/orders/new"><mat-icon aria-hidden="true">add</mat-icon>New order</a>
      }
    </app-page-header>

    <form class="toolbar-row" (submit)="$event.preventDefault()">
      <mat-form-field appearance="outline" subscriptSizing="dynamic"><mat-label>Status</mat-label>
        <mat-select [formControl]="status"><mat-option value="">All statuses</mat-option>
          @for (s of statuses; track s) { <mat-option [value]="s">{{ humanize(s) }}</mat-option> }</mat-select></mat-form-field>
      @if (!auth.profile()?.storeId) {
        <mat-form-field appearance="outline" subscriptSizing="dynamic"><mat-label>Store</mat-label>
          <mat-select [formControl]="store"><mat-option value="">All stores</mat-option>
            @for (s of lookup.stores(); track s.id) { <mat-option [value]="s.id">{{ s.name }} ({{ s.code }})</mat-option> }</mat-select></mat-form-field>
      }
      <button mat-stroked-button type="button" (click)="load()"><mat-icon aria-hidden="true">refresh</mat-icon>Refresh</button>
    </form>

    <app-state [loading]="loading()" [error]="error()" [empty]="rows().length === 0" emptyText="No orders match your filters." (retry)="load()">
      <div class="table-wrap">
        <table mat-table [dataSource]="rows()">
          <ng-container matColumnDef="orderNumber"><th mat-header-cell *matHeaderCellDef>Order</th>
            <td mat-cell *matCellDef="let o"><a class="link mono" [routerLink]="['/orders', o.id]">{{ o.orderNumber }}</a></td></ng-container>
          <ng-container matColumnDef="status"><th mat-header-cell *matHeaderCellDef>Status</th><td mat-cell *matCellDef="let o"><app-status-chip [status]="o.status" /></td></ng-container>
          <ng-container matColumnDef="store"><th mat-header-cell *matHeaderCellDef>Store</th><td mat-cell *matCellDef="let o">{{ lookup.storeName(o.storeId) }}</td></ng-container>
          <ng-container matColumnDef="warehouse"><th mat-header-cell *matHeaderCellDef>Warehouse</th><td mat-cell *matCellDef="let o">{{ lookup.warehouseName(o.warehouseId) }}</td></ng-container>
          <ng-container matColumnDef="items"><th mat-header-cell *matHeaderCellDef class="num">Items</th><td mat-cell *matCellDef="let o" class="num">{{ o.items.length }}</td></ng-container>
          <ng-container matColumnDef="createdAt"><th mat-header-cell *matHeaderCellDef>Created</th><td mat-cell *matCellDef="let o">{{ o.createdAt | date: 'short' }}</td></ng-container>
          <tr mat-header-row *matHeaderRowDef="columns"></tr>
          <tr mat-row *matRowDef="let row; columns: columns"></tr>
        </table>
      </div>
      <mat-paginator [length]="total()" [pageIndex]="page()" [pageSize]="size()" [pageSizeOptions]="[10, 20, 50]" (page)="onPage($event)" aria-label="Select page of orders" />
    </app-state>
  `,
})
export class OrdersComponent implements OnInit {
  private readonly api = inject(OrdersApi);
  private readonly destroyRef = inject(DestroyRef);
  protected readonly lookup = inject(LookupService);
  protected readonly auth = inject(AuthService);
  protected readonly P = P;
  protected readonly statuses = ORDER_STATUSES;
  protected readonly humanize = humanize;
  protected readonly columns = ['orderNumber', 'status', 'store', 'warehouse', 'items', 'createdAt'];

  protected readonly loading = signal(true);
  protected readonly error = signal<ApiError | null>(null);
  protected readonly rows = signal<Order[]>([]);
  protected readonly total = signal(0);
  protected readonly page = signal(0);
  protected readonly size = signal(20);
  protected readonly status = new FormControl('', { nonNullable: true });
  protected readonly store = new FormControl('', { nonNullable: true });

  ngOnInit(): void {
    this.lookup.load().subscribe();
    this.status.valueChanges.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(() => this.reset());
    this.store.valueChanges.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(() => this.reset());
    this.load();
  }

  protected load(): void {
    this.loading.set(true);
    this.api.list({ page: this.page(), size: this.size(), sort: 'createdAt,desc', status: this.status.value, storeId: this.store.value }).subscribe({
      next: (r) => {
        this.rows.set(r.content);
        this.total.set(r.totalElements);
        this.error.set(null);
        this.loading.set(false);
      },
      error: (e: unknown) => {
        this.error.set(toApiError(e));
        this.loading.set(false);
      },
    });
  }

  private reset(): void {
    this.page.set(0);
    this.load();
  }

  protected onPage(e: PageEvent): void {
    this.page.set(e.pageIndex);
    this.size.set(e.pageSize);
    this.load();
  }
}
