import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, OnInit, inject, input, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButton } from '@angular/material/button';
import { MatFormField, MatLabel, MatError } from '@angular/material/form-field';
import { MatIcon } from '@angular/material/icon';
import { MatInput } from '@angular/material/input';
import { MatSelect, MatOption } from '@angular/material/select';
import { MatTableModule } from '@angular/material/table';
import { RouterLink } from '@angular/router';
import { forkJoin } from 'rxjs';
import { AuthService } from '../../core/auth/auth.service';
import { P } from '../../core/auth/permissions';
import { WarehousesApi } from '../../shared/api/catalog.api';
import { PageHeaderComponent } from '../../shared/components/page-header.component';
import { StateComponent } from '../../shared/components/state.component';
import { StatusChipComponent } from '../../shared/components/status-chip.component';
import { LOCATION_TYPES, Warehouse, WarehouseLocation } from '../../shared/models/api';
import { ApiError, toApiError } from '../../shared/utils/api-error';
import { applyServerErrors, errorText } from '../../shared/utils/form-utils';
import { UiService } from '../../shared/utils/ui.service';

@Component({
  selector: 'app-warehouse-detail',
  imports: [DatePipe, ReactiveFormsModule, RouterLink, MatButton, MatIcon, MatFormField, MatLabel, MatError, MatInput, MatSelect, MatOption, MatTableModule, PageHeaderComponent, StateComponent, StatusChipComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <a class="link back" routerLink="/warehouses"><mat-icon aria-hidden="true">arrow_back</mat-icon>Warehouses</a>
    <app-state [loading]="loading()" [error]="error()" (retry)="load()">
      @if (warehouse(); as w) {
        <app-page-header [title]="w.name" [subtitle]="w.code + ' · ' + w.city + ', ' + w.country" />
        <p><app-status-chip [status]="w.status" />
          <span class="muted"> · {{ w.addressLine || 'No address' }} · capacity {{ w.capacityM3 ?? '—' }} m³ · updated {{ w.updatedAt | date: 'medium' }}</span></p>

        <h2>Locations</h2>
        @if (auth.can(P.WAREHOUSE_WRITE)) {
          <form [formGroup]="form" (ngSubmit)="addLocation()" class="toolbar-row add" novalidate>
            <mat-form-field appearance="outline" subscriptSizing="dynamic"><mat-label>Code</mat-label>
              <input matInput formControlName="code" maxlength="32" autocomplete="off" /><mat-error>{{ errorText(form.controls.code, 'Code') }}</mat-error></mat-form-field>
            <mat-form-field appearance="outline" subscriptSizing="dynamic"><mat-label>Zone</mat-label>
              <input matInput formControlName="zone" maxlength="64" /></mat-form-field>
            <mat-form-field appearance="outline" subscriptSizing="dynamic"><mat-label>Type</mat-label>
              <mat-select formControlName="type">@for (t of types; track t) { <mat-option [value]="t">{{ t }}</mat-option> }</mat-select></mat-form-field>
            <button mat-flat-button type="submit" [disabled]="busy()"><mat-icon aria-hidden="true">add</mat-icon>Add location</button>
          </form>
        }
        @if (locations().length === 0) {
          <p class="muted">No locations defined yet.</p>
        } @else {
          <div class="table-wrap">
            <table mat-table [dataSource]="locations()">
              <ng-container matColumnDef="code"><th mat-header-cell *matHeaderCellDef>Code</th><td mat-cell *matCellDef="let l" class="mono">{{ l.code }}</td></ng-container>
              <ng-container matColumnDef="zone"><th mat-header-cell *matHeaderCellDef>Zone</th><td mat-cell *matCellDef="let l">{{ l.zone || '—' }}</td></ng-container>
              <ng-container matColumnDef="type"><th mat-header-cell *matHeaderCellDef>Type</th><td mat-cell *matCellDef="let l">{{ l.type }}</td></ng-container>
              <ng-container matColumnDef="active"><th mat-header-cell *matHeaderCellDef>Status</th><td mat-cell *matCellDef="let l"><app-status-chip [status]="l.active ? 'ACTIVE' : 'INACTIVE'" /></td></ng-container>
              <tr mat-header-row *matHeaderRowDef="columns"></tr>
              <tr mat-row *matRowDef="let row; columns: columns"></tr>
            </table>
          </div>
        }
      }
    </app-state>
  `,
  styles: `.back { display: inline-flex; align-items: center; gap: 4px; margin-bottom: 8px; } h2 { font: var(--mat-sys-title-medium); margin: 24px 0 8px; } .add { margin: 8px 0 16px; }`,
})
export class WarehouseDetailComponent implements OnInit {
  readonly id = input.required<string>();
  private readonly api = inject(WarehousesApi);
  private readonly ui = inject(UiService);
  protected readonly auth = inject(AuthService);
  protected readonly P = P;
  protected readonly types = LOCATION_TYPES;
  protected readonly errorText = errorText;
  protected readonly columns = ['code', 'zone', 'type', 'active'];

  protected readonly loading = signal(true);
  protected readonly busy = signal(false);
  protected readonly error = signal<ApiError | null>(null);
  protected readonly warehouse = signal<Warehouse | null>(null);
  protected readonly locations = signal<WarehouseLocation[]>([]);
  protected readonly form = inject(FormBuilder).nonNullable.group({
    code: ['', [Validators.required, Validators.maxLength(32)]],
    zone: [''],
    type: ['SHELF', [Validators.required]],
  });

  ngOnInit(): void {
    this.load();
  }

  protected load(): void {
    this.loading.set(true);
    forkJoin({ warehouse: this.api.get(this.id()), locations: this.api.locations(this.id()) }).subscribe({
      next: ({ warehouse, locations }) => {
        this.warehouse.set(warehouse);
        this.locations.set(locations);
        this.error.set(null);
        this.loading.set(false);
      },
      error: (e: unknown) => {
        this.error.set(toApiError(e));
        this.loading.set(false);
      },
    });
  }

  protected addLocation(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    this.busy.set(true);
    const v = this.form.getRawValue();
    this.api.addLocation(this.id(), { code: v.code.trim(), zone: v.zone.trim() || null, type: v.type }).subscribe({
      next: (created) => {
        this.locations.update((list) => [...list, created]);
        this.form.reset({ code: '', zone: '', type: v.type });
        this.busy.set(false);
        this.ui.success('Location added');
      },
      error: (e: unknown) => {
        const error = toApiError(e);
        this.busy.set(false);
        applyServerErrors(this.form, error);
        if (Object.keys(error.fieldErrors).length === 0) {
          this.ui.error(error);
        }
      },
    });
  }
}
