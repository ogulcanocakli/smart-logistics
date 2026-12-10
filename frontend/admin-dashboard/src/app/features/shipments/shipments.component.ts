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
import { LookupService } from '../../shared/api/lookup.service';
import { ShipmentsApi } from '../../shared/api/operations.api';
import { PageHeaderComponent } from '../../shared/components/page-header.component';
import { StateComponent } from '../../shared/components/state.component';
import { StatusChipComponent } from '../../shared/components/status-chip.component';
import { SHIPMENT_STATUSES, Shipment } from '../../shared/models/api';
import { ApiError, toApiError } from '../../shared/utils/api-error';
import { humanize } from '../../shared/utils/labels';

@Component({
  selector: 'app-shipments',
  imports: [DatePipe, ReactiveFormsModule, RouterLink, MatButton, MatFormField, MatLabel, MatIcon, MatSelect, MatOption, MatTableModule, MatPaginator, PageHeaderComponent, StateComponent, StatusChipComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-page-header title="Shipments" subtitle="Dispatch, tracking and delivery" />
    <form class="toolbar-row" (submit)="$event.preventDefault()">
      <mat-form-field appearance="outline" subscriptSizing="dynamic"><mat-label>Status</mat-label>
        <mat-select [formControl]="status"><mat-option value="">All statuses</mat-option>
          @for (s of statuses; track s) { <mat-option [value]="s">{{ humanize(s) }}</mat-option> }</mat-select></mat-form-field>
      <button mat-stroked-button type="button" (click)="load()"><mat-icon aria-hidden="true">refresh</mat-icon>Refresh</button>
    </form>
    <app-state [loading]="loading()" [error]="error()" [empty]="rows().length === 0" emptyText="No shipments match your filters." (retry)="load()">
      <div class="table-wrap">
        <table mat-table [dataSource]="rows()">
          <ng-container matColumnDef="number"><th mat-header-cell *matHeaderCellDef>Shipment</th>
            <td mat-cell *matCellDef="let s"><a class="link mono" [routerLink]="['/shipments', s.id]">{{ s.shipmentNumber }}</a></td></ng-container>
          <ng-container matColumnDef="status"><th mat-header-cell *matHeaderCellDef>Status</th><td mat-cell *matCellDef="let s"><app-status-chip [status]="s.status" /></td></ng-container>
          <ng-container matColumnDef="order"><th mat-header-cell *matHeaderCellDef>Order</th>
            <td mat-cell *matCellDef="let s"><a class="link mono" [routerLink]="['/orders', s.orderId]">{{ s.orderNumber }}</a></td></ng-container>
          <ng-container matColumnDef="destination"><th mat-header-cell *matHeaderCellDef>Destination</th><td mat-cell *matCellDef="let s">{{ s.destinationName || '—' }}{{ s.destinationCity ? ', ' + s.destinationCity : '' }}</td></ng-container>
          <ng-container matColumnDef="carrier"><th mat-header-cell *matHeaderCellDef>Carrier</th><td mat-cell *matCellDef="let s">{{ s.carrier || '—' }}{{ s.vehiclePlate ? ' · ' + s.vehiclePlate : '' }}</td></ng-container>
          <ng-container matColumnDef="createdAt"><th mat-header-cell *matHeaderCellDef>Created</th><td mat-cell *matCellDef="let s">{{ s.createdAt | date: 'short' }}</td></ng-container>
          <tr mat-header-row *matHeaderRowDef="columns"></tr>
          <tr mat-row *matRowDef="let row; columns: columns"></tr>
        </table>
      </div>
      <mat-paginator [length]="total()" [pageIndex]="page()" [pageSize]="size()" [pageSizeOptions]="[10, 20, 50]" (page)="onPage($event)" aria-label="Select page of shipments" />
    </app-state>
  `,
})
export class ShipmentsComponent implements OnInit {
  private readonly api = inject(ShipmentsApi);
  private readonly destroyRef = inject(DestroyRef);
  protected readonly lookup = inject(LookupService);
  protected readonly statuses = SHIPMENT_STATUSES;
  protected readonly humanize = humanize;
  protected readonly columns = ['number', 'status', 'order', 'destination', 'carrier', 'createdAt'];

  protected readonly loading = signal(true);
  protected readonly error = signal<ApiError | null>(null);
  protected readonly rows = signal<Shipment[]>([]);
  protected readonly total = signal(0);
  protected readonly page = signal(0);
  protected readonly size = signal(20);
  protected readonly status = new FormControl('', { nonNullable: true });

  ngOnInit(): void {
    this.status.valueChanges.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(() => {
      this.page.set(0);
      this.load();
    });
    this.load();
  }

  protected load(): void {
    this.loading.set(true);
    this.api.list({ page: this.page(), size: this.size(), sort: 'createdAt,desc', status: this.status.value }).subscribe({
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

  protected onPage(e: PageEvent): void {
    this.page.set(e.pageIndex);
    this.size.set(e.pageSize);
    this.load();
  }
}
