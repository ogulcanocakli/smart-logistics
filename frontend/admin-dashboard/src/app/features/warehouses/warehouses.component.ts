import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { MatButton, MatIconButton } from '@angular/material/button';
import { MatDialog } from '@angular/material/dialog';
import { MatFormField, MatLabel, MatSuffix } from '@angular/material/form-field';
import { MatIcon } from '@angular/material/icon';
import { MatInput } from '@angular/material/input';
import { MatPaginator, PageEvent } from '@angular/material/paginator';
import { MatSelect, MatOption } from '@angular/material/select';
import { MatTableModule } from '@angular/material/table';
import { MatTooltip } from '@angular/material/tooltip';
import { RouterLink } from '@angular/router';
import { debounceTime, distinctUntilChanged } from 'rxjs';
import { AuthService } from '../../core/auth/auth.service';
import { P } from '../../core/auth/permissions';
import { LookupService } from '../../shared/api/lookup.service';
import { WarehousesApi } from '../../shared/api/catalog.api';
import { PageHeaderComponent } from '../../shared/components/page-header.component';
import { StateComponent } from '../../shared/components/state.component';
import { StatusChipComponent } from '../../shared/components/status-chip.component';
import { WAREHOUSE_STATUSES, Warehouse } from '../../shared/models/api';
import { ApiError, toApiError } from '../../shared/utils/api-error';
import { UiService } from '../../shared/utils/ui.service';
import { WarehouseFormDialogComponent } from './warehouse-form-dialog.component';

@Component({
  selector: 'app-warehouses',
  imports: [
    DatePipe, ReactiveFormsModule, RouterLink, MatButton, MatIconButton, MatFormField, MatLabel, MatSuffix, MatIcon, MatInput, MatSelect,
    MatOption, MatTableModule, MatPaginator, MatTooltip, PageHeaderComponent, StateComponent, StatusChipComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-page-header title="Warehouses" subtitle="Distribution centers and their storage locations">
      @if (auth.can(P.WAREHOUSE_WRITE)) {
        <button mat-flat-button type="button" (click)="edit()"><mat-icon aria-hidden="true">add</mat-icon>New warehouse</button>
      }
    </app-page-header>

    <form class="toolbar-row" role="search" (submit)="$event.preventDefault()">
      <mat-form-field appearance="outline" subscriptSizing="dynamic">
        <mat-label>Search name or code</mat-label>
        <input matInput [formControl]="q" type="search" />
        <mat-icon matSuffix aria-hidden="true">search</mat-icon>
      </mat-form-field>
      <mat-form-field appearance="outline" subscriptSizing="dynamic">
        <mat-label>Status</mat-label>
        <mat-select [formControl]="status">
          <mat-option value="">All</mat-option>
          @for (s of statuses; track s) {
            <mat-option [value]="s">{{ s }}</mat-option>
          }
        </mat-select>
      </mat-form-field>
    </form>

    <app-state [loading]="loading()" [error]="error()" [empty]="rows().length === 0" emptyText="No warehouses match your filters." (retry)="load()">
      <div class="table-wrap">
        <table mat-table [dataSource]="rows()">
          <ng-container matColumnDef="code"><th mat-header-cell *matHeaderCellDef>Code</th><td mat-cell *matCellDef="let w" class="mono">{{ w.code }}</td></ng-container>
          <ng-container matColumnDef="name"><th mat-header-cell *matHeaderCellDef>Name</th>
            <td mat-cell *matCellDef="let w"><a class="link" [routerLink]="['/warehouses', w.id]">{{ w.name }}</a></td></ng-container>
          <ng-container matColumnDef="city"><th mat-header-cell *matHeaderCellDef>Location</th><td mat-cell *matCellDef="let w">{{ w.city }}, {{ w.country }}</td></ng-container>
          <ng-container matColumnDef="capacity"><th mat-header-cell *matHeaderCellDef class="num">Capacity (m³)</th><td mat-cell *matCellDef="let w" class="num">{{ w.capacityM3 ?? '—' }}</td></ng-container>
          <ng-container matColumnDef="status"><th mat-header-cell *matHeaderCellDef>Status</th><td mat-cell *matCellDef="let w"><app-status-chip [status]="w.status" /></td></ng-container>
          <ng-container matColumnDef="updatedAt"><th mat-header-cell *matHeaderCellDef>Updated</th><td mat-cell *matCellDef="let w">{{ w.updatedAt | date: 'short' }}</td></ng-container>
          <ng-container matColumnDef="actions"><th mat-header-cell *matHeaderCellDef><span class="sr-only">Actions</span></th>
            <td mat-cell *matCellDef="let w">
              <a mat-icon-button [routerLink]="['/warehouses', w.id]" [attr.aria-label]="'Open ' + w.name" matTooltip="Locations"><mat-icon>chevron_right</mat-icon></a>
              @if (auth.can(P.WAREHOUSE_WRITE)) {
                <button mat-icon-button type="button" (click)="edit(w)" [attr.aria-label]="'Edit ' + w.name" matTooltip="Edit"><mat-icon>edit</mat-icon></button>
              }
            </td></ng-container>
          <tr mat-header-row *matHeaderRowDef="columns"></tr>
          <tr mat-row *matRowDef="let row; columns: columns"></tr>
        </table>
      </div>
      <mat-paginator [length]="total()" [pageIndex]="page()" [pageSize]="size()" [pageSizeOptions]="[10, 20, 50]" (page)="onPage($event)" aria-label="Select page of warehouses" />
    </app-state>
  `,
})
export class WarehousesComponent implements OnInit {
  private readonly api = inject(WarehousesApi);
  private readonly dialog = inject(MatDialog);
  private readonly ui = inject(UiService);
  private readonly lookup = inject(LookupService);
  private readonly destroyRef = inject(DestroyRef);
  protected readonly auth = inject(AuthService);
  protected readonly P = P;
  protected readonly statuses = WAREHOUSE_STATUSES;

  protected readonly columns = ['code', 'name', 'city', 'capacity', 'status', 'updatedAt', 'actions'];
  protected readonly loading = signal(true);
  protected readonly error = signal<ApiError | null>(null);
  protected readonly rows = signal<Warehouse[]>([]);
  protected readonly total = signal(0);
  protected readonly page = signal(0);
  protected readonly size = signal(20);
  protected readonly q = new FormControl('', { nonNullable: true });
  protected readonly status = new FormControl('', { nonNullable: true });

  ngOnInit(): void {
    this.q.valueChanges.pipe(debounceTime(300), distinctUntilChanged(), takeUntilDestroyed(this.destroyRef)).subscribe(() => this.reset());
    this.status.valueChanges.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(() => this.reset());
    this.load();
  }

  protected load(): void {
    this.loading.set(true);
    this.api.list({ page: this.page(), size: this.size(), sort: 'name,asc', q: this.q.value.trim(), status: this.status.value }).subscribe({
      next: (result) => {
        this.rows.set(result.content);
        this.total.set(result.totalElements);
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

  protected onPage(event: PageEvent): void {
    this.page.set(event.pageIndex);
    this.size.set(event.pageSize);
    this.load();
  }

  protected edit(warehouse?: Warehouse): void {
    this.dialog.open(WarehouseFormDialogComponent, { data: { warehouse }, autoFocus: 'first-tabbable' }).afterClosed().subscribe((saved?: Warehouse) => {
      if (saved) {
        this.lookup.invalidate();
        this.ui.success(warehouse ? 'Warehouse updated' : 'Warehouse created');
        this.load();
      }
    });
  }
}
